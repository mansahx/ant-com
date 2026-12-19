package com.senmay.antcom.core.protocol

import com.senmay.antcom.core.bluetooth.BleLinkChannel
import com.senmay.antcom.core.bluetooth.BlePacketTransport
import com.senmay.antcom.core.bluetooth.GattNodeMetadata
import com.senmay.antcom.core.common.AppResult
import com.senmay.antcom.core.common.NodeIdGenerator
import com.senmay.antcom.core.common.TimeProvider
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
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Stage C Communication Protocol & Explicit ACK Engine.
 *
 * Responsibilities:
 * - Serializes outbound messages into CRC-32 verified [AntComPacket] frames.
 * - Transmits frames over active BLE GATT links (client write or server notification).
 * - Enforces explicit receiver ACK verification: a message ONLY transitions to
 *   [DeliveryStatus.ACKNOWLEDGED] when a valid [MessageType.ACK] frame matching its
 *   `messageId` is decoded from the remote peer.
 * - Sends automatic [MessageType.BEACON] frames when a GATT client link opens so both
 *   sides immediately establish bidirectional identity and messaging capability over a
 *   single BLE connection.
 */
class AntComProtocolEngine(
    private val transport: BlePacketTransport,
    private val deviceRepository: DeviceRepository,
    private val messageRepository: MessageRepository,
    private val settingsRepository: SettingsRepository,
    private val timeProvider: TimeProvider,
    private val scope: CoroutineScope,
    private val ackTimeoutMs: Long = ProtocolConstants.ACK_TIMEOUT_MS,
    private val maxAttempts: Int = ProtocolConstants.MAX_TRANSMIT_ATTEMPTS
) {
    private data class PeerRoute(
        val hardwareAddress: String,
        val preferredChannel: BleLinkChannel
    )

    private val peerRouteByNodeId = ConcurrentHashMap<String, PeerRoute>()
    private val pendingAckJobs = ConcurrentHashMap<String, Job>()
    private val seenInboundMessageIds: MutableSet<String> =
        Collections.newSetFromMap(ConcurrentHashMap())

    init {
        transport.setInboundPacketListener { deviceAddress, packetBytes, viaServer ->
            handleInboundPacket(deviceAddress, packetBytes, viaServer)
        }
        transport.setClientLinkReadyListener { hardwareAddress ->
            sendIdentityBeacon(hardwareAddress)
        }
    }

    /**
     * Sends a verified direct message to a currently connected ANT-COM peer.
     * Never claims delivery without an explicit remote ACK frame.
     */
    fun sendDirectMessage(
        destinationNodeId: String,
        textPayload: String,
        messageType: MessageType = MessageType.DATA,
        priority: MessagePriority = MessagePriority.NORMAL,
        ttl: Int = settingsRepository.settings.value.defaultTtl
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

        val route = resolveActiveRoute(destinationNodeId)
            ?: return AppResult.Error(
                "No active BLE GATT link to $destinationNodeId. Connect on the Devices tab first."
            )

        val settings = settingsRepository.settings.value
        val validTtl = ttl.coerceIn(ProtocolConstants.MIN_TTL, ProtocolConstants.MAX_TTL)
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

        messageRepository.upsertMessage(message)
        transmitAttempt(message = message, route = route, attemptNumber = 1)
        return AppResult.Success(message)
    }

    /**
     * Retries a previously failed outbound message if an active BLE link is now available.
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
        val route = resolveActiveRoute(existing.destinationId)
            ?: return AppResult.Error(
                "No active BLE GATT link to ${existing.destinationId}. Connect on Devices tab first."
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
        val senderId = packet.header.senderId
        peerRouteByNodeId[senderId] = PeerRoute(
            hardwareAddress = deviceAddress,
            preferredChannel = replyChannel
        )

        when (packet.header.messageType) {
            MessageType.BEACON -> handleBeaconPacket(deviceAddress, packet)
            MessageType.DATA,
            MessageType.EMERGENCY -> handleDataPacket(deviceAddress, packet, replyChannel)
            MessageType.ACK -> handleAckPacket(packet)
        }
    }

    private fun handleBeaconPacket(deviceAddress: String, packet: AntComPacket) {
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
    }

    private fun handleDataPacket(
        deviceAddress: String,
        packet: AntComPacket,
        replyChannel: BleLinkChannel
    ) {
        val localNodeId = settingsRepository.settings.value.nodeId
        val destinationId = packet.header.destinationId
        val isForLocalNode = destinationId == localNodeId ||
            destinationId == ProtocolConstants.BROADCAST_DESTINATION_ID

        if (!isForLocalNode) {
            // Multi-hop forwarding is intentionally deferred to Stage E.
            transport.reportProtocolEvent(
                "Ignored non-local packet for $destinationId (relay deferred to Stage E)."
            )
            return
        }

        val now = timeProvider.nowEpochMs()
        val isNewMessage = seenInboundMessageIds.add(packet.header.messageId)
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

        // Always transmit an explicit ACK (including on retried duplicates) so sender can finalize.
        sendExplicitAck(
            deviceAddress = deviceAddress,
            targetNodeId = packet.header.senderId,
            acknowledgedMessageId = packet.header.messageId,
            replyChannel = replyChannel
        )
    }

    private fun sendExplicitAck(
        deviceAddress: String,
        targetNodeId: String,
        acknowledgedMessageId: String,
        replyChannel: BleLinkChannel
    ) {
        val localNodeId = settingsRepository.settings.value.nodeId
        val ackPayload = AntComPacketCodec.encodeAckPayload(acknowledgedMessageId)
        val ackPacket = AntComPacket(
            header = PacketHeader(
                messageId = UUID.randomUUID().toString(),
                senderId = localNodeId,
                destinationId = targetNodeId,
                timestampEpochMs = timeProvider.nowEpochMs(),
                messageType = MessageType.ACK,
                ttl = ProtocolConstants.DEFAULT_DIRECT_TTL,
                priority = MessagePriority.HIGH,
                payloadLength = ackPayload.size
            ),
            payload = ackPayload
        )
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

    private fun handleAckPacket(packet: AntComPacket) {
        val acknowledgedId = AntComPacketCodec.decodeAckPayload(packet.payload) ?: return
        val existing = messageRepository.findById(acknowledgedId) ?: return
        if (existing.direction != MessageDirection.OUTBOUND) return

        cancelAckTimer(acknowledgedId)
        messageRepository.markAcknowledged(
            messageId = acknowledgedId,
            acknowledgedAtEpochMs = timeProvider.nowEpochMs()
        )
        transport.reportProtocolEvent(
            "ACK verified for ${acknowledgedId.take(8)} from ${packet.header.senderId}."
        )
    }

    private fun resolveActiveRoute(destinationNodeId: String): PeerRoute? {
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
}

