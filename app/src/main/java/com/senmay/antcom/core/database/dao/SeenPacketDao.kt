package com.senmay.antcom.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.senmay.antcom.core.database.entity.SeenPacketEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SeenPacketDao {

    @Query("SELECT EXISTS(SELECT 1 FROM seen_packets WHERE messageId = :messageId)")
    suspend fun exists(messageId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: SeenPacketEntity)

    @Query("SELECT COUNT(*) FROM seen_packets")
    fun observeCount(): Flow<Int>

    @Query("SELECT messageId FROM seen_packets")
    suspend fun loadAllIds(): List<String>

    @Query("DELETE FROM seen_packets WHERE expiresAtEpochMs <= :nowEpochMs")
    suspend fun pruneExpired(nowEpochMs: Long)

    @Query("DELETE FROM seen_packets")
    suspend fun clearAll()
}

