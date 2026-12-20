package com.senmay.antcom.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.senmay.antcom.core.database.entity.MessageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {

    @Query("SELECT * FROM messages ORDER BY createdAtEpochMs DESC")
    fun observeAllMessages(): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE messageId = :messageId LIMIT 1")
    suspend fun findById(messageId: String): MessageEntity?

    @Query(
        """
        SELECT * FROM messages
        WHERE direction = 'OUTBOUND'
          AND deliveryStatus = 'QUEUED'
          AND destinationId = :destinationId
        ORDER BY
          CASE priority
            WHEN 'EMERGENCY' THEN 3
            WHEN 'HIGH' THEN 2
            WHEN 'NORMAL' THEN 1
            ELSE 0
          END DESC,
          createdAtEpochMs ASC
        """
    )
    suspend fun findQueuedOutboundForDestination(destinationId: String): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(message: MessageEntity)

    /**
     * Recovers outbound packets left mid-flight when a previous process terminated so they
     * re-enter the pending QUEUED outbox instead of staying stuck in TRANSMITTING/SENT_UNACKED.
     */
    @Query(
        """
        UPDATE messages
        SET deliveryStatus = 'QUEUED', failureReason = NULL
        WHERE direction = 'OUTBOUND'
          AND deliveryStatus IN ('TRANSMITTING', 'SENT_UNACKED')
        """
    )
    suspend fun requeueInterruptedTransmissions()

    @Query("DELETE FROM messages")
    suspend fun clearAll()
}

