package com.senmay.antcom.core.bluetooth

import com.senmay.antcom.core.common.AppResult
import kotlinx.coroutines.flow.StateFlow

/**
 * Live BLE transport radio states for ANT-COM.
 */
enum class BleRadioState(val label: String) {
    IDLE("Idle"),
    SCANNING("Scanning"),
    ADVERTISING("Advertising"),
    ACTIVE_DUAL_ROLE("Dual Role"),
    ERROR("Radio Error")
}

/**
 * Ground-truth operational telemetry of the local BLE transport engine.
 */
data class BleTransportStatus(
    val radioState: BleRadioState = BleRadioState.IDLE,
    val isScanning: Boolean = false,
    val isAdvertising: Boolean = false,
    val isGattServerRunning: Boolean = false,
    val serverSubscribedClientCount: Int = 0,
    val activeClientLinkCount: Int = 0,
    val lastError: String? = null,
    val lastEvent: String? = null
) {
    val isAnyRadioActive: Boolean
        get() = isScanning || isAdvertising || isGattServerRunning || activeClientLinkCount > 0
}

/**
 * Identifies which BLE GATT transport direction carries a frame on an active link.
 */
enum class BleLinkChannel {
    GATT_CLIENT_WRITE,
    GATT_SERVER_NOTIFY
}

/**
 * Clean bidirectional binary packet transport boundary used by the Stage C protocol engine.
 * Decouples packet framing, retries, and explicit ACK verification from Android GATT callbacks.
 */
interface BlePacketTransport {
    fun setInboundPacketListener(
        listener: (deviceAddress: String, packetBytes: ByteArray, viaServer: Boolean) -> Unit
    )

    fun setClientLinkReadyListener(listener: (hardwareAddress: String) -> Unit)

    fun setLinkClosedListener(listener: (hardwareAddress: String) -> Unit)

    fun sendPacketBytes(
        hardwareAddress: String,
        packetBytes: ByteArray,
        preferredChannel: BleLinkChannel? = null,
        onResult: (AppResult<Unit>) -> Unit
    )

    fun isLinkActive(hardwareAddress: String): Boolean

    fun reportProtocolEvent(eventMessage: String)
}

/**
 * Controller contract for BLE Advertising, Scanning, GATT Server/Client lifecycle,
 * and Stage C full-duplex packet transport.
 */
interface BleTransportController : BlePacketTransport {
    val transportStatus: StateFlow<BleTransportStatus>

    fun startScanning(): AppResult<Unit>
    fun stopScanning()

    fun startAdvertisingAndServer(): AppResult<Unit>
    fun stopAdvertisingAndServer()

    fun connectToPeer(hardwareAddress: String): AppResult<Unit>
    fun disconnectPeer(hardwareAddress: String)
    fun disconnectAll()

    fun stopAll()
    fun onBluetoothAdapterStateChanged(isEnabled: Boolean)
}
