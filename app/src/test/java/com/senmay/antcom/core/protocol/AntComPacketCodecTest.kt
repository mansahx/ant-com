package com.senmay.antcom.core.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

class AntComPacketCodecTest {

    @Test
    fun roundTripEncodeDecodePreservesAllHeaderFieldsAndUtf8Payload() {
        val messageId = UUID.randomUUID().toString()
        val payload = "DARURAT: Butuh bantuan medis di Sektor 4!".toByteArray(Charsets.UTF_8)
        val original = AntComPacket(
            header = PacketHeader(
                messageId = messageId,
                senderId = "ANT-6F600B2E",
                destinationId = "ANT-BBA0362E",
                timestampEpochMs = 1_766_115_000_123L,
                messageType = MessageType.EMERGENCY,
                ttl = 4,
                priority = MessagePriority.EMERGENCY,
                payloadLength = payload.size
            ),
            payload = payload
        )

        val encoded = AntComPacketCodec.encode(original)
        assertEquals(
            ProtocolConstants.WIRE_HEADER_BYTES + payload.size + ProtocolConstants.WIRE_CRC_BYTES,
            encoded.size
        )

        val decoded = AntComPacketCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(original, decoded)
        assertEquals(
            "DARURAT: Butuh bantuan medis di Sektor 4!",
            decoded!!.payload.toString(Charsets.UTF_8)
        )
    }

    @Test
    fun ackPayloadRoundTripPreservesExactUuid() {
        val targetId = UUID.randomUUID().toString()
        val encodedAck = AntComPacketCodec.encodeAckPayload(targetId)
        assertEquals(16, encodedAck.size)
        assertEquals(targetId, AntComPacketCodec.decodeAckPayload(encodedAck))
    }

    @Test
    fun corruptedByteTriggersCrc32Rejection() {
        val payload = "Signal check".toByteArray(Charsets.UTF_8)
        val packet = AntComPacket(
            header = PacketHeader(
                messageId = UUID.randomUUID().toString(),
                senderId = "ANT-11112222",
                destinationId = "ANT-33334444",
                timestampEpochMs = 1_700_000_000_000L,
                messageType = MessageType.DATA,
                ttl = 1,
                priority = MessagePriority.NORMAL,
                payloadLength = payload.size
            ),
            payload = payload
        )

        val wire = AntComPacketCodec.encode(packet)
        // Flip 1 bit in payload
        val corruptedPayload = wire.copyOf()
        corruptedPayload[ProtocolConstants.WIRE_HEADER_BYTES] =
            (corruptedPayload[ProtocolConstants.WIRE_HEADER_BYTES].toInt() xor 0x01).toByte()
        assertNull(AntComPacketCodec.decode(corruptedPayload))

        // Flip 1 bit in header TTL field
        val corruptedHeader = wire.copyOf()
        corruptedHeader[5] = (corruptedHeader[5].toInt() xor 0x02).toByte()
        assertNull(AntComPacketCodec.decode(corruptedHeader))
    }

    @Test
    fun invalidMagicVersionOrTruncatedBytesAreRejected() {
        val payload = "Test".toByteArray(Charsets.UTF_8)
        val wire = AntComPacketCodec.encode(
            AntComPacket(
                header = PacketHeader(
                    messageId = UUID.randomUUID().toString(),
                    senderId = "ANT-AAAA0001",
                    destinationId = "ANT-BBBB0002",
                    timestampEpochMs = 123_456L,
                    messageType = MessageType.DATA,
                    ttl = 1,
                    priority = MessagePriority.HIGH,
                    payloadLength = payload.size
                ),
                payload = payload
            )
        )

        val badMagic = wire.copyOf().also { it[0] = 0x00 }
        assertNull(AntComPacketCodec.decode(badMagic))

        val badVersion = wire.copyOf().also { it[2] = 0x7F }
        assertNull(AntComPacketCodec.decode(badVersion))

        assertNull(AntComPacketCodec.decode(wire.copyOf(wire.size - 1)))
        assertNull(AntComPacketCodec.decode(wire + byteArrayOf(0x00)))
        assertNull(AntComPacketCodec.decode(null))
        assertNull(AntComPacketCodec.decodeAckPayload(byteArrayOf(1, 2, 3)))
    }
}

