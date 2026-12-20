package com.senmay.antcom.core.relay

import com.senmay.antcom.core.bluetooth.BleLinkChannel
import com.senmay.antcom.core.protocol.MessagePriority
import com.senmay.antcom.core.protocol.MessageType

/**
 * Active single-hop BLE neighbor tracked by the Stage E Relay Foundation.
 */
data class RelayNeighbor(
    val nodeId: String,
    val hardwareAddress: String,
    val preferredChannel: BleLinkChannel,
    val lastContactEpochMs: Long
)

/**
 * Domain representation of a TTL-decremented packet buffered in the store-and-forward relay queue.
 */
data class RelayQueueItem(
    val messageId: String,
    val senderId: String,
    val destinationId: String,
    val messageType: MessageType,
    val priority: MessagePriority,
    val remainingTtl: Int,
    val wireBytes: ByteArray,
    val receivedFromNodeId: String,
    val forwardedToNodeIds: Set<String>,
    val enqueuedAtEpochMs: Long,
    val expiresAtEpochMs: Long
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RelayQueueItem) return false
        return messageId == other.messageId &&
            senderId == other.senderId &&
            destinationId == other.destinationId &&
            messageType == other.messageType &&
            priority == other.priority &&
            remainingTtl == other.remainingTtl &&
            wireBytes.contentEquals(other.wireBytes) &&
            receivedFromNodeId == other.receivedFromNodeId &&
            forwardedToNodeIds == other.forwardedToNodeIds &&
            enqueuedAtEpochMs == other.enqueuedAtEpochMs &&
            expiresAtEpochMs == other.expiresAtEpochMs
    }

    override fun hashCode(): Int {
        var result = messageId.hashCode()
        result = 31 * result + wireBytes.contentHashCode()
        result = 31 * result + remainingTtl
        result = 31 * result + forwardedToNodeIds.hashCode()
        return result
    }
}

/**
 * Real-time counters exposed by [RelayEngine] to Network & Dashboard telemetry.
 */
data class RelayMetricsSnapshot(
    val isRelayEnabled: Boolean = true,
    val queuedRelayCount: Int = 0,
    val forwardedHopCount: Int = 0,
    val droppedDuplicateCount: Int = 0,
    val droppedExpiredTtlCount: Int = 0,
    val activeNeighborCount: Int = 0
)

/**
 * Forwarding instruction emitted by [RelayEngine] for execution over BLE transport.
 */
data class RelayForwardDirective(
    val item: RelayQueueItem,
    val targetNeighbor: RelayNeighbor,
    val isFinalDestinationHop: Boolean
)

/**
 * Result of evaluating a non-local packet in [RelayEngine].
 */
sealed interface RelayEvaluationResult {
    data object DroppedRelayDisabled : RelayEvaluationResult
    data object DroppedDuplicate : RelayEvaluationResult
    data object DroppedExpiredTtl : RelayEvaluationResult
    data class EnqueuedForRelay(
        val item: RelayQueueItem,
        val immediateDirectives: List<RelayForwardDirective>
    ) : RelayEvaluationResult
}

