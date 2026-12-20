package com.senmay.antcom.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.senmay.antcom.core.database.DatabaseSchemaContract

/**
 * Persisted registry of real ANT-COM nodes encountered over BLE.
 * Keyed by canonical [nodeId] so peers remain unified across Android BLE MAC address rotations.
 */
@Entity(
    tableName = DatabaseSchemaContract.TABLE_PEERS,
    indices = [Index(value = ["lastSeenEpochMs"])]
)
data class PeerEntity(
    @PrimaryKey
    val nodeId: String,
    val alias: String,
    val lastHardwareAddress: String?,
    val lastRssiDbm: Int,
    val isIdentityVerifiedViaGatt: Boolean,
    val firstSeenEpochMs: Long,
    val lastSeenEpochMs: Long
)

