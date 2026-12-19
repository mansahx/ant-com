package com.senmay.antcom.core.protocol

import org.junit.Assert.assertEquals
import org.junit.Test

class ProtocolModelsTest {

    @Test
    fun validPacketHeaderConstructsSuccessfully() {
        val header = PacketHeader(
            messageId = "msg-001",
            senderId = "ANT-1111AAAA",
            destinationId = "ANT-2222BBBB",
            timestampEpochMs = 1_700_000_000_000L,
            messageType = MessageType.EMERGENCY,
            ttl = 3,
            priority = MessagePriority.EMERGENCY,
            payloadLength = 64
        )

        assertEquals(ProtocolConstants.PROTOCOL_VERSION, header.protocolVersion)
        assertEquals(3, header.ttl)
        assertEquals(MessagePriority.EMERGENCY, header.priority)
    }

    @Test(expected = IllegalArgumentException::class)
    fun packetHeaderRejectsZeroTtl() {
        PacketHeader(
            messageId = "msg-002",
            senderId = "ANT-1111AAAA",
            destinationId = "ANT-2222BBBB",
            timestampEpochMs = 1_700_000_000_000L,
            messageType = MessageType.DATA,
            ttl = 0,
            priority = MessagePriority.NORMAL,
            payloadLength = 10
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun packetHeaderRejectsOversizedPayload() {
        PacketHeader(
            messageId = "msg-003",
            senderId = "ANT-1111AAAA",
            destinationId = "ANT-2222BBBB",
            timestampEpochMs = 1_700_000_000_000L,
            messageType = MessageType.DATA,
            ttl = 1,
            priority = MessagePriority.NORMAL,
            payloadLength = ProtocolConstants.MAX_PAYLOAD_BYTES + 1
        )
    }

    @Test
    fun messageTypesHaveUniqueWireCodes() {
        val codes = MessageType.entries.map { it.wireCode }.toSet()
        assertEquals(MessageType.entries.size, codes.size)
    }
}

