package com.senmay.antcom.data.repository

import com.senmay.antcom.core.bluetooth.BleLinkChannel
import com.senmay.antcom.core.bluetooth.BlePacketTransport
import com.senmay.antcom.core.common.AppResult
import com.senmay.antcom.core.common.TimeProvider
import com.senmay.antcom.core.protocol.AntComPacket
import com.senmay.antcom.core.protocol.AntComPacketCodec
import com.senmay.antcom.core.protocol.AntComProtocolEngine
import com.senmay.antcom.core.protocol.DeliveryStatus
import com.senmay.antcom.core.protocol.MessagePriority
import com.senmay.antcom.core.protocol.MessageType
import com.senmay.antcom.core.protocol.PacketHeader
import com.senmay.antcom.core.protocol.ProtocolConstants
import com.senmay.antcom.data.local.MessageLocalDataSource
import com.senmay.antcom.data.local.SeenPacketLocalDataSource
import com.senmay.antcom.domain.model.AntMessage
import com.senmay.antcom.domain.model.AppSettings
import com.senmay.antcom.domain.model.MessageDirection
import com.senmay.antcom.domain.repository.SettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class RoomPersistenceAndOutboxTest {

    private class FakeMessageLocalDataSource(
        initial: List<AntMessage> = emptyList()
    ) : MessageLocalDataSource {
        private val store = MutableStateFlow(initial.associateBy { it.messageId })

        override fun observeMessages(): Flow<List<AntMessage>> =
            store.map { map -> map.values.sortedByDescending { it.createdAtEpochMs } }

        override suspend fun upsertMessage(message: AntMessage) {
            store.value = store.value + (message.messageId to message)
        }

        override suspend fun findById(messageId: String): AntMessage? = store.value[messageId]

        override suspend fun findQueuedOutboundFor(destinationId: String): List<AntMessage> =
            store.value.values
                .filter {
                    it.direction == MessageDirection.OUTBOUND &&
                        it.deliveryStatus == DeliveryStatus.QUEUED &&
                        it.destinationId == destinationId
                }
                .sortedWith(
                    compareByDescending<AntMessage> { it.priority.level }
                        .thenBy { it.createdAtEpochMs }
                )

        override suspend fun requeueInterruptedTransmissions() {
            store.value = store.value.mapValues { (_, msg) ->
                if (msg.direction == MessageDirection.OUTBOUND &&
                    (msg.deliveryStatus == DeliveryStatus.TRANSMITTING ||
                        msg.deliveryStatus == DeliveryStatus.SENT_UNACKED)
                ) {
                    msg.copy(deliveryStatus = DeliveryStatus.QUEUED, failureReason = null)
                } else {
                    msg
                }
            }
        }

        override suspend fun clearAll() {
            store.value = emptyMap()
        }
    }

    private class FakeSeenPacketLocalDataSource(
        initialIds: Set<String> = emptySet()
    ) : SeenPacketLocalDataSource {
        private val ids = MutableStateFlow(initialIds)
        override fun observeCount(): Flow<Int> = ids.map { it.size }
        override suspend fun loadAllIds(): Set<String> = ids.value
        override suspend fun recordSeen(messageId: String, firstSeenEpochMs: Long, expiresAtEpochMs: Long) {
            ids.value = ids.value + messageId
        }
        override suspend fun pruneExpired(nowEpochMs: Long) = Unit
        override suspend fun clearAll() {
            ids.value = emptySet()
        }
    }

    private class FakeSettings(nodeId: String, alias: String) : SettingsRepository {
        private val _settings = MutableStateFlow(
            AppSettings(
                nodeId = nodeId,
                nodeAlias = alias,
                defaultTtl = 1,
                preferEmergencyPriority = false,
                applicationId = "com.senmay.antcom",
                versionName = "0.4.0",
                developerName = "Ibramansah",
                minSdk = 26
            )
        )
        override val settings: StateFlow<AppSettings> = _settings
        override fun updateNodeAlias(newAlias: String) = AppResult.Success(newAlias)
        override fun updateDefaultTtl(newTtl: Int) = AppResult.Success(newTtl)
        override fun updatePreferEmergencyPriority(enabled: Boolean) = Unit
    }

    private class SwitchableBleTransport(
        private val localAddress: String
    ) : BlePacketTransport {
        var remote: SwitchableBleTransport? = null
        var isConnected: Boolean = false
        val transmittedOrder = mutableListOf<String>()

        private var inboundListener: ((String, ByteArray, Boolean) -> Unit)? = null
        private var linkReadyListener: ((String) -> Unit)? = null

        override fun setInboundPacketListener(
            listener: (deviceAddress: String, packetBytes: ByteArray, viaServer: Boolean) -> Unit
        ) {
            inboundListener = listener
        }

        override fun setClientLinkReadyListener(listener: (hardwareAddress: String) -> Unit) {
            linkReadyListener = listener
        }

        override fun setLinkClosedListener(listener: (hardwareAddress: String) -> Unit) = Unit

        fun simulateReconnectFromPeer(remoteAddress: String, beaconBytes: ByteArray) {
            isConnected = true
            inboundListener?.invoke(remoteAddress, beaconBytes, true)
        }

        override fun sendPacketBytes(
            hardwareAddress: String,
            packetBytes: ByteArray,
            preferredChannel: BleLinkChannel?,
            onResult: (AppResult<Unit>) -> Unit
        ) {
            if (!isConnected) {
                onResult(AppResult.Error("Offline"))
                return
            }
            val decoded = AntComPacketCodec.decode(packetBytes)
            if (decoded != null && (decoded.header.messageType == MessageType.DATA || decoded.header.messageType == MessageType.EMERGENCY)) {
                transmittedOrder.add(decoded.payload.toString(Charsets.UTF_8))
            }
            onResult(AppResult.Success(Unit))
            val viaServerOnRemote = preferredChannel != BleLinkChannel.GATT_SERVER_NOTIFY
            remote?.inboundListener?.invoke(localAddress, packetBytes, viaServerOnRemote)
        }

        override fun isLinkActive(hardwareAddress: String): Boolean = isConnected
        override fun reportProtocolEvent(eventMessage: String) = Unit
    }

    @Test
    fun startupRecoversInterruptedOutboundPacketsToQueuedWhilePreservingAckedHistory() {
        val scope = TestScope(UnconfinedTestDispatcher())
        val inflight = AntMessage(
            messageId = UUID.randomUUID().toString(),
            senderId = "ANT-11111111",
            destinationId = "ANT-22222222",
            payload = "Interrupted during crash",
            messageType = MessageType.DATA,
            priority = MessagePriority.NORMAL,
            ttl = 1,
            deliveryStatus = DeliveryStatus.TRANSMITTING,
            direction = MessageDirection.OUTBOUND,
            createdAtEpochMs = 1_000L
        )
        val unacked = inflight.copy(
            messageId = UUID.randomUUID().toString(),
            payload = "Awaiting ACK before kill",
            deliveryStatus = DeliveryStatus.SENT_UNACKED,
            createdAtEpochMs = 2_000L
        )
        val acked = inflight.copy(
            messageId = UUID.randomUUID().toString(),
            payload = "Already verified",
            deliveryStatus = DeliveryStatus.ACKNOWLEDGED,
            acknowledgedAtEpochMs = 3_100L,
            createdAtEpochMs = 3_000L
        )

        val localDataSource = FakeMessageLocalDataSource(listOf(inflight, unacked, acked))
        val repo = MessageRepositoryImpl(localDataSource = localDataSource, ioScope = scope)

        assertEquals(DeliveryStatus.QUEUED, repo.findById(inflight.messageId)?.deliveryStatus)
        assertEquals(DeliveryStatus.QUEUED, repo.findById(unacked.messageId)?.deliveryStatus)
        assertEquals(DeliveryStatus.ACKNOWLEDGED, repo.findById(acked.messageId)?.deliveryStatus)
        assertEquals(2, repo.queuedOutboundFor("ANT-22222222").size)
    }

    @Test
    fun offlineQueuedMessagesAutoFlushInPriorityOrderAndReceiveExplicitAckOnReconnect() {
        val scope = TestScope(UnconfinedTestDispatcher())
        var nowMs = 50_000L
        val clock = object : TimeProvider {
            override fun nowEpochMs(): Long = nowMs
        }

        val transportA = SwitchableBleTransport("AA:00:00:00:00:01")
        val transportB = SwitchableBleTransport("BB:00:00:00:00:02")
        transportA.remote = transportB
        transportB.remote = transportA

        val msgStoreA = FakeMessageLocalDataSource()
        val msgStoreB = FakeMessageLocalDataSource()
        val msgRepoA = MessageRepositoryImpl(msgStoreA, scope)
        val msgRepoB = MessageRepositoryImpl(msgStoreB, scope)
        val seenStoreB = FakeSeenPacketLocalDataSource()

        val engineA = AntComProtocolEngine(
            transport = transportA,
            deviceRepository = DeviceRepositoryImpl(ioScope = scope),
            messageRepository = msgRepoA,
            settingsRepository = FakeSettings("ANT-11111111", "Node-A"),
            timeProvider = clock,
            scope = scope,
            seenPacketLocalDataSource = FakeSeenPacketLocalDataSource(),
            ackTimeoutMs = 1_000L
        )
        AntComProtocolEngine(
            transport = transportB,
            deviceRepository = DeviceRepositoryImpl(ioScope = scope),
            messageRepository = msgRepoB,
            settingsRepository = FakeSettings("ANT-22222222", "Node-B"),
            timeProvider = clock,
            scope = scope,
            seenPacketLocalDataSource = seenStoreB,
            ackTimeoutMs = 1_000L
        )

        // While OFFLINE, Node A queues NORMAL first, then EMERGENCY second
        val res1 = engineA.sendDirectMessage(
            destinationNodeId = "ANT-22222222",
            textPayload = "Routine status update",
            messageType = MessageType.DATA,
            priority = MessagePriority.NORMAL
        )
        nowMs += 100L
        val res2 = engineA.sendDirectMessage(
            destinationNodeId = "ANT-22222222",
            textPayload = "URGENT medical alert",
            messageType = MessageType.EMERGENCY,
            priority = MessagePriority.EMERGENCY
        )

        val normalId = (res1 as AppResult.Success).data.messageId
        val emergencyId = (res2 as AppResult.Success).data.messageId
        // Both MUST stay honestly QUEUED while offline
        assertEquals(DeliveryStatus.QUEUED, msgRepoA.findById(normalId)?.deliveryStatus)
        assertEquals(DeliveryStatus.QUEUED, msgRepoA.findById(emergencyId)?.deliveryStatus)
        assertEquals(0, msgRepoB.messages.value.size)

        // Node B reconnects and sends BEACON -> triggers auto-flush on Node A
        transportB.isConnected = true
        val beaconBytes = AntComPacketCodec.encode(
            AntComPacket(
                header = PacketHeader(
                    messageId = UUID.randomUUID().toString(),
                    senderId = "ANT-22222222",
                    destinationId = ProtocolConstants.BROADCAST_DESTINATION_ID,
                    timestampEpochMs = nowMs,
                    messageType = MessageType.BEACON,
                    ttl = 1,
                    priority = MessagePriority.NORMAL,
                    payloadLength = "Node-B".toByteArray().size
                ),
                payload = "Node-B".toByteArray()
            )
        )
        transportA.simulateReconnectFromPeer("BB:00:00:00:00:02", beaconBytes)

        // EMERGENCY must have flushed BEFORE NORMAL!
        assertEquals(listOf("URGENT medical alert", "Routine status update"), transportA.transmittedOrder)
        assertEquals(DeliveryStatus.ACKNOWLEDGED, msgRepoA.findById(emergencyId)?.deliveryStatus)
        assertEquals(DeliveryStatus.ACKNOWLEDGED, msgRepoA.findById(normalId)?.deliveryStatus)
        assertEquals(2, msgRepoB.messages.value.size)
        assertTrue(msgRepoB.findById(emergencyId)?.direction == MessageDirection.INBOUND)
    }
}

