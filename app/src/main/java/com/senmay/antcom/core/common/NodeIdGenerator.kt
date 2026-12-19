package com.senmay.antcom.core.common

import java.security.SecureRandom

/**
 * Generates and validates deterministic-format local ANT-COM node identifiers.
 * Format: ANT-XXXXXXXX (8 uppercase hexadecimal characters).
 */
object NodeIdGenerator {
    const val PREFIX = "ANT-"
    private const val HEX_CHARS = "0123456789ABCDEF"
    private const val ID_HEX_LENGTH = 8
    private val NODE_ID_REGEX = Regex("^ANT-[0-9A-F]{8}$")
    private val secureRandom = SecureRandom()

    fun generate(): String {
        val bytes = ByteArray(ID_HEX_LENGTH / 2)
        secureRandom.nextBytes(bytes)
        val hex = buildString(ID_HEX_LENGTH) {
            for (byte in bytes) {
                val value = byte.toInt() and 0xFF
                append(HEX_CHARS[value ushr 4])
                append(HEX_CHARS[value and 0x0F])
            }
        }
        return "$PREFIX$hex"
    }

    fun isValid(nodeId: String): Boolean = NODE_ID_REGEX.matches(nodeId)

    fun defaultAliasFor(nodeId: String): String {
        val suffix = nodeId.removePrefix(PREFIX).takeLast(4).ifEmpty { "0000" }
        return "Node-$suffix"
    }
}

