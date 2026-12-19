package com.senmay.antcom.data.repository

import com.senmay.antcom.core.protocol.DeliveryStatus
import com.senmay.antcom.domain.model.AntMessage
import com.senmay.antcom.domain.repository.MessageRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory reactive store for real ANT-COM messages and explicit ACK delivery states.
 * Never fabricates messages or delivery confirmations; Room persistence is scheduled for Stage D.
 */
class MessageRepositoryImpl : MessageRepository {
    private val messagesById = ConcurrentHashMap<String, AntMessage>()
    private val _messages = MutableStateFlow<List<AntMessage>>(emptyList())
    override val messages: StateFlow<List<AntMessage>> = _messages.asStateFlow()

    override fun upsertMessage(message: AntMessage) {
        messagesById[message.messageId] = message
        publishSorted()
    }

    override fun updateStatus(
        messageId: String,
        status: DeliveryStatus,
        retryCount: Int?,
        failureReason: String?
    ) {
        val existing = messagesById[messageId] ?: return
        // Once explicitly ACKed, never regress to an earlier unacked or failed state.
        if (existing.deliveryStatus == DeliveryStatus.ACKNOWLEDGED && status != DeliveryStatus.ACKNOWLEDGED) {
            return
        }
        messagesById[messageId] = existing.copy(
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
        publishSorted()
    }

    override fun markAcknowledged(messageId: String, acknowledgedAtEpochMs: Long) {
        val existing = messagesById[messageId] ?: return
        messagesById[messageId] = existing.copy(
            deliveryStatus = DeliveryStatus.ACKNOWLEDGED,
            acknowledgedAtEpochMs = existing.acknowledgedAtEpochMs ?: acknowledgedAtEpochMs,
            failureReason = null
        )
        publishSorted()
    }

    override fun findById(messageId: String): AntMessage? = messagesById[messageId]

    private fun publishSorted() {
        _messages.value = messagesById.values.sortedByDescending { it.createdAtEpochMs }
    }
}
