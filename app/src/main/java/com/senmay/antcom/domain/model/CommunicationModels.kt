package com.senmay.antcom.domain.model

import com.senmay.antcom.core.protocol.DeliveryStatus
import com.senmay.antcom.core.protocol.MessagePriority
import com.senmay.antcom.core.protocol.MessageType

enum class PeerConnectionState(val label: String) {
    DISCOVERED("Discovered"),
    CONNECTING("Connecting"),
    CONNECTED("Connected"),
    DISCONNECTED("Disconnected"),
    ERROR("Link Error")
}

data class PeerDevice(
    val nodeId: String,
    val alias: String,
    val hardwareAddress: String?,
    val rssiDbm: Int,
    val connectionState: PeerConnectionState,
    val lastSeenEpochMs: Long,
    val negotiatedMtu: Int? = null,
    val isIdentityVerifiedViaGatt: Boolean = false,
    val lastError: String? = null
)

enum class MessageDirection(val label: String) {
    OUTBOUND("Outbound"),
    INBOUND("Inbound"),
    RELAY("Relay")
}

data class AntMessage(
    val messageId: String,
    val senderId: String,
    val destinationId: String,
    val payload: String,
    val messageType: MessageType,
    val priority: MessagePriority,
    val ttl: Int,
    val deliveryStatus: DeliveryStatus,
    val direction: MessageDirection,
    val createdAtEpochMs: Long,
    val acknowledgedAtEpochMs: Long? = null,
    val retryCount: Int = 0,
    val failureReason: String? = null
)

enum class RelayEngineState(val label: String) {
    STANDBY_STAGE_E("Standby — Stage E"),
    DISABLED("Disabled"),
    EXPERIMENTAL_ACTIVE("Experimental Active"),
    ACTIVE("Active")
}

data class NetworkTelemetry(
    val localNodeId: String,
    val localAlias: String,
    val discoveredPeerCount: Int,
    val activeGattLinks: Int,
    val queuedMessageCount: Int,
    val acknowledgedMessageCount: Int,
    val relayEngineState: RelayEngineState,
    val multiHopAvailable: Boolean,
    val duplicateCacheSize: Int,
    val defaultTtl: Int,
    val bleServiceUuid: String,
    val relayQueueCount: Int = 0,
    val relayedHopsCount: Int = 0,
    val droppedDuplicateCount: Int = 0,
    val droppedExpiredTtlCount: Int = 0
)

data class AppSettings(
    val nodeId: String,
    val nodeAlias: String,
    val defaultTtl: Int,
    val preferEmergencyPriority: Boolean,
    val relayEnabled: Boolean = true,
    val applicationId: String,
    val versionName: String,
    val developerName: String,
    val minSdk: Int
)

