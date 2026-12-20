package com.senmay.antcom.data.repository

import com.senmay.antcom.BuildConfig
import com.senmay.antcom.core.bluetooth.BleCapabilityInspector
import com.senmay.antcom.core.bluetooth.BlePermissionManager
import com.senmay.antcom.core.common.TimeProvider
import com.senmay.antcom.data.local.LocalPreferencesDataSource
import com.senmay.antcom.domain.model.NodeIdentity
import com.senmay.antcom.domain.model.StageMilestone
import com.senmay.antcom.domain.model.StageStatus
import com.senmay.antcom.domain.model.SystemSnapshot
import com.senmay.antcom.domain.repository.SystemStatusRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Provides ground-truth device hardware capability, Android permission state,
 * and local ANT-COM node identity.
 */
class SystemStatusRepositoryImpl(
    private val capabilityInspector: BleCapabilityInspector,
    private val permissionManager: BlePermissionManager,
    private val localPreferences: LocalPreferencesDataSource,
    private val timeProvider: TimeProvider
) : SystemStatusRepository {

    private val _systemSnapshot = MutableStateFlow(buildSnapshot())
    override val systemSnapshot: StateFlow<SystemSnapshot> = _systemSnapshot.asStateFlow()

    override fun refresh() {
        _systemSnapshot.value = buildSnapshot()
    }

    override fun requiredBlePermissions(): List<String> = permissionManager.requiredPermissions()

    private fun buildSnapshot(): SystemSnapshot {
        val config = localPreferences.loadOrInitializeConfig()
        val hardwareState = capabilityInspector.inspect()
        return SystemSnapshot(
            nodeIdentity = NodeIdentity(
                nodeId = config.nodeId,
                alias = config.nodeAlias,
                appVersion = BuildConfig.VERSION_NAME
            ),
            hardwareState = hardwareState,
            lastRefreshedEpochMs = timeProvider.nowEpochMs(),
            milestones = STAGE_MILESTONES
        )
    }

    private companion object {
        val STAGE_MILESTONES = listOf(
            StageMilestone(
                code = "Stage A",
                title = "Application Foundation",
                description = "Compose Material 3 shell, permissions, hardware telemetry, and MVVM skeleton.",
                status = StageStatus.COMPLETED
            ),
            StageMilestone(
                code = "Stage B",
                title = "BLE Transport & GATT",
                description = "Real BLE advertising, peer scanning, and GATT client/server link sessions.",
                status = StageStatus.COMPLETED
            ),
            StageMilestone(
                code = "Stage C",
                title = "Protocol & ACK Engine",
                description = "Binary packet framing, CRC-32 integrity, MTU chunking, and verified receiver ACK.",
                status = StageStatus.COMPLETED
            ),
            StageMilestone(
                code = "Stage D",
                title = "Room Local Storage",
                description = "Persistent peer registry, message history, and offline pending outbox.",
                status = StageStatus.COMPLETED
            ),
            StageMilestone(
                code = "Stage E",
                title = "Relay Foundation",
                description = "Duplicate filtering, TTL decrement, and store-and-forward (pending 3-device RF test).",
                status = StageStatus.ARCHITECTURE_READY
            )
        )
    }
}

