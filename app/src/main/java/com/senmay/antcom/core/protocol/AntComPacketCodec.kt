package com.senmay.antcom.core.protocol

import com.senmay.antcom.core.common.NodeIdGenerator
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.zip.CRC32

/**
 * Deterministic binary wire codec for ANT-COM packets with CRC-32 integrity verification.
 *
 * Wire Format (Big-Endian):
 * - `[0..1]`   Magic bytes: `0x41, 0x43` ("AC")
 * - `[2]`      Protocol version (`0x01`)
 * - `[3]`      MessageType wire code (`0x01..0x04`)
 * - `[4]`      MessagePriority level (`0..3`)
 * - `[5]`      TTL (`1..16`)
 * - `[6..21]`  Message ID (16-byte UUID: MSB + LSB)
 * - `[22..25]` Sender Node ID (4-byte binary hex from `ANT-XXXXXXXX`)
 * - `[26..29]` Destination Node ID (4-byte binary hex from `ANT-XXXXXXXX`)
 * - `[30..37]` Timestamp UTC epoch milliseconds (64-bit signed Long)
 * - `[38..39]` Payload length (16-bit unsigned length, `0..1024`)
 * - `[40..40+N-1]` Payload bytes
 * - `[40+N..43+N]` CRC-32 checksum over bytes `[0..40+N-1]`
 */
object AntComPacketCodec {
    private const val HEX_CHARS = "0123456789ABCDEF"
    private const val ACK_UUID_BYTE_SIZE = 16

    fun encode(packet: AntComPacket): ByteArray {
        val header = packet.header
        val messageUuid = UUID.fromString(header.messageId)
        val senderBytes = encodeNodeId(header.senderId)
        val destinationBytes = encodeNodeId(header.destinationId)
        val payloadBytes = packet.payload

        val totalSize = ProtocolConstants.WIRE_HEADER_BYTES +
            payloadBytes.size +
            ProtocolConstants.WIRE_CRC_BYTES

        val buffer = ByteBuffer.allocate(totalSize).order(ByteOrder.BIG_ENDIAN)
        buffer.put(ProtocolConstants.MAGIC_BYTE_0)
        buffer.put(ProtocolConstants.MAGIC_BYTE_1)
        buffer.put(header.protocolVersion)
        buffer.put(header.messageType.wireCode)
        buffer.put(header.priority.level.toByte())
        buffer.put(header.ttl.toByte())
        buffer.putLong(messageUuid.mostSignificantBits)
        buffer.putLong(messageUuid.leastSignificantBits)
        buffer.put(senderBytes)
        buffer.put(destinationBytes)
        buffer.putLong(header.timestampEpochMs)
        buffer.putShort(payloadBytes.size.toShort())
        buffer.put(payloadBytes)

        val array = buffer.array()
        val crcValue = computeCrc32(array, 0, totalSize - ProtocolConstants.WIRE_CRC_BYTES)
        buffer.putInt(crcValue)
        return array
    }

    fun decode(bytes: ByteArray?): AntComPacket? {
        if (bytes == null || bytes.size < ProtocolConstants.MIN_WIRE_PACKET_BYTES) return null

        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val magic0 = buffer.get()
        val magic1 = buffer.get()
        if (magic0 != ProtocolConstants.MAGIC_BYTE_0 || magic1 != ProtocolConstants.MAGIC_BYTE_1) {
            return null
        }

        val version = buffer.get()
        if (version != ProtocolConstants.PROTOCOL_VERSION) return null

        val messageType = MessageType.fromWireCode(buffer.get()) ?: return null
        val priority = MessagePriority.fromLevel(buffer.get().toInt() and 0xFF) ?: return null
        val ttl = buffer.get().toInt() and 0xFF
        if (ttl !in ProtocolConstants.MIN_TTL..ProtocolConstants.MAX_TTL) return null

        val msb = buffer.long
        val lsb = buffer.long
        val messageId = UUID(msb, lsb).toString()

        val senderBytes = ByteArray(4).also { buffer.get(it) }
        val destinationBytes = ByteArray(4).also { buffer.get(it) }
        val senderId = decodeNodeId(senderBytes)
        val destinationId = decodeNodeId(destinationBytes)

        val timestampEpochMs = buffer.long
        val payloadLength = buffer.short.toInt() and 0xFFFF
        if (payloadLength > ProtocolConstants.MAX_PAYLOAD_BYTES) return null

        val expectedTotal = ProtocolConstants.WIRE_HEADER_BYTES +
            payloadLength +
            ProtocolConstants.WIRE_CRC_BYTES
        if (bytes.size != expectedTotal) return null

        val payload = ByteArray(payloadLength).also { buffer.get(it) }
        val receivedCrc = buffer.int
        val computedCrc = computeCrc32(bytes, 0, expectedTotal - ProtocolConstants.WIRE_CRC_BYTES)
        if (receivedCrc != computedCrc) return null

        return try {
            AntComPacket(
                header = PacketHeader(
                    protocolVersion = version,
                    messageId = messageId,
                    senderId = senderId,
                    destinationId = destinationId,
                    timestampEpochMs = timestampEpochMs,
                    messageType = messageType,
                    ttl = ttl,
                    priority = priority,
                    payloadLength = payloadLength
                ),
                payload = payload
            )
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /** Encodes an acknowledged message UUID into a compact 16-byte ACK payload. */
    fun encodeAckPayload(acknowledgedMessageId: String): ByteArray {
        val uuid = UUID.fromString(acknowledgedMessageId)
        return ByteBuffer.allocate(ACK_UUID_BYTE_SIZE)
            .order(ByteOrder.BIG_ENDIAN)
            .putLong(uuid.mostSignificantBits)
            .putLong(uuid.leastSignificantBits)
            .array()
    }

    /** Decodes a 16-byte ACK payload back into the acknowledged message UUID string. */
    fun decodeAckPayload(payload: ByteArray): String? {
        if (payload.size != ACK_UUID_BYTE_SIZE) return null
        val buffer = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN)
        return UUID(buffer.long, buffer.long).toString()
    }

    private fun encodeNodeId(nodeId: String): ByteArray {
        require(NodeIdGenerator.isValid(nodeId)) {
            "Invalid ANT-COM nodeId for wire encoding: $nodeId"
        }
        val hexPart = nodeId.removePrefix(NodeIdGenerator.PREFIX)
        val out = ByteArray(4)
        for (i in 0 until 4) {
            val hi = hexDigitToInt(hexPart[i * 2])
            val lo = hexDigitToInt(hexPart[i * 2 + 1])
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun decodeNodeId(bytes: ByteArray): String {
        val hex = buildString(8) {
            for (b in bytes) {
                val value = b.toInt() and 0xFF
                append(HEX_CHARS[value ushr 4])
                append(HEX_CHARS[value and 0x0F])
            }
        }
        return "${NodeIdGenerator.PREFIX}$hex"
    }

    private fun hexDigitToInt(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'A'..'F' -> c - 'A' + 10
        in 'a'..'f' -> c - 'a' + 10
        else -> throw IllegalArgumentException("Invalid hex digit: $c")
    }

    private fun computeCrc32(bytes: ByteArray, offset: Int, length: Int): Int {
        val crc = CRC32()
        crc.update(bytes, offset, length)
        return crc.value.toInt()
    }
}

