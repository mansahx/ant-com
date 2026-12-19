package com.senmay.antcom.domain.model

data class NodeIdentity(
    val nodeId: String,
    val alias: String,
    val protocolVersion: String = "v1 (Draft)",
    val appVersion: String = "0.1.0"
)

data class PermissionCheckItem(
    val permission: String,
    val displayName: String,
    val rationale: String,
    val isGranted: Boolean
)

data class BluetoothHardwareState(
    val androidSdkInt: Int,
    val androidRelease: String,
    val isBluetoothSupported: Boolean,
    val isBleSupported: Boolean,
    val isBluetoothEnabled: Boolean,
    val isPeripheralAdvertisingSupported: Boolean,
    val permissions: List<PermissionCheckItem>
) {
    val allPermissionsGranted: Boolean
        get() = permissions.isNotEmpty() && permissions.all { it.isGranted }

    val missingPermissions: List<PermissionCheckItem>
        get() = permissions.filterNot { it.isGranted }

    val isHardwareReadyForStageB: Boolean
        get() = isBleSupported && isBluetoothEnabled && allPermissionsGranted
}

enum class StageStatus(val label: String) {
    COMPLETED("Complete"),
    PLANNED("Planned"),
    ARCHITECTURE_READY("Contract Ready")
}

data class StageMilestone(
    val code: String,
    val title: String,
    val description: String,
    val status: StageStatus
)

data class SystemSnapshot(
    val nodeIdentity: NodeIdentity,
    val hardwareState: BluetoothHardwareState,
    val lastRefreshedEpochMs: Long,
    val milestones: List<StageMilestone>
)

