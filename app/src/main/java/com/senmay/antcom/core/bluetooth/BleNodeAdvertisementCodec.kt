package com.senmay.antcom.core.bluetooth

import com.senmay.antcom.core.common.NodeIdGenerator
import com.senmay.antcom.core.protocol.ProtocolConstants

/**
 * Decoded ANT-COM identity payload extracted from BLE Scan Response service data.
 */
data class DecodedAdvertisementPayload(
    val protocolVersion: Byte,
    val nodeId: String,
    val alias: String?
)

/**
 * Compact binary codec for BLE Scan Response service data.
 *
 * Wire layout (fits easily within the 31-byte legacy BLE scan response budget):
 * - Byte 0      : Protocol version (0x01)
 * - Bytes 1..4  : 32-bit binary node ID (from the 8 uppercase hex chars of `ANT-XXXXXXXX`)
 * - Bytes 5..20 : Optional UTF-8 node alias (truncated cleanly to <= 16 bytes)
 *
 * Total payload <= 21 bytes (+ 4 bytes 16-bit Service Data AD header = 25 bytes <= 31 bytes).
 */
object BleNodeAdvertisementCodec {
    private const val HEADER_SIZE_BYTES = 5 // 1 byte version + 4 bytes node ID
    private const val HEX_CHARS = "0123456789ABCDEF"

    fun encode(
        nodeId: String,
        alias: String,
        protocolVersion: Byte = ProtocolConstants.PROTOCOL_VERSION
    ): ByteArray {
        require(NodeIdGenerator.isValid(nodeId)) {
            "Invalid ANT-COM nodeId format: $nodeId"
        }

        val hexPart = nodeId.removePrefix(NodeIdGenerator.PREFIX)
        val idBytes = ByteArray(4)
        for (i in 0 until 4) {
            val hi = hexDigitToInt(hexPart[i * 2])
            val lo = hexDigitToInt(hexPart[i * 2 + 1])
            idBytes[i] = ((hi shl 4) or lo).toByte()
        }

        val aliasBytes = truncateUtf8(alias.trim(), AntComBleConstants.MAX_ADV_ALIAS_BYTES)
        val result = ByteArray(HEADER_SIZE_BYTES + aliasBytes.size)
        result[0] = protocolVersion
        System.arraycopy(idBytes, 0, result, 1, 4)
        if (aliasBytes.isNotEmpty()) {
            System.arraycopy(aliasBytes, 0, result, HEADER_SIZE_BYTES, aliasBytes.size)
        }
        return result
    }

    fun decode(bytes: ByteArray?): DecodedAdvertisementPayload? {
        if (bytes == null || bytes.size < HEADER_SIZE_BYTES) return null

        val version = bytes[0]
        if (version <= 0) return null

        val hex = buildString(8) {
            for (i in 1..4) {
                val value = bytes[i].toInt() and 0xFF
                append(HEX_CHARS[value ushr 4])
                append(HEX_CHARS[value and 0x0F])
            }
        }
        val nodeId = "${NodeIdGenerator.PREFIX}$hex"
        if (!NodeIdGenerator.isValid(nodeId)) return null

        val alias = if (bytes.size > HEADER_SIZE_BYTES) {
            val aliasLen = minOf(bytes.size - HEADER_SIZE_BYTES, AntComBleConstants.MAX_ADV_ALIAS_BYTES)
            bytes.copyOfRange(HEADER_SIZE_BYTES, HEADER_SIZE_BYTES + aliasLen)
                .toString(Charsets.UTF_8)
                .trim()
                .ifEmpty { null }
        } else {
            null
        }

        return DecodedAdvertisementPayload(
            protocolVersion = version,
            nodeId = nodeId,
            alias = alias
        )
    }

    private fun hexDigitToInt(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'A'..'F' -> c - 'A' + 10
        in 'a'..'f' -> c - 'a' + 10
        else -> throw IllegalArgumentException("Invalid hex char: $c")
    }

    /**
     * Truncates a string to at most [maxBytes] UTF-8 bytes without splitting multi-byte code points.
     */
    private fun truncateUtf8(text: String, maxBytes: Int): ByteArray {
        if (text.isEmpty() || maxBytes <= 0) return ByteArray(0)
        val full = text.toByteArray(Charsets.UTF_8)
        if (full.size <= maxBytes) return full

        val builder = StringBuilder()
        var currentBytes = 0
        for (ch in text) {
            val charBytes = ch.toString().toByteArray(Charsets.UTF_8).size
            if (currentBytes + charBytes > maxBytes) break
            builder.append(ch)
            currentBytes += charBytes
        }
        return builder.toString().toByteArray(Charsets.UTF_8)
    }
}

