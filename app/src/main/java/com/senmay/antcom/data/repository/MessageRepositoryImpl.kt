package com.senmay.antcom.data.repository

import com.senmay.antcom.core.protocol.DeliveryStatus
import com.senmay.antcom.data.local.MessageLocalDataSource
import com.senmay.antcom.domain.model.AntMessage
import com.senmay.antcom.domain.model.MessageDirection
import com.senmay.antcom.domain.repository.MessageRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Room-backed reactive message repository storing real ANT-COM message history,
 * pending offline outbox queues, and explicit ACK delivery audit timestamps.
 *
 * Recovers interrupted outbound transmissions (`TRANSMITTING` / `SENT_UNACKED`)
 * back to `QUEUED` on app startup so messages survive process death honestly.
 */
class MessageRepositoryImpl(
    private val localDataSource: MessageLocalDataSource? = null,
    private val ioScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) : MessageRepository {

    private val messagesById = ConcurrentHashMap<String, AntMessage>()
    private val _messages = MutableStateFlow<List<AntMessage>>(emptyList())
    override val messages: StateFlow<List<AntMessage>> = _messages.asStateFlow()

    init {
        if (localDataSource != null) {
            ioScope.launch {
                localDataSource.requeueInterruptedTransmissions()
                localDataSource.observeMessages().collect { persisted ->
                    messagesById.clear()
                    persisted.forEach { messagesById[it.messageId] = it }
                    _messages.value = persisted
                }
            }
        }
    }

    override fun upsertMessage(message: AntMessage) {
        messagesById[message.messageId] = message
        publishSorted()
        localDataSource?.let { ds ->
            ioScope.launch { ds.upsertMessage(message) }
        }
    }

    override fun updateStatus(
        messageId: String,
        status: DeliveryStatus,
        retryCount: Int?,
        failureReason: String?
    ) {
        val existing = messagesById[messageId] ?: return
        if (existing.deliveryStatus == DeliveryStatus.ACKNOWLEDGED && status != DeliveryStatus.ACKNOWLEDGED) {
            return
        }
        val updated = existing.copy(
            deliveryStatus = status,
            retryCount = retryCount ?: existing.retryCount,
            failureReason = when (status) {
                DeliveryStatus.FAILED -> failureReason ?: existing.failureReason
                DeliveryStatus.QUEUED,
                DeliveryStatus.TRANSMITTING,
                DeliveryStatus.SENT_UNACKED,
                DeliveryStatus.ACKNOWLEDGED -> null
            }
        )
        messagesById[messageId] = updated
        publishSorted()
        localDataSource?.let { ds ->
            ioScope.launch { ds.upsertMessage(updated) }
        }
    }

    override fun markAcknowledged(messageId: String, acknowledgedAtEpochMs: Long) {
        val existing = messagesById[messageId] ?: return
        val updated = existing.copy(
            deliveryStatus = DeliveryStatus.ACKNOWLEDGED,
            acknowledgedAtEpochMs = existing.acknowledgedAtEpochMs ?: acknowledgedAtEpochMs,
            failureReason = null
        )
        messagesById[messageId] = updated
        publishSorted()
        localDataSource?.let { ds ->
            ioScope.launch { ds.upsertMessage(updated) }
        }
    }

    override fun findById(messageId: String): AntMessage? = messagesById[messageId]

    override fun queuedOutboundFor(destinationNodeId: String): List<AntMessage> {
        return messagesById.values
            .filter {
                it.direction == MessageDirection.OUTBOUND &&
                    it.deliveryStatus == DeliveryStatus.QUEUED &&
                    it.destinationId == destinationNodeId
            }
            .sortedWith(
                compareByDescending<AntMessage> { it.priority.level }
                    .thenBy { it.createdAtEpochMs }
            )
    }

    override fun clearAllMessages() {
        messagesById.clear()
        _messages.value = emptyList()
        localDataSource?.let { ds ->
            ioScope.launch { ds.clearAll() }
        }
    }

    private fun publishSorted() {
        _messages.value = messagesById.values.sortedByDescending { it.createdAtEpochMs }
    }
}
