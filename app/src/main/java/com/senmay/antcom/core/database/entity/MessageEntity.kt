package com.senmay.antcom.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.senmay.antcom.core.database.DatabaseSchemaContract
import com.senmay.antcom.core.protocol.DeliveryStatus
import com.senmay.antcom.core.protocol.MessagePriority
import com.senmay.antcom.core.protocol.MessageType
import com.senmay.antcom.domain.model.MessageDirection

/**
 * Persisted ANT-COM message history, pending offline outbox, and explicit ACK audit record.
 */
@Entity(
    tableName = DatabaseSchemaContract.TABLE_MESSAGES,
    indices = [
        Index(value = ["deliveryStatus"]),
        Index(value = ["destinationId"]),
        Index(value = ["createdAtEpochMs"])
    ]
)
data class MessageEntity(
    @PrimaryKey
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
    val acknowledgedAtEpochMs: Long?,
    val retryCount: Int,
    val failureReason: String?
)

