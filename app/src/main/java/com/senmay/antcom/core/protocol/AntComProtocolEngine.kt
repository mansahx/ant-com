package com.senmay.antcom.core.protocol

import com.senmay.antcom.core.bluetooth.BleLinkChannel
import com.senmay.antcom.core.bluetooth.BlePacketTransport
import com.senmay.antcom.core.bluetooth.GattNodeMetadata
import com.senmay.antcom.core.common.AppResult
import com.senmay.antcom.core.common.NodeIdGenerator
import com.senmay.antcom.core.common.TimeProvider
import com.senmay.antcom.core.relay.RelayEngine
import com.senmay.antcom.core.relay.RelayEvaluationResult
import com.senmay.antcom.core.relay.RelayForwardDirective
import com.senmay.antcom.core.relay.RelayNeighbor
import com.senmay.antcom.data.local.SeenPacketLocalDataSource
import com.senmay.antcom.domain.model.AntMessage
import com.senmay.antcom.domain.model.MessageDirection
import com.senmay.antcom.domain.model.PeerConnectionState
import com.senmay.antcom.domain.repository.DeviceRepository
import com.senmay.antcom.domain.repository.MessageRepository
import com.senmay.antcom.domain.repository.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Stages C, D & E Communication Protocol, Explicit ACK Engine, Persisted Outbox Flusher,
 * and Deterministic Store-and-Forward Relay Coordinator (zero Q-Learning).
 *
 * Guarantees:
 * - End-to-end explicit receiver ACK: an outbound packet ONLY reaches [DeliveryStatus.ACKNOWLEDGED]
 *   when a valid CRC-32 [MessageType.ACK] frame originating from `destinationId` arrives.
 * - Intermediate relay hops (when `destinationId != localNodeId`) decrement TTL, suppress
 *   duplicates via persisted `seen_packets`, avoid looping back to sender/ingress neighbor,
 *   and store packets in Room `relay_queue` until eligible neighbors connect.
 */
class AntComProtocolEngine(
    private val transport: BlePacketTransport,
    private val deviceRepository: DeviceRepository,
    private val messageRepository: MessageRepository,
    private val settingsRepository: SettingsRepository,
    private val timeProvider: TimeProvider,
    private val scope: CoroutineScope,
    seenPacketLocalDataSource: SeenPacketLocalDataSource? = null,
    val relayEngine: RelayEngine = RelayEngine(
        timeProvider = timeProvider,
        scope = scope,
        seenPacketLocalDataSource = seenPacketLocalDataSource
    ),
    private val ackTimeoutMs: Long = ProtocolConstants.ACK_TIMEOUT_MS,
    private val maxAttempts: Int = ProtocolConstants.MAX_TRANSMIT_ATTEMPTS
) {
    private data class PeerRoute(
        val hardwareAddress: String,
        val preferredChannel: BleLinkChannel
    )

    private val peerRouteByNodeId = ConcurrentHashMap<String, PeerRoute>()
    private val neighborNodeIdByAddress = ConcurrentHashMap<String, String>()
    private val pendingAckJobs = ConcurrentHashMap<String, Job>()

    init {
        relayEngine.setRelayEnabled(settingsRepository.settings.value.relayEnabled)

        scope.launch {
            settingsRepository.settings.collect { settings ->
                relayEngine.setRelayEnabled(settings.relayEnabled)
            }
        }

        transport.setInboundPacketListener { deviceAddress, packetBytes, viaServer ->
            handleInboundPacket(deviceAddress, packetBytes, viaServer)
        }

        transport.setClientLinkReadyListener { hardwareAddress ->
            sendIdentityBeacon(hardwareAddress)
            val linkedPeer = deviceRepository.discoveredPeers.value.firstOrNull {
                it.hardwareAddress == hardwareAddress && NodeIdGenerator.isValid(it.nodeId)
            }
            if (linkedPeer != null) {
                onDirectNeighborEstablished(
                    nodeId = linkedPeer.nodeId,
                    hardwareAddress = hardwareAddress,
                    channel = BleLinkChannel.GATT_CLIENT_WRITE
                )
            }
        }

        transport.setLinkClosedListener { hardwareAddress ->
            neighborNodeIdByAddress.remove(hardwareAddress)
            relayEngine.unregisterNeighborByAddress(hardwareAddress)
        }
    }

    /**
     * Sends a message to [destinationNodeId]:
     * 1. If a direct BLE GATT link to [destinationNodeId] is active, transmits directly.
     * 2. Else if `ttl > 1`, relay is enabled, and an active neighbor exists, forwards via
     *    neighbor(s) awaiting genuine end-to-end receiver `ACK` from [destinationNodeId].
     * 3. Else persists cleanly in Room offline outbox (`QUEUED`) when [queueIfOffline] is true.
     */
    fun sendDirectMessage(
        destinationNodeId: String,
        textPayload: String,
        messageType: MessageType = MessageType.DATA,
        priority: MessagePriority = MessagePriority.NORMAL,
        ttl: Int = settingsRepository.settings.value.defaultTtl,
        queueIfOffline: Boolean = true
    ): AppResult<AntMessage> {
        val trimmed = textPayload.trim()
        if (trimmed.isEmpty()) {
            return AppResult.Error("Message payload cannot be empty.")
        }
        val payloadBytes = trimmed.toByteArray(Charsets.UTF_8)
        if (payloadBytes.size > ProtocolConstants.MAX_PAYLOAD_BYTES) {
            return AppResult.Error(
                "Payload exceeds ${ProtocolConstants.MAX_PAYLOAD_BYTES} bytes (${payloadBytes.size}B)."
            )
        }
        if (!NodeIdGenerator.isValid(destinationNodeId)) {
            return AppResult.Error("Invalid destination Node ID: $destinationNodeId.")
        }
        if (messageType != MessageType.DATA && messageType != MessageType.EMERGENCY) {
            return AppResult.Error("Direct messages must use DATA or EMERGENCY type.")
        }

        val settings = settingsRepository.settings.value
        val validTtl = ttl.coerceIn(ProtocolConstants.MIN_TTL, ProtocolConstants.MAX_TTL)

        val directRoute = resolveActiveRoute(destinationNodeId)
        val relayNeighbors = if (directRoute == null && validTtl > ProtocolConstants.MIN_TTL && relayEngine.isRelayEnabled()) {
            relayEngine.activeNeighbors(transport::isLinkActive)
                .filter { it.nodeId != destinationNodeId && it.nodeId != settings.nodeId }
        } else {
            emptyList()
        }

        if (directRoute == null && relayNeighbors.isEmpty() && !queueIfOffline) {
            return AppResult.Error(
                "No active BLE GATT link to $destinationNodeId. Connect on the Devices tab first."
            )
        }

        val message = AntMessage(
            messageId = UUID.randomUUID().toString(),
            senderId = settings.nodeId,
            destinationId = destinationNodeId,
            payload = trimmed,
            messageType = messageType,
            priority = priority,
            ttl = validTtl,
            deliveryStatus = DeliveryStatus.QUEUED,
            direction = MessageDirection.OUTBOUND,
            createdAtEpochMs = timeProvider.nowEpochMs(),
            retryCount = 0
        )

        // Prevent our own originated packet from ever being relayed back to us.
        relayEngine.recordIfUnseen(message.messageId)
        messageRepository.upsertMessage(message)

        when {
            directRoute != null -> {
                transmitAttempt(message = message, route = directRoute, attemptNumber = 1)
            }

            relayNeighbors.isNotEmpty() -> {
                val firstRelayHop = PeerRoute(
                    hardwareAddress = relayNeighbors.first().hardwareAddress,
                    preferredChannel = relayNeighbors.first().preferredChannel
                )
                transport.reportProtocolEvent(
                    "Forwarding packet ${message.messageId.take(8)} (TTL $validTtl) toward $destinationNodeId via relay neighbor ${relayNeighbors.first().nodeId}."
                )
                transmitAttempt(message = message, route = firstRelayHop, attemptNumber = 1)
            }

            else -> {
                transport.reportProtocolEvent(
                    "Queued packet ${message.messageId.take(8)} in offline outbox for $destinationNodeId."
                )
            }
        }
        return AppResult.Success(message)
    }

    /**
     * Flushes locally persisted `QUEUED` outbound messages targeting [destinationNodeId]
     * (and when relay is enabled, also multi-hop `ttl > 1` queued outbound messages via this neighbor).
     */
    fun flushPendingOutboxFor(destinationNodeId: String): Int {
        val route = resolveActiveRoute(destinationNodeId) ?: return 0
        val directPending = messageRepository.queuedOutboundFor(destinationNodeId)

        val relayEligiblePending = if (relayEngine.isRelayEnabled()) {
            messageRepository.messages.value
                .filter {
                    it.direction == MessageDirection.OUTBOUND &&
                        it.deliveryStatus == DeliveryStatus.QUEUED &&
                        it.destinationId != destinationNodeId &&
                        it.ttl > ProtocolConstants.MIN_TTL
                }
                .sortedWith(
                    compareByDescending<AntMessage> { it.priority.level }
                        .thenBy { it.createdAtEpochMs }
                )
        } else {
            emptyList()
        }

        val combined = directPending + relayEligiblePending
        if (combined.isEmpty()) return 0

        transport.reportProtocolEvent(
            "Flushing ${combined.size} pending outbox packet(s) via $destinationNodeId…"
        )
        combined.forEach { queuedMessage ->
            transmitAttempt(message = queuedMessage, route = route, attemptNumber = 1)
        }
        return combined.size
    }

    /**
     * Retries a previously failed or queued outbound message over a direct link or relay neighbor.
     */
    fun retryFailedMessage(messageId: String): AppResult<Unit> {
        val existing = messageRepository.findById(messageId)
            ?: return AppResult.Error("Message $messageId not found.")
        if (existing.direction != MessageDirection.OUTBOUND) {
            return AppResult.Error("Only outbound messages can be retried.")
        }
        if (existing.deliveryStatus == DeliveryStatus.ACKNOWLEDGED) {
            return AppResult.Success(Unit)
        }

        val directRoute = resolveActiveRoute(existing.destinationId)
        val fallbackRelayRoute = if (directRoute == null && existing.ttl > ProtocolConstants.MIN_TTL && relayEngine.isRelayEnabled()) {
            relayEngine.activeNeighbors(transport::isLinkActive)
                .firstOrNull { it.nodeId != existing.destinationId }
                ?.let { PeerRoute(it.hardwareAddress, it.preferredChannel) }
        } else {
            null
        }
        val route = directRoute ?: fallbackRelayRoute
            ?: return AppResult.Error(
                "No active BLE link to ${existing.destinationId} (or relay neighbor for TTL>1)."
            )

        val refreshed = existing.copy(
            deliveryStatus = DeliveryStatus.QUEUED,
            retryCount = 0,
            failureReason = null
        )
        messageRepository.upsertMessage(refreshed)
        transmitAttempt(message = refreshed, route = route, attemptNumber = 1)
        return AppResult.Success(Unit)
    }

    private fun onDirectNeighborEstablished(
        nodeId: String,
        hardwareAddress: String,
        channel: BleLinkChannel
    ) {
        neighborNodeIdByAddress[hardwareAddress] = nodeId
        peerRouteByNodeId[nodeId] = PeerRoute(hardwareAddress, channel)
        val neighbor = relayEngine.registerNeighbor(nodeId, hardwareAddress, channel)
        flushPendingOutboxFor(nodeId)
        flushRelayQueueForNeighbor(neighbor)
    }

    private fun flushRelayQueueForNeighbor(neighbor: RelayNeighbor) {
        val directives = relayEngine.collectStoreAndForwardForNeighbor(
            neighbor = neighbor,
            isLinkActive = transport::isLinkActive
        )
        if (directives.isEmpty()) return

        transport.reportProtocolEvent(
            "Store-and-forward flushing ${directives.size} relay frame(s) to ${neighbor.nodeId}."
        )
        directives.forEach { directive ->
            dispatchRelayDirective(directive)
        }
    }

    private fun dispatchRelayDirective(directive: RelayForwardDirective) {
        val item = directive.item
        val target = directive.targetNeighbor
        transport.sendPacketBytes(
            hardwareAddress = target.hardwareAddress,
            packetBytes = item.wireBytes,
            preferredChannel = target.preferredChannel
        ) { result ->
            if (result is AppResult.Success) {
                relayEngine.markHopForwarded(
                    messageId = item.messageId,
                    targetNodeId = target.nodeId,
                    wasFinalDestinationHop = directive.isFinalDestinationHop
                )
                if (item.messageType == MessageType.DATA || item.messageType == MessageType.EMERGENCY) {
                    messageRepository.updateStatus(
                        messageId = relayAuditMessageId(item.messageId),
                        status = DeliveryStatus.SENT_UNACKED
                    )
                }
                transport.reportProtocolEvent(
                    "Relayed ${item.messageType.name} ${item.messageId.take(8)} (TTL ${item.remainingTtl}) -> ${target.nodeId}."
                )
            }
        }
    }

    private fun sendIdentityBeacon(hardwareAddress: String) {
        val settings = settingsRepository.settings.value
        val aliasBytes = settings.nodeAlias.toByteArray(Charsets.UTF_8)
        val packet = AntComPacket(
            header = PacketHeader(
                messageId = UUID.randomUUID().toString(),
                senderId = settings.nodeId,
                destinationId = ProtocolConstants.BROADCAST_DESTINATION_ID,
                timestampEpochMs = timeProvider.nowEpochMs(),
                messageType = MessageType.BEACON,
                ttl = ProtocolConstants.DEFAULT_DIRECT_TTL,
                priority = MessagePriority.NORMAL,
                payloadLength = aliasBytes.size
            ),
            payload = aliasBytes
        )
        val wireBytes = AntComPacketCodec.encode(packet)
        transport.sendPacketBytes(
            hardwareAddress = hardwareAddress,
            packetBytes = wireBytes,
            preferredChannel = BleLinkChannel.GATT_CLIENT_WRITE
        ) { result ->
            if (result is AppResult.Success) {
                transport.reportProtocolEvent("Identity beacon transmitted to $hardwareAddress.")
            }
        }
    }

    private fun transmitAttempt(
        message: AntMessage,
        route: PeerRoute,
        attemptNumber: Int
    ) {
        messageRepository.updateStatus(
            messageId = message.messageId,
            status = DeliveryStatus.TRANSMITTING,
            retryCount = attemptNumber - 1
        )

        val payloadBytes = message.payload.toByteArray(Charsets.UTF_8)
        val packet = AntComPacket(
            header = PacketHeader(
                messageId = message.messageId,
                senderId = message.senderId,
                destinationId = message.destinationId,
                timestampEpochMs = message.createdAtEpochMs,
                messageType = message.messageType,
                ttl = message.ttl,
                priority = message.priority,
                payloadLength = payloadBytes.size
            ),
            payload = payloadBytes
        )
        val wireBytes = AntComPacketCodec.encode(packet)

        transport.sendPacketBytes(
            hardwareAddress = route.hardwareAddress,
            packetBytes = wireBytes,
            preferredChannel = route.preferredChannel
        ) { writeResult ->
            when (writeResult) {
                is AppResult.Success -> {
                    val current = messageRepository.findById(message.messageId)
                    if (current?.deliveryStatus == DeliveryStatus.ACKNOWLEDGED) {
                        return@sendPacketBytes
                    }
                    messageRepository.updateStatus(
                        messageId = message.messageId,
                        status = DeliveryStatus.SENT_UNACKED,
                        retryCount = attemptNumber - 1
                    )
                    scheduleAckTimeout(message, route, attemptNumber)
                }

                is AppResult.Error -> {
                    cancelAckTimer(message.messageId)
                    messageRepository.updateStatus(
                        messageId = message.messageId,
                        status = DeliveryStatus.FAILED,
                        retryCount = attemptNumber - 1,
                        failureReason = writeResult.message
                    )
                }
            }
        }
    }

    private fun scheduleAckTimeout(
        message: AntMessage,
        route: PeerRoute,
        attemptNumber: Int
    ) {
        cancelAckTimer(message.messageId)
        val job = scope.launch {
            delay(ackTimeoutMs)
            val current = messageRepository.findById(message.messageId)
            if (current == null || current.deliveryStatus == DeliveryStatus.ACKNOWLEDGED) {
                return@launch
            }
            if (attemptNumber < maxAttempts && transport.isLinkActive(route.hardwareAddress)) {
                transport.reportProtocolEvent(
                    "No ACK for ${message.messageId.take(8)}; retrying (${attemptNumber + 1}/$maxAttempts)…"
                )
                transmitAttempt(message, route, attemptNumber + 1)
            } else {
                val reason = if (!transport.isLinkActive(route.hardwareAddress)) {
                    "BLE link lost before receiver ACK arrived."
                } else {
                    "No receiver ACK after $attemptNumber attempt(s)."
                }
                messageRepository.updateStatus(
                    messageId = message.messageId,
                    status = DeliveryStatus.FAILED,
                    retryCount = attemptNumber - 1,
                    failureReason = reason
                )
            }
        }
        pendingAckJobs[message.messageId] = job
    }

    private fun handleInboundPacket(
        deviceAddress: String,
        packetBytes: ByteArray,
        viaServer: Boolean
    ) {
        val packet = AntComPacketCodec.decode(packetBytes)
        if (packet == null) {
            transport.reportProtocolEvent(
                "Dropped malformed or CRC-failed frame (${packetBytes.size}B) from $deviceAddress."
            )
            return
        }

        val replyChannel = if (viaServer) {
            BleLinkChannel.GATT_SERVER_NOTIFY
        } else {
            BleLinkChannel.GATT_CLIENT_WRITE
        }

        if (packet.header.messageType == MessageType.BEACON) {
            handleBeaconPacket(deviceAddress, packet, replyChannel)
            return
        }

        val ingressNeighborNodeId = neighborNodeIdByAddress[deviceAddress]
            ?: deviceRepository.discoveredPeers.value
                .firstOrNull { it.hardwareAddress == deviceAddress && NodeIdGenerator.isValid(it.nodeId) }
                ?.nodeId
            ?: packet.header.senderId

        neighborNodeIdByAddress[deviceAddress] = ingressNeighborNodeId
        relayEngine.registerNeighbor(ingressNeighborNodeId, deviceAddress, replyChannel)

        // Only bind a direct peerRoute when the sender IS the physical ingress neighbor.
        if (ingressNeighborNodeId == packet.header.senderId) {
            peerRouteByNodeId[packet.header.senderId] = PeerRoute(deviceAddress, replyChannel)
        }

        when (packet.header.messageType) {
            MessageType.DATA,
            MessageType.EMERGENCY -> handleDataPacket(
                deviceAddress = deviceAddress,
                ingressNeighborNodeId = ingressNeighborNodeId,
                packet = packet,
                replyChannel = replyChannel
            )

            MessageType.ACK -> handleAckPacket(
                ingressNeighborNodeId = ingressNeighborNodeId,
                packet = packet
            )

            MessageType.BEACON -> Unit
        }
    }

    private fun handleBeaconPacket(
        deviceAddress: String,
        packet: AntComPacket,
        replyChannel: BleLinkChannel
    ) {
        val alias = packet.payload.toString(Charsets.UTF_8)
            .trim()
            .ifEmpty { NodeIdGenerator.defaultAliasFor(packet.header.senderId) }
        val now = timeProvider.nowEpochMs()

        deviceRepository.applyVerifiedMetadata(
            hardwareAddress = deviceAddress,
            metadata = GattNodeMetadata(
                protocolVersion = packet.header.protocolVersion.toInt(),
                nodeId = packet.header.senderId,
                alias = alias,
                appVersion = settingsRepository.settings.value.versionName
            ),
            updatedAtEpochMs = now
        )
        deviceRepository.updateConnectionState(
            hardwareAddress = deviceAddress,
            state = PeerConnectionState.CONNECTED
        )
        transport.reportProtocolEvent(
            "Peer ${packet.header.senderId} ($alias) linked over BLE."
        )
        onDirectNeighborEstablished(
            nodeId = packet.header.senderId,
            hardwareAddress = deviceAddress,
            channel = replyChannel
        )
    }

    private fun handleDataPacket(
        deviceAddress: String,
        ingressNeighborNodeId: String,
        packet: AntComPacket,
        replyChannel: BleLinkChannel
    ) {
        val localNodeId = settingsRepository.settings.value.nodeId
        val destinationId = packet.header.destinationId

        if (destinationId == localNodeId) {
            val now = timeProvider.nowEpochMs()
            val isNewMessage = relayEngine.recordIfUnseen(packet.header.messageId)
            if (isNewMessage) {
                val payloadText = packet.payload.toString(Charsets.UTF_8)
                val inbound = AntMessage(
                    messageId = packet.header.messageId,
                    senderId = packet.header.senderId,
                    destinationId = destinationId,
                    payload = payloadText,
                    messageType = packet.header.messageType,
                    priority = packet.header.priority,
                    ttl = packet.header.ttl,
                    deliveryStatus = DeliveryStatus.ACKNOWLEDGED,
                    direction = MessageDirection.INBOUND,
                    createdAtEpochMs = packet.header.timestampEpochMs,
                    acknowledgedAtEpochMs = now
                )
                messageRepository.upsertMessage(inbound)
            }

            // Reply explicit ACK back along the ingress hop with sufficient TTL to traverse relays.
            sendExplicitAck(
                deviceAddress = deviceAddress,
                targetNodeId = packet.header.senderId,
                acknowledgedMessageId = packet.header.messageId,
                replyChannel = replyChannel
            )
            return
        }

        // Broadcast: deliver locally if unseen AND evaluate for controlled relay forwarding.
        if (destinationId == ProtocolConstants.BROADCAST_DESTINATION_ID) {
            val now = timeProvider.nowEpochMs()
            val evaluation = relayEngine.evaluatePacketForRelay(
                packet = packet,
                receivedFromNodeId = ingressNeighborNodeId,
                isLinkActive = transport::isLinkActive
            )
            if (evaluation !is RelayEvaluationResult.DroppedDuplicate) {
                val payloadText = packet.payload.toString(Charsets.UTF_8)
                messageRepository.upsertMessage(
                    AntMessage(
                        messageId = packet.header.messageId,
                        senderId = packet.header.senderId,
                        destinationId = destinationId,
                        payload = payloadText,
                        messageType = packet.header.messageType,
                        priority = packet.header.priority,
                        ttl = packet.header.ttl,
                        deliveryStatus = DeliveryStatus.ACKNOWLEDGED,
                        direction = MessageDirection.INBOUND,
                        createdAtEpochMs = packet.header.timestampEpochMs,
                        acknowledgedAtEpochMs = now
                    )
                )
            }
            if (evaluation is RelayEvaluationResult.EnqueuedForRelay) {
                evaluation.immediateDirectives.forEach { dispatchRelayDirective(it) }
            }
            return
        }

        // Non-local unicast -> Stage E Store-and-Forward Relay Engine!
        handleRelayCandidate(
            packet = packet,
            ingressNeighborNodeId = ingressNeighborNodeId,
            recordRelayAudit = true
        )
    }

    private fun handleRelayCandidate(
        packet: AntComPacket,
        ingressNeighborNodeId: String,
        recordRelayAudit: Boolean
    ) {
        when (
            val evaluation = relayEngine.evaluatePacketForRelay(
                packet = packet,
                receivedFromNodeId = ingressNeighborNodeId,
                isLinkActive = transport::isLinkActive
            )
        ) {
            RelayEvaluationResult.DroppedRelayDisabled -> {
                transport.reportProtocolEvent(
                    "Ignored non-local ${packet.header.messageType.name} for ${packet.header.destinationId} (relay disabled)."
                )
            }

            RelayEvaluationResult.DroppedDuplicate -> {
                transport.reportProtocolEvent(
                    "Dropped duplicate relay frame ${packet.header.messageId.take(8)} (loop prevented)."
                )
            }

            RelayEvaluationResult.DroppedExpiredTtl -> {
                transport.reportProtocolEvent(
                    "Dropped expired relay frame ${packet.header.messageId.take(8)} (TTL=${packet.header.ttl} exhausted)."
                )
            }

            is RelayEvaluationResult.EnqueuedForRelay -> {
                val item = evaluation.item
                if (recordRelayAudit) {
                    messageRepository.upsertMessage(
                        AntMessage(
                            messageId = relayAuditMessageId(item.messageId),
                            senderId = item.senderId,
                            destinationId = item.destinationId,
                            payload = packet.payload.toString(Charsets.UTF_8),
                            messageType = item.messageType,
                            priority = item.priority,
                            ttl = item.remainingTtl,
                            deliveryStatus = DeliveryStatus.QUEUED,
                            direction = MessageDirection.RELAY,
                            createdAtEpochMs = timeProvider.nowEpochMs()
                        )
                    )
                }

                if (evaluation.immediateDirectives.isEmpty()) {
                    transport.reportProtocolEvent(
                        "Buffered ${item.messageType.name} ${item.messageId.take(8)} (TTL ${item.remainingTtl}) in Room store-and-forward queue for ${item.destinationId}."
                    )
                } else {
                    evaluation.immediateDirectives.forEach { directive ->
                        dispatchRelayDirective(directive)
                    }
                }
            }
        }
    }

    private fun sendExplicitAck(
        deviceAddress: String,
        targetNodeId: String,
        acknowledgedMessageId: String,
        replyChannel: BleLinkChannel
    ) {
        val settings = settingsRepository.settings.value
        val ackTtl = maxOf(settings.defaultTtl, DEFAULT_ACK_RELAY_TTL)
            .coerceIn(ProtocolConstants.MIN_TTL, ProtocolConstants.MAX_TTL)
        val ackPayload = AntComPacketCodec.encodeAckPayload(acknowledgedMessageId)
        val ackPacket = AntComPacket(
            header = PacketHeader(
                messageId = UUID.randomUUID().toString(),
                senderId = settings.nodeId,
                destinationId = targetNodeId,
                timestampEpochMs = timeProvider.nowEpochMs(),
                messageType = MessageType.ACK,
                ttl = ackTtl,
                priority = MessagePriority.HIGH,
                payloadLength = ackPayload.size
            ),
            payload = ackPayload
        )
        relayEngine.recordIfUnseen(ackPacket.header.messageId)
        val wireBytes = AntComPacketCodec.encode(ackPacket)
        transport.sendPacketBytes(
            hardwareAddress = deviceAddress,
            packetBytes = wireBytes,
            preferredChannel = replyChannel
        ) { result ->
            if (result is AppResult.Success) {
                transport.reportProtocolEvent(
                    "Sent explicit ACK for ${acknowledgedMessageId.take(8)} to $targetNodeId."
                )
            }
        }
    }

    private fun handleAckPacket(
        ingressNeighborNodeId: String,
        packet: AntComPacket
    ) {
        val localNodeId = settingsRepository.settings.value.nodeId
        if (packet.header.destinationId != localNodeId) {
            // Relay the explicit ACK back toward the originating sender!
            handleRelayCandidate(
                packet = packet,
                ingressNeighborNodeId = ingressNeighborNodeId,
                recordRelayAudit = false
            )
            return
        }

        val acknowledgedId = AntComPacketCodec.decodeAckPayload(packet.payload) ?: return
        val existing = messageRepository.findById(acknowledgedId) ?: return
        if (existing.direction != MessageDirection.OUTBOUND) return

        // Enforce end-to-end authenticity: ONLY destinationId may mark the message ACKNOWLEDGED.
        if (existing.destinationId != ProtocolConstants.BROADCAST_DESTINATION_ID &&
            existing.destinationId != packet.header.senderId
        ) {
            return
        }

        cancelAckTimer(acknowledgedId)
        messageRepository.markAcknowledged(
            messageId = acknowledgedId,
            acknowledgedAtEpochMs = timeProvider.nowEpochMs()
        )
        transport.reportProtocolEvent(
            "End-to-end ACK verified for ${acknowledgedId.take(8)} from ${packet.header.senderId}."
        )
    }

    private fun resolveActiveRoute(destinationNodeId: String): PeerRoute? {
        val relayNeighbor = relayEngine.resolveNeighbor(destinationNodeId, transport::isLinkActive)
        if (relayNeighbor != null) {
            return PeerRoute(relayNeighbor.hardwareAddress, relayNeighbor.preferredChannel)
        }
        val cached = peerRouteByNodeId[destinationNodeId]
        if (cached != null && transport.isLinkActive(cached.hardwareAddress)) {
            return cached
        }
        val peer = deviceRepository.discoveredPeers.value.firstOrNull {
            it.nodeId == destinationNodeId &&
                it.connectionState == PeerConnectionState.CONNECTED &&
                it.hardwareAddress != null
        } ?: return null

        val address = peer.hardwareAddress ?: return null
        if (!transport.isLinkActive(address)) return null
        return PeerRoute(
            hardwareAddress = address,
            preferredChannel = BleLinkChannel.GATT_CLIENT_WRITE
        )
    }

    private fun cancelAckTimer(messageId: String) {
        pendingAckJobs.remove(messageId)?.cancel()
    }

    private fun relayAuditMessageId(originalMessageId: String): String = "relay-$originalMessageId"

    private companion object {
        const val DEFAULT_ACK_RELAY_TTL = 4
    }
}
