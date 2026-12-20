package com.senmay.antcom.core.relay

import com.senmay.antcom.core.bluetooth.BleLinkChannel
import com.senmay.antcom.core.common.TimeProvider
import com.senmay.antcom.core.database.DatabaseSchemaContract
import com.senmay.antcom.core.protocol.AntComPacket
import com.senmay.antcom.core.protocol.AntComPacketCodec
import com.senmay.antcom.core.protocol.ProtocolConstants
import com.senmay.antcom.data.local.RelayLocalDataSource
import com.senmay.antcom.data.local.SeenPacketLocalDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Deterministic Stage E Relay Foundation Engine (zero Q-Learning).
 *
 * Implements the core building blocks for cooperative store-and-forward relaying:
 * 1. **Duplicate Detection:** Persisted + in-memory `messageId` suppression cache.
 * 2. **TTL Management:** Drops non-local frames with `ttl <= 1` and decrements `ttl = ttl - 1`
 *    before re-signing CRC-32 and storing/forwarding.
 * 3. **Loop Prevention:** Never forwards a frame back to its original sender, its ingress
 *    neighbor, or any neighbor already recorded in `forwardedToNodeIds`.
 * 4. **Store-and-Forward Queue:** Priority-ordered bounded queue (`EMERGENCY -> HIGH -> NORMAL -> LOW`)
 *    persisted in Room (`relay_queue`) that automatically flushes when unvisited neighbors connect.
 * 5. **Neighbor Table:** Tracks live BLE neighbors and removes disconnected peers cleanly.
 */
class RelayEngine(
    private val timeProvider: TimeProvider,
    private val scope: CoroutineScope,
    private val seenPacketLocalDataSource: SeenPacketLocalDataSource? = null,
    private val relayLocalDataSource: RelayLocalDataSource? = null,
    private val maxQueueSize: Int = DatabaseSchemaContract.MAX_RELAY_QUEUE_SIZE,
    private val maxFanoutPerPacket: Int = DEFAULT_MAX_FANOUT,
    private val retentionMs: Long = DatabaseSchemaContract.RELAY_PACKET_RETENTION_MS
) {
    private val seenMessageIds: MutableSet<String> =
        Collections.newSetFromMap(ConcurrentHashMap())
    private val neighborsByNodeId = ConcurrentHashMap<String, RelayNeighbor>()
    private val relayQueueById = ConcurrentHashMap<String, RelayQueueItem>()

    private val forwardedCounter = AtomicInteger(0)
    private val duplicateDropCounter = AtomicInteger(0)
    private val expiredTtlDropCounter = AtomicInteger(0)

    @Volatile
    private var relayEnabled: Boolean = true

    private val _metrics = MutableStateFlow(RelayMetricsSnapshot(isRelayEnabled = true))
    val metrics: StateFlow<RelayMetricsSnapshot> = _metrics.asStateFlow()

    init {
        if (seenPacketLocalDataSource != null || relayLocalDataSource != null) {
            scope.launch {
                val now = timeProvider.nowEpochMs()
                seenPacketLocalDataSource?.let { ds ->
                    ds.pruneExpired(now)
                    seenMessageIds.addAll(ds.loadAllIds())
                }
                relayLocalDataSource?.let { ds ->
                    ds.pruneExpired(now)
                    ds.loadAllOrdered().forEach { item ->
                        relayQueueById[item.messageId] = item
                        seenMessageIds.add(item.messageId)
                    }
                    publishMetrics()
                }
            }
        }
    }

    fun setRelayEnabled(enabled: Boolean) {
        relayEnabled = enabled
        publishMetrics()
    }

    fun isRelayEnabled(): Boolean = relayEnabled

    /**
     * Records a `messageId` in the global duplicate cache.
     * @return `true` if the packet has NOT been seen before; `false` if it is a duplicate.
     */
    fun recordIfUnseen(messageId: String): Boolean {
        val isNew = seenMessageIds.add(messageId)
        if (isNew) {
            val now = timeProvider.nowEpochMs()
            seenPacketLocalDataSource?.let { ds ->
                scope.launch {
                    ds.recordSeen(
                        messageId = messageId,
                        firstSeenEpochMs = now,
                        expiresAtEpochMs = now + DatabaseSchemaContract.SEEN_PACKET_RETENTION_MS
                    )
                }
            }
        }
        return isNew
    }

    fun registerNeighbor(
        nodeId: String,
        hardwareAddress: String,
        channel: BleLinkChannel
    ): RelayNeighbor {
        val neighbor = RelayNeighbor(
            nodeId = nodeId,
            hardwareAddress = hardwareAddress,
            preferredChannel = channel,
            lastContactEpochMs = timeProvider.nowEpochMs()
        )
        neighborsByNodeId[nodeId] = neighbor
        publishMetrics()
        return neighbor
    }

    fun unregisterNeighborByAddress(hardwareAddress: String) {
        var changed = false
        val iter = neighborsByNodeId.entries.iterator()
        while (iter.hasNext()) {
            if (iter.next().value.hardwareAddress == hardwareAddress) {
                iter.remove()
                changed = true
            }
        }
        if (changed) {
            publishMetrics()
        }
    }

    fun activeNeighbors(isLinkActive: (String) -> Boolean): List<RelayNeighbor> {
        val active = neighborsByNodeId.values.filter { isLinkActive(it.hardwareAddress) }
        return active.sortedByDescending { it.lastContactEpochMs }
    }

    fun resolveNeighbor(nodeId: String, isLinkActive: (String) -> Boolean): RelayNeighbor? {
        val candidate = neighborsByNodeId[nodeId] ?: return null
        return candidate.takeIf { isLinkActive(it.hardwareAddress) }
    }

    /**
     * Evaluates an inbound packet NOT addressed solely to this local node for store-and-forward
     * relaying. Applies: relay-enabled check -> duplicate suppression -> TTL check & decrement ->
     * CRC-32 re-encoding -> bounded queue persistence -> immediate eligible target selection.
     */
    @Synchronized
    fun evaluatePacketForRelay(
        packet: AntComPacket,
        receivedFromNodeId: String,
        isLinkActive: (String) -> Boolean
    ): RelayEvaluationResult {
        if (!relayEnabled) {
            return RelayEvaluationResult.DroppedRelayDisabled
        }

        val now = timeProvider.nowEpochMs()
        pruneExpiredQueue(now)

        if (!recordIfUnseen(packet.header.messageId)) {
            duplicateDropCounter.incrementAndGet()
            publishMetrics()
            return RelayEvaluationResult.DroppedDuplicate
        }

        if (packet.header.ttl <= ProtocolConstants.MIN_TTL) {
            expiredTtlDropCounter.incrementAndGet()
            publishMetrics()
            return RelayEvaluationResult.DroppedExpiredTtl
        }

        val decrementedPacket = AntComPacket(
            header = packet.header.copy(ttl = packet.header.ttl - 1),
            payload = packet.payload
        )
        val reencodedWire = AntComPacketCodec.encode(decrementedPacket)

        val item = RelayQueueItem(
            messageId = packet.header.messageId,
            senderId = packet.header.senderId,
            destinationId = packet.header.destinationId,
            messageType = packet.header.messageType,
            priority = packet.header.priority,
            remainingTtl = decrementedPacket.header.ttl,
            wireBytes = reencodedWire,
            receivedFromNodeId = receivedFromNodeId,
            forwardedToNodeIds = emptySet(),
            enqueuedAtEpochMs = now,
            expiresAtEpochMs = now + retentionMs
        )

        evictIfQueueFull()
        relayQueueById[item.messageId] = item
        persistItem(item)

        val directives = selectDirectivesForItem(item, activeNeighbors(isLinkActive))
        publishMetrics()
        return RelayEvaluationResult.EnqueuedForRelay(
            item = item,
            immediateDirectives = directives
        )
    }

    /**
     * Returns priority-ordered store-and-forward directives ready to transmit to a newly
     * connected or reconnected [neighbor].
     */
    @Synchronized
    fun collectStoreAndForwardForNeighbor(
        neighbor: RelayNeighbor,
        isLinkActive: (String) -> Boolean
    ): List<RelayForwardDirective> {
        if (!relayEnabled || !isLinkActive(neighbor.hardwareAddress)) return emptyList()

        val now = timeProvider.nowEpochMs()
        pruneExpiredQueue(now)

        val orderedQueue = relayQueueById.values.sortedWith(
            compareByDescending<RelayQueueItem> { it.priority.level }
                .thenBy { it.enqueuedAtEpochMs }
        )

        val directives = ArrayList<RelayForwardDirective>()
        for (item in orderedQueue) {
            if (isNeighborEligibleForItem(item, neighbor)) {
                directives.add(
                    RelayForwardDirective(
                        item = item,
                        targetNeighbor = neighbor,
                        isFinalDestinationHop = item.destinationId == neighbor.nodeId
                    )
                )
            }
        }
        publishMetrics()
        return directives
    }

    /**
     * Records a successful BLE hop transmission for a relayed frame.
     * - If the hop reached `destinationId` directly, deletes the packet from `relay_queue`.
     * - Otherwise adds `targetNodeId` to `forwardedToNodeIds` (preventing loops) and retains
     *   in store-and-forward until fanout budget or expiry if destination wasn't reached yet.
     */
    @Synchronized
    fun markHopForwarded(
        messageId: String,
        targetNodeId: String,
        wasFinalDestinationHop: Boolean
    ) {
        forwardedCounter.incrementAndGet()
        val existing = relayQueueById[messageId]
        if (existing != null) {
            if (wasFinalDestinationHop) {
                relayQueueById.remove(messageId)
                deletePersistedItem(messageId)
            } else {
                val updatedForwarded = existing.forwardedToNodeIds + targetNodeId
                if (updatedForwarded.size >= maxFanoutPerPacket) {
                    relayQueueById.remove(messageId)
                    deletePersistedItem(messageId)
                } else {
                    val updatedItem = existing.copy(forwardedToNodeIds = updatedForwarded)
                    relayQueueById[messageId] = updatedItem
                    persistItem(updatedItem)
                }
            }
        }
        publishMetrics()
    }

    @Synchronized
    fun clearRelayQueue() {
        relayQueueById.clear()
        relayLocalDataSource?.let { ds ->
            scope.launch { ds.clearAll() }
        }
        publishMetrics()
    }

    private fun selectDirectivesForItem(
        item: RelayQueueItem,
        neighbors: List<RelayNeighbor>
    ): List<RelayForwardDirective> {
        if (neighbors.isEmpty()) return emptyList()

        // Prefer direct final-hop delivery to destinationId when directly connected.
        val directTarget = neighbors.firstOrNull {
            it.nodeId == item.destinationId && isNeighborEligibleForItem(item, it)
        }
        if (directTarget != null) {
            return listOf(
                RelayForwardDirective(
                    item = item,
                    targetNeighbor = directTarget,
                    isFinalDestinationHop = true
                )
            )
        }

        // Otherwise controlled store-and-forward to eligible unvisited neighbors up to fanout cap.
        val remainingFanout = (maxFanoutPerPacket - item.forwardedToNodeIds.size).coerceAtLeast(0)
        if (remainingFanout == 0) return emptyList()

        return neighbors
            .filter { isNeighborEligibleForItem(item, it) }
            .take(remainingFanout)
            .map { neighbor ->
                RelayForwardDirective(
                    item = item,
                    targetNeighbor = neighbor,
                    isFinalDestinationHop = false
                )
            }
    }

    private fun isNeighborEligibleForItem(
        item: RelayQueueItem,
        neighbor: RelayNeighbor
    ): Boolean {
        if (neighbor.nodeId == item.senderId) return false
        if (neighbor.nodeId == item.receivedFromNodeId) return false
        if (neighbor.nodeId in item.forwardedToNodeIds) return false
        return true
    }

    private fun pruneExpiredQueue(nowEpochMs: Long) {
        var pruned = false
        val iter = relayQueueById.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (entry.value.expiresAtEpochMs <= nowEpochMs) {
                iter.remove()
                pruned = true
            }
        }
        if (pruned) {
            relayLocalDataSource?.let { ds ->
                scope.launch { ds.pruneExpired(nowEpochMs) }
            }
        }
    }

    private fun evictIfQueueFull() {
        if (relayQueueById.size < maxQueueSize) return
        val victim = relayQueueById.values.minWithOrNull(
            compareBy<RelayQueueItem> { it.priority.level }
                .thenBy { it.enqueuedAtEpochMs }
        ) ?: return
        relayQueueById.remove(victim.messageId)
        deletePersistedItem(victim.messageId)
    }

    private fun persistItem(item: RelayQueueItem) {
        relayLocalDataSource?.let { ds ->
            scope.launch { ds.upsert(item) }
        }
    }

    private fun deletePersistedItem(messageId: String) {
        relayLocalDataSource?.let { ds ->
            scope.launch { ds.deleteById(messageId) }
        }
    }

    private fun publishMetrics() {
        _metrics.update {
            RelayMetricsSnapshot(
                isRelayEnabled = relayEnabled,
                queuedRelayCount = relayQueueById.size,
                forwardedHopCount = forwardedCounter.get(),
                droppedDuplicateCount = duplicateDropCounter.get(),
                droppedExpiredTtlCount = expiredTtlDropCounter.get(),
                activeNeighborCount = neighborsByNodeId.size
            )
        }
    }

    companion object {
        const val DEFAULT_MAX_FANOUT: Int = 3
    }
}

