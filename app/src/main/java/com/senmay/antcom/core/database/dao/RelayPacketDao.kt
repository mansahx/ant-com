package com.senmay.antcom.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.senmay.antcom.core.database.entity.RelayPacketEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface RelayPacketDao {

    @Query(
        """
        SELECT * FROM relay_queue
        ORDER BY
          CASE priority
            WHEN 'EMERGENCY' THEN 3
            WHEN 'HIGH' THEN 2
            WHEN 'NORMAL' THEN 1
            ELSE 0
          END DESC,
          enqueuedAtEpochMs ASC
        """
    )
    fun observeAll(): Flow<List<RelayPacketEntity>>

    @Query(
        """
        SELECT * FROM relay_queue
        ORDER BY
          CASE priority
            WHEN 'EMERGENCY' THEN 3
            WHEN 'HIGH' THEN 2
            WHEN 'NORMAL' THEN 1
            ELSE 0
          END DESC,
          enqueuedAtEpochMs ASC
        """
    )
    suspend fun loadAllOrdered(): List<RelayPacketEntity>

    @Query("SELECT COUNT(*) FROM relay_queue")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RelayPacketEntity)

    @Query("DELETE FROM relay_queue WHERE messageId = :messageId")
    suspend fun deleteById(messageId: String)

    @Query("DELETE FROM relay_queue WHERE expiresAtEpochMs <= :nowEpochMs")
    suspend fun pruneExpired(nowEpochMs: Long)

    @Query("DELETE FROM relay_queue")
    suspend fun clearAll()
}

