package com.senmay.antcom.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.senmay.antcom.core.database.DatabaseSchemaContract
import com.senmay.antcom.core.protocol.MessagePriority
import com.senmay.antcom.core.protocol.MessageType

/**
 * Persisted store-and-forward relay packet awaiting eligible unvisited BLE neighbors (Stage E).
 *
 * Stores the already TTL-decremented wire packet bytes along with routing metadata and
 * loop-prevention sets (`receivedFromNodeId`, `forwardedToNodeIdsCsv`).
 */
@Entity(
    tableName = DatabaseSchemaContract.TABLE_RELAY_QUEUE,
    indices = [
        Index(value = ["destinationId"]),
        Index(value = ["expiresAtEpochMs"]),
        Index(value = ["enqueuedAtEpochMs"])
    ]
)
data class RelayPacketEntity(
    @PrimaryKey
    val messageId: String,
    val senderId: String,
    val destinationId: String,
    val messageType: MessageType,
    val priority: MessagePriority,
    val remainingTtl: Int,
    val wireBytes: ByteArray,
    val receivedFromNodeId: String,
    val forwardedToNodeIdsCsv: String,
    val enqueuedAtEpochMs: Long,
    val expiresAtEpochMs: Long
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RelayPacketEntity) return false
        return messageId == other.messageId &&
            senderId == other.senderId &&
            destinationId == other.destinationId &&
            messageType == other.messageType &&
            priority == other.priority &&
            remainingTtl == other.remainingTtl &&
            wireBytes.contentEquals(other.wireBytes) &&
            receivedFromNodeId == other.receivedFromNodeId &&
            forwardedToNodeIdsCsv == other.forwardedToNodeIdsCsv &&
            enqueuedAtEpochMs == other.enqueuedAtEpochMs &&
            expiresAtEpochMs == other.expiresAtEpochMs
    }

    override fun hashCode(): Int {
        var result = messageId.hashCode()
        result = 31 * result + wireBytes.contentHashCode()
        result = 31 * result + remainingTtl
        result = 31 * result + forwardedToNodeIdsCsv.hashCode()
        return result
    }
}

