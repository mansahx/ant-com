package com.senmay.antcom.core.protocol

import com.senmay.antcom.core.bluetooth.BleLinkChannel
import com.senmay.antcom.core.bluetooth.BlePacketTransport
import com.senmay.antcom.core.bluetooth.BleScanSighting
import com.senmay.antcom.core.bluetooth.GattNodeMetadata
import com.senmay.antcom.core.common.AppResult
import com.senmay.antcom.core.common.TimeProvider
import com.senmay.antcom.data.repository.DeviceRepositoryImpl
import com.senmay.antcom.data.repository.MessageRepositoryImpl
import com.senmay.antcom.domain.model.AppSettings
import com.senmay.antcom.domain.model.MessageDirection
import com.senmay.antcom.domain.model.PeerConnectionState
import com.senmay.antcom.domain.repository.SettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AntComProtocolEngineTest {

    private class FakeTimeProvider(var currentMs: Long = 1_766_115_000_000L) : TimeProvider {
        override fun nowEpochMs(): Long = currentMs
    }

    private class FakeSettingsRepository(
        nodeId: String,
        alias: String
    ) : SettingsRepository {
        private val _settings = MutableStateFlow(
            AppSettings(
                nodeId = nodeId,
                nodeAlias = alias,
                defaultTtl = 1,
                preferEmergencyPriority = false,
                applicationId = "com.senmay.antcom",
                versionName = "0.3.0",
                developerName = "Ibramansah",
                minSdk = 26
            )
        )
        override val settings: StateFlow<AppSettings> = _settings
        override fun updateNodeAlias(newAlias: String) = AppResult.Success(newAlias)
        override fun updateDefaultTtl(newTtl: Int) = AppResult.Success(newTtl)
        override fun updatePreferEmergencyPriority(enabled: Boolean) = Unit
    }

    private class InMemoryBleTransport(
        private val localAddress: String
    ) : BlePacketTransport {
        var remoteEndpoint: InMemoryBleTransport? = null
        var linkActive: Boolean = true
        var dropOutboundAck: Boolean = false
        var corruptNextPacket: Boolean = false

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

        fun simulateClientLinkReady(remoteAddress: String) {
            linkReadyListener?.invoke(remoteAddress)
        }

        fun deliverRaw(fromAddress: String, bytes: ByteArray, viaServer: Boolean) {
            inboundListener?.invoke(fromAddress, bytes, viaServer)
        }

        override fun sendPacketBytes(
            hardwareAddress: String,
            packetBytes: ByteArray,
            preferredChannel: BleLinkChannel?,
            onResult: (AppResult<Unit>) -> Unit
        ) {
            if (!linkActive) {
                onResult(AppResult.Error("Simulated link disconnected"))
                return
            }
            val decoded = AntComPacketCodec.decode(packetBytes)
            onResult(AppResult.Success(Unit))

            if (dropOutboundAck && decoded?.header?.messageType == MessageType.ACK) {
                return
            }

            val wireToDeliver = if (corruptNextPacket) {
                corruptNextPacket = false
                packetBytes.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0xFF).toByte() }
            } else {
                packetBytes
            }

            val viaServerOnRemote = preferredChannel != BleLinkChannel.GATT_SERVER_NOTIFY
            remoteEndpoint?.deliverRaw(localAddress, wireToDeliver, viaServerOnRemote)
        }

        override fun isLinkActive(hardwareAddress: String): Boolean = linkActive

        override fun reportProtocolEvent(eventMessage: String) = Unit
    }

    @Test
    fun bidirectionalExchangeBetweenClientAndServerAchievesExplicitAckInBothDirections() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val clock = FakeTimeProvider(10_000L)

        val macA = "AA:00:00:00:00:01"
        val macB = "BB:00:00:00:00:02"
        val transportA = InMemoryBleTransport(macA)
        val transportB = InMemoryBleTransport(macB)
        transportA.remoteEndpoint = transportB
        transportB.remoteEndpoint = transportA

        val devicesA = DeviceRepositoryImpl()
        val devicesB = DeviceRepositoryImpl()
        val messagesA = MessageRepositoryImpl()
        val messagesB = MessageRepositoryImpl()
        val settingsA = FakeSettingsRepository("ANT-6F600B2E", "Node-0B2E")
        val settingsB = FakeSettingsRepository("ANT-BBA0362E", "Node-362E")

        val engineA = AntComProtocolEngine(
            transport = transportA,
            deviceRepository = devicesA,
            messageRepository = messagesA,
            settingsRepository = settingsA,
            timeProvider = clock,
            scope = scope,
            ackTimeoutMs = 1_000L,
            maxAttempts = 2
        )
        val engineB = AntComProtocolEngine(
            transport = transportB,
            deviceRepository = devicesB,
            messageRepository = messagesB,
            settingsRepository = settingsB,
            timeProvider = clock,
            scope = scope,
            ackTimeoutMs = 1_000L,
            maxAttempts = 2
        )

        // Phone A discovers & connects to Phone B (GATT Client -> GATT Server)
        devicesA.upsertScanSighting(BleScanSighting(macB, "ANT-BBA0362E", "Node-362E", -70, clock.currentMs))
        devicesA.applyVerifiedMetadata(macB, GattNodeMetadata(1, "ANT-BBA0362E", "Node-362E", "0.3.0"), clock.currentMs)
        devicesA.updateConnectionState(macB, PeerConnectionState.CONNECTED, negotiatedMtu = 517)

        // Firing link ready sends BEACON from A -> B so B learns A is CONNECTED without opening a second BLE link
        transportA.simulateClientLinkReady(macB)
        assertEquals(1, devicesB.discoveredPeers.value.size)
        assertEquals("ANT-6F600B2E", devicesB.discoveredPeers.value.single().nodeId)
        assertEquals(PeerConnectionState.CONNECTED, devicesB.discoveredPeers.value.single().connectionState)

        // 1. Phone A sends EMERGENCY packet to Phone B
        clock.currentMs = 11_000L
        val sendResultA = engineA.sendDirectMessage(
            destinationNodeId = "ANT-BBA0362E",
            textPayload = "Emergency beacon from Sector 1",
            messageType = MessageType.EMERGENCY,
            priority = MessagePriority.EMERGENCY
        )
        assertTrue(sendResultA is AppResult.Success)
        val sentMsgA = (sendResultA as AppResult.Success).data

        // Phone B received inbound message and replied ACK -> Phone A marks ACKNOWLEDGED
        val storedOnA = messagesA.findById(sentMsgA.messageId)
        assertNotNull(storedOnA)
        assertEquals(DeliveryStatus.ACKNOWLEDGED, storedOnA!!.deliveryStatus)
        assertNotNull(storedOnA.acknowledgedAtEpochMs)

        val storedOnB = messagesB.findById(sentMsgA.messageId)
        assertNotNull(storedOnB)
        assertEquals(MessageDirection.INBOUND, storedOnB!!.direction)
        assertEquals("Emergency beacon from Sector 1", storedOnB.payload)

        // 2. Phone B replies back over the SAME single BLE connection via GATT Server TX Notify
        clock.currentMs = 12_000L
        val sendResultB = engineB.sendDirectMessage(
            destinationNodeId = "ANT-6F600B2E",
            textPayload = "Received loud and clear",
            messageType = MessageType.DATA,
            priority = MessagePriority.NORMAL
        )
        assertTrue(sendResultB is AppResult.Success)
        val sentMsgB = (sendResultB as AppResult.Success).data

        // Phone A received it and replied ACK via GATT Client RX Write -> Phone B marks ACKNOWLEDGED
        assertEquals(DeliveryStatus.ACKNOWLEDGED, messagesB.findById(sentMsgB.messageId)?.deliveryStatus)
        assertEquals("Received loud and clear", messagesA.findById(sentMsgB.messageId)?.payload)
        assertEquals(MessageDirection.INBOUND, messagesA.findById(sentMsgB.messageId)?.direction)
    }

    @Test
    fun missingReceiverAckNeverMarksDeliveredAndFailsAfterRetries() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val clock = FakeTimeProvider(20_000L)

        val macA = "AA:00:00:00:00:01"
        val macB = "BB:00:00:00:00:02"
        val transportA = InMemoryBleTransport(macA)
        val transportB = InMemoryBleTransport(macB).apply { dropOutboundAck = true }
        transportA.remoteEndpoint = transportB
        transportB.remoteEndpoint = transportA

        val devicesA = DeviceRepositoryImpl()
        val devicesB = DeviceRepositoryImpl()
        val messagesA = MessageRepositoryImpl()
        val messagesB = MessageRepositoryImpl()

        val engineA = AntComProtocolEngine(
            transport = transportA,
            deviceRepository = devicesA,
            messageRepository = messagesA,
            settingsRepository = FakeSettingsRepository("ANT-11111111", "Node-A"),
            timeProvider = clock,
            scope = scope,
            ackTimeoutMs = 1_000L,
            maxAttempts = 2
        )
        AntComProtocolEngine(
            transport = transportB,
            deviceRepository = devicesB,
            messageRepository = messagesB,
            settingsRepository = FakeSettingsRepository("ANT-22222222", "Node-B"),
            timeProvider = clock,
            scope = scope,
            ackTimeoutMs = 1_000L,
            maxAttempts = 2
        )

        devicesA.upsertScanSighting(BleScanSighting(macB, "ANT-22222222", "Node-B", -65, clock.currentMs))
        devicesA.updateConnectionState(macB, PeerConnectionState.CONNECTED, negotiatedMtu = 517)

        val result = engineA.sendDirectMessage("ANT-22222222", "Testing dropped ACK")
        val msgId = (result as AppResult.Success).data.messageId

        // Immediately after GATT write succeeds with no ACK, MUST be SENT_UNACKED (never ACKNOWLEDGED)
        assertEquals(DeliveryStatus.SENT_UNACKED, messagesA.findById(msgId)?.deliveryStatus)

        // Advance past attempt 1 timeout -> triggers retry 2
        scope.advanceTimeBy(1_050L)
        scope.runCurrent()
        assertEquals(DeliveryStatus.SENT_UNACKED, messagesA.findById(msgId)?.deliveryStatus)
        assertEquals(1, messagesA.findById(msgId)?.retryCount)

        // Duplicate delivery on B must NOT create 2 inbox rows
        assertEquals(1, messagesB.messages.value.size)

        // Advance past attempt 2 timeout -> must honestly transition to FAILED
        scope.advanceTimeBy(1_050L)
        scope.runCurrent()
        assertEquals(DeliveryStatus.FAILED, messagesA.findById(msgId)?.deliveryStatus)
        assertNotNull(messagesA.findById(msgId)?.failureReason)
    }

    @Test
    fun corruptedCrcFrameIsDroppedWithoutCreatingInboundMessageOrAck() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val clock = FakeTimeProvider(30_000L)

        val macA = "AA:00:00:00:00:01"
        val macB = "BB:00:00:00:00:02"
        val transportA = InMemoryBleTransport(macA).apply { corruptNextPacket = true }
        val transportB = InMemoryBleTransport(macB)
        transportA.remoteEndpoint = transportB
        transportB.remoteEndpoint = transportA

        val devicesA = DeviceRepositoryImpl()
        val messagesA = MessageRepositoryImpl()
        val messagesB = MessageRepositoryImpl()

        val engineA = AntComProtocolEngine(
            transport = transportA,
            deviceRepository = devicesA,
            messageRepository = messagesA,
            settingsRepository = FakeSettingsRepository("ANT-AAAAAAAA", "Node-A"),
            timeProvider = clock,
            scope = scope,
            ackTimeoutMs = 500L,
            maxAttempts = 1
        )
        AntComProtocolEngine(
            transport = transportB,
            deviceRepository = DeviceRepositoryImpl(),
            messageRepository = messagesB,
            settingsRepository = FakeSettingsRepository("ANT-BBBBBBBB", "Node-B"),
            timeProvider = clock,
            scope = scope,
            ackTimeoutMs = 500L,
            maxAttempts = 1
        )

        devicesA.upsertScanSighting(BleScanSighting(macB, "ANT-BBBBBBBB", "Node-B", -70, clock.currentMs))
        devicesA.updateConnectionState(macB, PeerConnectionState.CONNECTED, negotiatedMtu = 517)

        val msgId = (engineA.sendDirectMessage("ANT-BBBBBBBB", "Corrupted in transit") as AppResult.Success)
            .data.messageId

        // Receiver B must drop the corrupted frame completely
        assertEquals(0, messagesB.messages.value.size)
        // Sender A never receives an ACK -> fails after timeout
        scope.advanceTimeBy(600L)
        scope.runCurrent()
        assertEquals(DeliveryStatus.FAILED, messagesA.findById(msgId)?.deliveryStatus)
    }
}

