package com.senmay.antcom.core.protocol

/**
 * Canonical communication protocol constants and frame contract for ANT-COM (Stage C).
 */
object ProtocolConstants {
    const val MAGIC_BYTE_0: Byte = 0x41 // 'A'
    const val MAGIC_BYTE_1: Byte = 0x43 // 'C'
    const val PROTOCOL_VERSION: Byte = 0x01
    const val BROADCAST_DESTINATION_ID: String = "ANT-FFFFFFFF"
    const val MIN_TTL: Int = 1
    const val MAX_TTL: Int = 16
    const val DEFAULT_DIRECT_TTL: Int = 1
    const val MAX_PAYLOAD_BYTES: Int = 1024

    /** Fixed binary header size: 2B magic + 1B ver + 1B type + 1B prio + 1B ttl + 16B UUID + 4B src + 4B dst + 8B ts + 2B len = 40B */
    const val WIRE_HEADER_BYTES: Int = 40
    const val WIRE_CRC_BYTES: Int = 4
    const val MIN_WIRE_PACKET_BYTES: Int = WIRE_HEADER_BYTES + WIRE_CRC_BYTES

    /** Explicit ACK verification timeout and retry policy. */
    const val ACK_TIMEOUT_MS: Long = 6_000L
    const val MAX_TRANSMIT_ATTEMPTS: Int = 3
}

enum class MessageType(val wireCode: Byte) {
    DATA(0x01),
    ACK(0x02),
    BEACON(0x03),
    EMERGENCY(0x04);

    companion object {
        fun fromWireCode(code: Byte): MessageType? = entries.firstOrNull { it.wireCode == code }
    }
}

enum class MessagePriority(val level: Int, val label: String) {
    LOW(0, "Low"),
    NORMAL(1, "Normal"),
    HIGH(2, "High"),
    EMERGENCY(3, "Emergency");

    companion object {
        fun fromLevel(level: Int): MessagePriority? = entries.firstOrNull { it.level == level }
    }
}

/**
 * Explicit delivery lifecycle. A message MUST ONLY reach [ACKNOWLEDGED]
 * after a verified receiver ACK packet matching its messageId is received.
 */
enum class DeliveryStatus(val label: String) {
    QUEUED("Queued"),
    TRANSMITTING("Transmitting"),
    SENT_UNACKED("Sent (Awaiting ACK)"),
    ACKNOWLEDGED("Acknowledged"),
    FAILED("Failed")
}

/**
 * Immutable logical header for all ANT-COM frames.
 */
data class PacketHeader(
    val protocolVersion: Byte = ProtocolConstants.PROTOCOL_VERSION,
    val messageId: String,
    val senderId: String,
    val destinationId: String,
    val timestampEpochMs: Long,
    val messageType: MessageType,
    val ttl: Int,
    val priority: MessagePriority,
    val payloadLength: Int
) {
    init {
        require(messageId.isNotBlank()) { "messageId must not be blank" }
        require(senderId.isNotBlank()) { "senderId must not be blank" }
        require(destinationId.isNotBlank()) { "destinationId must not be blank" }
        require(ttl in ProtocolConstants.MIN_TTL..ProtocolConstants.MAX_TTL) {
            "ttl must be between ${ProtocolConstants.MIN_TTL} and ${ProtocolConstants.MAX_TTL}"
        }
        require(payloadLength in 0..ProtocolConstants.MAX_PAYLOAD_BYTES) {
            "payloadLength must be within 0..${ProtocolConstants.MAX_PAYLOAD_BYTES}"
        }
    }
}

/**
 * Complete validated ANT-COM protocol packet combining header and payload bytes.
 */
data class AntComPacket(
    val header: PacketHeader,
    val payload: ByteArray
) {
    init {
        require(payload.size == header.payloadLength) {
            "payload size (${payload.size}) must match header.payloadLength (${header.payloadLength})"
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AntComPacket) return false
        return header == other.header && payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = header.hashCode()
        result = 31 * result + payload.contentHashCode()
        return result
    }
}
