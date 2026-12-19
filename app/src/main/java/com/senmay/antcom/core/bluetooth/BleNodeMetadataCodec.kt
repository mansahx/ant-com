package com.senmay.antcom.core.bluetooth

import com.senmay.antcom.core.common.NodeIdGenerator
import com.senmay.antcom.core.protocol.ProtocolConstants

/**
 * Full node identity metadata exchanged over the GATT `NODE_METADATA` READ characteristic.
 */
data class GattNodeMetadata(
    val protocolVersion: Int,
    val nodeId: String,
    val alias: String,
    val appVersion: String
)

/**
 * UTF-8 pipe-delimited codec for the GATT `NODE_METADATA` READ characteristic.
 * Format: `ANT1|<nodeId>|<sanitizedAlias>|<appVersion>`
 */
object BleNodeMetadataCodec {
    private const val MAGIC_PREFIX = "ANT"
    private const val DELIMITER = "|"
    private const val MAX_ALIAS_CHARS = 24

    fun encode(
        nodeId: String,
        alias: String,
        appVersion: String,
        protocolVersion: Int = ProtocolConstants.PROTOCOL_VERSION.toInt()
    ): ByteArray {
        require(NodeIdGenerator.isValid(nodeId)) { "Invalid ANT-COM nodeId: $nodeId" }
        val cleanAlias = alias
            .replace(DELIMITER, " ")
            .replace("\n", " ")
            .replace("\r", " ")
            .trim()
            .take(MAX_ALIAS_CHARS)
            .ifEmpty { NodeIdGenerator.defaultAliasFor(nodeId) }
        val cleanAppVersion = appVersion.replace(DELIMITER, "").trim().ifEmpty { "0.2.0" }
        val wire = "$MAGIC_PREFIX$protocolVersion$DELIMITER$nodeId$DELIMITER$cleanAlias$DELIMITER$cleanAppVersion"
        return wire.toByteArray(Charsets.UTF_8)
    }

    fun decode(bytes: ByteArray?): GattNodeMetadata? {
        if (bytes == null || bytes.isEmpty()) return null
        val text = bytes.toString(Charsets.UTF_8).trim()
        val parts = text.split(DELIMITER)
        if (parts.size < 4) return null

        val header = parts[0]
        if (!header.startsWith(MAGIC_PREFIX)) return null
        val protocolVersion = header.removePrefix(MAGIC_PREFIX).toIntOrNull() ?: return null
        if (protocolVersion <= 0) return null

        val nodeId = parts[1].trim()
        if (!NodeIdGenerator.isValid(nodeId)) return null

        val alias = parts[2].trim().ifEmpty { NodeIdGenerator.defaultAliasFor(nodeId) }
        val appVersion = parts[3].trim().ifEmpty { "unknown" }

        return GattNodeMetadata(
            protocolVersion = protocolVersion,
            nodeId = nodeId,
            alias = alias,
            appVersion = appVersion
        )
    }
}

