package com.senmay.antcom.core.relay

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
import com.senmay.antcom.data.repository.DeviceRepositoryImpl
import com.senmay.antcom.data.repository.MessageRepositoryImpl
import com.senmay.antcom.domain.model.AppSettings
import com.senmay.antcom.domain.model.MessageDirection
import com.senmay.antcom.domain.repository.SettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/**
 * End-to-end 3-node JVM verification of Stage E Relay Foundation:
 * `Node A <---> Node B (Relay) <---> Node C` (Node A and Node C have NO direct BLE link).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ThreeNodeRelayEndToEndTest {

    private class FakeTime(var nowMs: Long = 500_000L) : TimeProvider {
        override fun nowEpochMs(): Long = nowMs
    }

    private class FakeSettings(
        nodeId: String,
        alias: String,
        defaultTtl: Int = 3
    ) : SettingsRepository {
        private val _settings = MutableStateFlow(
            AppSettings(
                nodeId = nodeId,
                nodeAlias = alias,
                defaultTtl = defaultTtl,
                preferEmergencyPriority = false,
                relayEnabled = true,
                applicationId = "com.senmay.antcom",
                versionName = "0.5.0",
                developerName = "Ibramansah",
                minSdk = 26
            )
        )
        override val settings: StateFlow<AppSettings> = _settings
        override fun updateNodeAlias(newAlias: String) = AppResult.Success(newAlias)
        override fun updateDefaultTtl(newTtl: Int) = AppResult.Success(newTtl)
        override fun updatePreferEmergencyPriority(enabled: Boolean) = Unit
        override fun updateRelayEnabled(enabled: Boolean) {
            _settings.value = _settings.value.copy(relayEnabled = enabled)
        }
    }

    /** Multi-peer in-memory transport mesh modeling real point-to-point BLE links. */
    private class NodeMeshTransport(
        val localAddress: String
    ) : BlePacketTransport {
        private val connectedPeers = mutableMapOf<String, NodeMeshTransport>()
        private var inboundListener: ((String, ByteArray, Boolean) -> Unit)? = null
        private var linkReadyListener: ((String) -> Unit)? = null
        private var linkClosedListener: ((String) -> Unit)? = null

        fun connectTo(remote: NodeMeshTransport) {
            connectedPeers[remote.localAddress] = remote
            remote.connectedPeers[localAddress] = this
            // Client side emits BEACON upon link ready, mirroring real AntComBleController
            linkReadyListener?.invoke(remote.localAddress)
        }

        fun disconnectFrom(remote: NodeMeshTransport) {
            connectedPeers.remove(remote.localAddress)
            remote.connectedPeers.remove(localAddress)
            linkClosedListener?.invoke(remote.localAddress)
            remote.linkClosedListener?.invoke(localAddress)
        }

        fun receivePacket(fromAddress: String, bytes: ByteArray, viaServer: Boolean) {
            inboundListener?.invoke(fromAddress, bytes, viaServer)
        }

        override fun setInboundPacketListener(
            listener: (deviceAddress: String, packetBytes: ByteArray, viaServer: Boolean) -> Unit
        ) {
            inboundListener = listener
        }

        override fun setClientLinkReadyListener(listener: (hardwareAddress: String) -> Unit) {
            linkReadyListener = listener
        }

        override fun setLinkClosedListener(listener: (hardwareAddress: String) -> Unit) {
            linkClosedListener = listener
        }

        override fun sendPacketBytes(
            hardwareAddress: String,
            packetBytes: ByteArray,
            preferredChannel: BleLinkChannel?,
            onResult: (AppResult<Unit>) -> Unit
        ) {
            val remote = connectedPeers[hardwareAddress]
            if (remote == null) {
                onResult(AppResult.Error("No link to $hardwareAddress"))
                return
            }
            onResult(AppResult.Success(Unit))
            val viaServerOnRemote = preferredChannel != BleLinkChannel.GATT_SERVER_NOTIFY
            remote.receivePacket(localAddress, packetBytes, viaServerOnRemote)
        }

        override fun isLinkActive(hardwareAddress: String): Boolean =
            connectedPeers.containsKey(hardwareAddress)

        override fun reportProtocolEvent(eventMessage: String) = Unit
    }

    @Test
    fun liveThreeNodeRelayDeliversMessageAndEndToEndAckThroughIntermediateNodeB() {
        val scope = TestScope(UnconfinedTestDispatcher())
        val clock = FakeTime()

        val transportA = NodeMeshTransport("AA:00:00:00:00:01")
        val transportB = NodeMeshTransport("BB:00:00:00:00:02")
        val transportC = NodeMeshTransport("CC:00:00:00:00:03")

        val devicesA = DeviceRepositoryImpl(ioScope = scope)
        val devicesB = DeviceRepositoryImpl(ioScope = scope)
        val devicesC = DeviceRepositoryImpl(ioScope = scope)
        val messagesA = MessageRepositoryImpl(ioScope = scope)
        val messagesB = MessageRepositoryImpl(ioScope = scope)
        val messagesC = MessageRepositoryImpl(ioScope = scope)

        val engineA = AntComProtocolEngine(
            transport = transportA,
            deviceRepository = devicesA,
            messageRepository = messagesA,
            settingsRepository = FakeSettings("ANT-AAAA0001", "Node-A", defaultTtl = 3),
            timeProvider = clock,
            scope = scope
        )
        val engineB = AntComProtocolEngine(
            transport = transportB,
            deviceRepository = devicesB,
            messageRepository = messagesB,
            settingsRepository = FakeSettings("ANT-BBBB0002", "Relay-B", defaultTtl = 3),
            timeProvider = clock,
            scope = scope
        )
        AntComProtocolEngine(
            transport = transportC,
            deviceRepository = devicesC,
            messageRepository = messagesC,
            settingsRepository = FakeSettings("ANT-CCCC0003", "Node-C", defaultTtl = 3),
            timeProvider = clock,
            scope = scope
        )

        // Establish A <-> B and B <-> C (NO direct link between A and C!)
        transportA.connectTo(transportB)
        transportB.connectTo(transportA)
        transportC.connectTo(transportB)
        transportB.connectTo(transportC)

        // Node A sends EMERGENCY packet addressed to Node C (TTL = 3)
        val sendRes = engineA.sendDirectMessage(
            destinationNodeId = "ANT-CCCC0003",
            textPayload = "Mayday from Sector 9",
            messageType = MessageType.EMERGENCY,
            priority = MessagePriority.EMERGENCY,
            ttl = 3
        )
        assertTrue(sendRes is AppResult.Success)
        val msgId = (sendRes as AppResult.Success).data.messageId

        // 1. Node C received the original message with decremented TTL (3 -> 2)
        val receivedOnC = messagesC.findById(msgId)
        assertNotNull(receivedOnC)
        assertEquals(MessageDirection.INBOUND, receivedOnC!!.direction)
        assertEquals("ANT-AAAA0001", receivedOnC.senderId)
        assertEquals("Mayday from Sector 9", receivedOnC.payload)
        assertEquals(2, receivedOnC.ttl)

        // 2. Node B recorded a RELAY audit entry and forwarded both DATA and returning ACK (2 hops)
        val relayAuditOnB = messagesB.findById("relay-$msgId")
        assertNotNull(relayAuditOnB)
        assertEquals(MessageDirection.RELAY, relayAuditOnB!!.direction)
        assertEquals(2, engineB.relayEngine.metrics.value.forwardedHopCount)
        assertEquals(0, engineB.relayEngine.metrics.value.queuedRelayCount)

        // 3. Node A received authentic end-to-end ACK from Node C -> ACKNOWLEDGED!
        val finalOnA = messagesA.findById(msgId)
        assertNotNull(finalOnA)
        assertEquals(DeliveryStatus.ACKNOWLEDGED, finalOnA!!.deliveryStatus)
    }

    @Test
    fun delayedStoreAndForwardHoldsPacketOnNodeBUntilNodeCConnectsLater() {
        val scope = TestScope(UnconfinedTestDispatcher())
        val clock = FakeTime()

        val transportA = NodeMeshTransport("AA:00:00:00:00:01")
        val transportB = NodeMeshTransport("BB:00:00:00:00:02")
        val transportC = NodeMeshTransport("CC:00:00:00:00:03")

        val messagesA = MessageRepositoryImpl(ioScope = scope)
        val messagesB = MessageRepositoryImpl(ioScope = scope)
        val messagesC = MessageRepositoryImpl(ioScope = scope)

        val engineA = AntComProtocolEngine(
            transport = transportA,
            deviceRepository = DeviceRepositoryImpl(ioScope = scope),
            messageRepository = messagesA,
            settingsRepository = FakeSettings("ANT-AAAA0001", "Node-A", defaultTtl = 3),
            timeProvider = clock,
            scope = scope,
            ackTimeoutMs = 60_000L
        )
        val engineB = AntComProtocolEngine(
            transport = transportB,
            deviceRepository = DeviceRepositoryImpl(ioScope = scope),
            messageRepository = messagesB,
            settingsRepository = FakeSettings("ANT-BBBB0002", "Relay-B", defaultTtl = 3),
            timeProvider = clock,
            scope = scope
        )
        AntComProtocolEngine(
            transport = transportC,
            deviceRepository = DeviceRepositoryImpl(ioScope = scope),
            messageRepository = messagesC,
            settingsRepository = FakeSettings("ANT-CCCC0003", "Node-C", defaultTtl = 3),
            timeProvider = clock,
            scope = scope
        )

        // Initially ONLY A <-> B are connected; Node C is completely out of range!
        transportA.connectTo(transportB)
        transportB.connectTo(transportA)

        val msgId = (
            engineA.sendDirectMessage(
                destinationNodeId = "ANT-CCCC0003",
                textPayload = "Store-and-forward rescue coordinates",
                messageType = MessageType.EMERGENCY,
                priority = MessagePriority.EMERGENCY,
                ttl = 3
            ) as AppResult.Success
            ).data.messageId

        // Node B MUST buffer the frame in relay_queue; Node A MUST remain SENT_UNACKED (NEVER ACKed yet!)
        assertEquals(1, engineB.relayEngine.metrics.value.queuedRelayCount)
        assertEquals(DeliveryStatus.SENT_UNACKED, messagesA.findById(msgId)?.deliveryStatus)
        assertEquals(0, messagesC.messages.value.size)

        // Later, Node C walks into range and connects to Relay Node B
        clock.nowMs += 5_000L
        transportC.connectTo(transportB)

        // Node B automatically flushes relay_queue -> Node C receives -> ACK relays C -> B -> A!
        assertEquals("Store-and-forward rescue coordinates", messagesC.findById(msgId)?.payload)
        assertEquals(DeliveryStatus.ACKNOWLEDGED, messagesA.findById(msgId)?.deliveryStatus)
        assertEquals(0, engineB.relayEngine.metrics.value.queuedRelayCount)
    }

    @Test
    fun spoofedAckFromIntermediateNodeNeverMarksMessageAcknowledged() {
        val scope = TestScope(UnconfinedTestDispatcher())
        val clock = FakeTime()

        val transportA = NodeMeshTransport("AA:00:00:00:00:01")
        val transportB = NodeMeshTransport("BB:00:00:00:00:02")
        val messagesA = MessageRepositoryImpl(ioScope = scope)

        val engineA = AntComProtocolEngine(
            transport = transportA,
            deviceRepository = DeviceRepositoryImpl(ioScope = scope),
            messageRepository = messagesA,
            settingsRepository = FakeSettings("ANT-AAAA0001", "Node-A", defaultTtl = 3),
            timeProvider = clock,
            scope = scope,
            ackTimeoutMs = 60_000L
        )
        AntComProtocolEngine(
            transport = transportB,
            deviceRepository = DeviceRepositoryImpl(ioScope = scope),
            messageRepository = MessageRepositoryImpl(ioScope = scope),
            settingsRepository = FakeSettings("ANT-BBBB0002", "Relay-B", defaultTtl = 3),
            timeProvider = clock,
            scope = scope
        )

        transportA.connectTo(transportB)
        transportB.connectTo(transportA)

        val msgId = (
            engineA.sendDirectMessage(
                destinationNodeId = "ANT-CCCC0003",
                textPayload = "Needs real ACK from C",
                ttl = 3
            ) as AppResult.Success
            ).data.messageId

        // Inject a forged ACK claiming senderId = ANT-BBBB0002 (intermediate relay, NOT ANT-CCCC0003)
        val ackPayload = AntComPacketCodec.encodeAckPayload(msgId)
        val spoofedAck = AntComPacketCodec.encode(
            AntComPacket(
                header = PacketHeader(
                    messageId = UUID.randomUUID().toString(),
                    senderId = "ANT-BBBB0002",
                    destinationId = "ANT-AAAA0001",
                    timestampEpochMs = clock.nowMs,
                    messageType = MessageType.ACK,
                    ttl = ProtocolConstants.DEFAULT_DIRECT_TTL,
                    priority = MessagePriority.HIGH,
                    payloadLength = ackPayload.size
                ),
                payload = ackPayload
            )
        )
        transportA.receivePacket(transportB.localAddress, spoofedAck, viaServer = false)

        // MUST remain SENT_UNACKED because senderId != destinationId (ANT-CCCC0003)
        assertEquals(DeliveryStatus.SENT_UNACKED, messagesA.findById(msgId)?.deliveryStatus)
    }
}

