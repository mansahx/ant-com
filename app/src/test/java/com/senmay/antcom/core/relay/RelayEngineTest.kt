package com.senmay.antcom.core.relay

import com.senmay.antcom.core.bluetooth.BleLinkChannel
import com.senmay.antcom.core.common.TimeProvider
import com.senmay.antcom.core.protocol.AntComPacket
import com.senmay.antcom.core.protocol.AntComPacketCodec
import com.senmay.antcom.core.protocol.MessagePriority
import com.senmay.antcom.core.protocol.MessageType
import com.senmay.antcom.core.protocol.PacketHeader
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class RelayEngineTest {

    private class FakeClock(var nowMs: Long = 100_000L) : TimeProvider {
        override fun nowEpochMs(): Long = nowMs
    }

    private fun makePacket(
        messageId: String = UUID.randomUUID().toString(),
        senderId: String = "ANT-AAAA0001",
        destinationId: String = "ANT-CCCC0003",
        ttl: Int = 3,
        priority: MessagePriority = MessagePriority.NORMAL,
        payloadText: String = "Relay payload"
    ): AntComPacket {
        val bytes = payloadText.toByteArray(Charsets.UTF_8)
        return AntComPacket(
            header = PacketHeader(
                messageId = messageId,
                senderId = senderId,
                destinationId = destinationId,
                timestampEpochMs = 100_000L,
                messageType = if (priority == MessagePriority.EMERGENCY) MessageType.EMERGENCY else MessageType.DATA,
                ttl = ttl,
                priority = priority,
                payloadLength = bytes.size
            ),
            payload = bytes
        )
    }

    @Test
    fun ttlOnePacketIsDroppedAndTtlGreaterThanOneIsDecrementedWithValidCrc() {
        val clock = FakeClock()
        val engine = RelayEngine(clock, TestScope(UnconfinedTestDispatcher()))

        val expired = makePacket(ttl = 1)
        val expiredResult = engine.evaluatePacketForRelay(expired, "ANT-AAAA0001") { true }
        assertTrue(expiredResult is RelayEvaluationResult.DroppedExpiredTtl)
        assertEquals(1, engine.metrics.value.droppedExpiredTtlCount)

        val valid = makePacket(ttl = 4)
        val validResult = engine.evaluatePacketForRelay(valid, "ANT-AAAA0001") { true }
        assertTrue(validResult is RelayEvaluationResult.EnqueuedForRelay)
        val enqueued = (validResult as RelayEvaluationResult.EnqueuedForRelay).item
        assertEquals(3, enqueued.remainingTtl)

        // Verify decremented wire bytes pass CRC-32 decode cleanly
        val decodedWire = AntComPacketCodec.decode(enqueued.wireBytes)
        assertNotNull(decodedWire)
        assertEquals(3, decodedWire!!.header.ttl)
        assertEquals(valid.header.messageId, decodedWire.header.messageId)
    }

    @Test
    fun duplicatePacketIsDroppedAndNeverLoopsBackToSenderOrIngressNeighbor() {
        val clock = FakeClock()
        val engine = RelayEngine(clock, TestScope(UnconfinedTestDispatcher()))

        // Register sender A and another neighbor D (destination C is not yet connected)
        engine.registerNeighbor("ANT-AAAA0001", "AA:01", BleLinkChannel.GATT_SERVER_NOTIFY)
        engine.registerNeighbor("ANT-DDDD0004", "DD:04", BleLinkChannel.GATT_CLIENT_WRITE)

        val packet = makePacket(senderId = "ANT-AAAA0001", destinationId = "ANT-CCCC0003", ttl = 3)
        val first = engine.evaluatePacketForRelay(packet, "ANT-AAAA0001") { true }
        assertTrue(first is RelayEvaluationResult.EnqueuedForRelay)
        val directives = (first as RelayEvaluationResult.EnqueuedForRelay).immediateDirectives
        // MUST only target D, never back to sender/ingress A
        assertEquals(1, directives.size)
        assertEquals("ANT-DDDD0004", directives.single().targetNeighbor.nodeId)

        // Mark forwarded to D; subsequent store-and-forward for D must NOT re-forward
        engine.markHopForwarded(packet.header.messageId, "ANT-DDDD0004", wasFinalDestinationHop = false)
        val neighborD = engine.resolveNeighbor("ANT-DDDD0004") { true }!!
        assertTrue(engine.collectStoreAndForwardForNeighbor(neighborD) { true }.isEmpty())

        // Same packet arriving again must be dropped as duplicate
        val duplicate = engine.evaluatePacketForRelay(packet, "ANT-DDDD0004") { true }
        assertTrue(duplicate is RelayEvaluationResult.DroppedDuplicate)
        assertEquals(1, engine.metrics.value.droppedDuplicateCount)
    }

    @Test
    fun storeAndForwardFlushesEmergencyFirstAndClearsItemUponFinalDestinationHop() {
        val clock = FakeClock()
        val engine = RelayEngine(clock, TestScope(UnconfinedTestDispatcher()))

        val normal = makePacket(priority = MessagePriority.NORMAL, payloadText = "Normal msg", ttl = 3)
        clock.nowMs += 10L
        val emergency = makePacket(priority = MessagePriority.EMERGENCY, payloadText = "Emergency msg", ttl = 3)

        // Both buffered while destination C is offline
        engine.evaluatePacketForRelay(normal, "ANT-AAAA0001") { true }
        engine.evaluatePacketForRelay(emergency, "ANT-AAAA0001") { true }
        assertEquals(2, engine.metrics.value.queuedRelayCount)

        // Destination C connects later
        val neighborC = engine.registerNeighbor("ANT-CCCC0003", "CC:03", BleLinkChannel.GATT_CLIENT_WRITE)
        val directives = engine.collectStoreAndForwardForNeighbor(neighborC) { true }

        assertEquals(2, directives.size)
        assertEquals(emergency.header.messageId, directives[0].item.messageId)
        assertTrue(directives[0].isFinalDestinationHop)
        assertEquals(normal.header.messageId, directives[1].item.messageId)
        assertTrue(directives[1].isFinalDestinationHop)

        // Marking final destination hops forwarded clears them from relay_queue
        directives.forEach { d ->
            engine.markHopForwarded(d.item.messageId, "ANT-CCCC0003", wasFinalDestinationHop = true)
        }
        assertEquals(0, engine.metrics.value.queuedRelayCount)
        assertEquals(2, engine.metrics.value.forwardedHopCount)
    }

    @Test
    fun disabledRelayDropsNonLocalPackets() {
        val clock = FakeClock()
        val engine = RelayEngine(clock, TestScope(UnconfinedTestDispatcher()))
        engine.setRelayEnabled(false)

        val result = engine.evaluatePacketForRelay(makePacket(ttl = 4), "ANT-AAAA0001") { true }
        assertTrue(result is RelayEvaluationResult.DroppedRelayDisabled)
        assertEquals(0, engine.metrics.value.queuedRelayCount)
    }
}

