package com.senmay.antcom.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.senmay.antcom.core.database.DatabaseSchemaContract

/**
 * Persisted duplicate-suppression table keyed by packet UUID (`messageId`).
 * Prevents duplicate inbox insertion across app restarts and prepares Stage E relay dedup.
 */
@Entity(
    tableName = DatabaseSchemaContract.TABLE_SEEN_PACKETS,
    indices = [Index(value = ["expiresAtEpochMs"])]
)
data class SeenPacketEntity(
    @PrimaryKey
    val messageId: String,
    val firstSeenEpochMs: Long,
    val expiresAtEpochMs: Long
)

