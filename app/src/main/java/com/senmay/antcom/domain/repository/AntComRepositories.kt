package com.senmay.antcom.domain.repository

import com.senmay.antcom.core.bluetooth.BleScanSighting
import com.senmay.antcom.core.bluetooth.BleTransportStatus
import com.senmay.antcom.core.bluetooth.GattNodeMetadata
import com.senmay.antcom.core.common.AppResult
import com.senmay.antcom.domain.model.AntMessage
import com.senmay.antcom.domain.model.AppSettings
import com.senmay.antcom.domain.model.NetworkTelemetry
import com.senmay.antcom.domain.model.PeerConnectionState
import com.senmay.antcom.domain.model.PeerDevice
import com.senmay.antcom.domain.model.SystemSnapshot
import kotlinx.coroutines.flow.StateFlow

interface SystemStatusRepository {
    val systemSnapshot: StateFlow<SystemSnapshot>
    fun refresh()
    fun requiredBlePermissions(): List<String>
}

interface DeviceRepository {
    val discoveredPeers: StateFlow<List<PeerDevice>>
    val knownPeers: StateFlow<List<PeerDevice>>

    fun upsertScanSighting(sighting: BleScanSighting)
    fun updateConnectionState(
        hardwareAddress: String,
        state: PeerConnectionState,
        negotiatedMtu: Int? = null,
        errorMessage: String? = null
    )

    fun applyVerifiedMetadata(
        hardwareAddress: String,
        metadata: GattNodeMetadata,
        updatedAtEpochMs: Long
    )

    fun pruneStalePeers(nowEpochMs: Long, staleThresholdMs: Long)
    fun markAllDisconnected()
    fun clearKnownPeers()
}

interface BleRadioRepository {
    val transportStatus: StateFlow<BleTransportStatus>
    fun startScanning(): AppResult<Unit>
    fun stopScanning()
    fun startAdvertisingAndServer(): AppResult<Unit>
    fun stopAdvertisingAndServer()
    fun connectToPeer(hardwareAddress: String): AppResult<Unit>
    fun disconnectPeer(hardwareAddress: String)
    fun stopAllRadio()
}

interface MessageRepository {
    val messages: StateFlow<List<AntMessage>>

    fun upsertMessage(message: AntMessage)
    fun updateStatus(
        messageId: String,
        status: com.senmay.antcom.core.protocol.DeliveryStatus,
        retryCount: Int? = null,
        failureReason: String? = null
    )
    fun markAcknowledged(messageId: String, acknowledgedAtEpochMs: Long)
    fun findById(messageId: String): AntMessage?
    fun queuedOutboundFor(destinationNodeId: String): List<AntMessage>
    fun clearAllMessages()
}

interface NetworkRepository {
    val telemetry: StateFlow<NetworkTelemetry>
}

interface SettingsRepository {
    val settings: StateFlow<AppSettings>
    fun updateNodeAlias(newAlias: String): AppResult<String>
    fun updateDefaultTtl(newTtl: Int): AppResult<Int>
    fun updatePreferEmergencyPriority(enabled: Boolean)
    fun updateRelayEnabled(enabled: Boolean) = Unit
}
