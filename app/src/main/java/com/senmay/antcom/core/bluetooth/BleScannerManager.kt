package com.senmay.antcom.core.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import com.senmay.antcom.core.common.AppResult
import com.senmay.antcom.core.common.TimeProvider

/**
 * Raw real BLE peer sighting emitted by [BleScannerManager].
 */
data class BleScanSighting(
    val hardwareAddress: String,
    val decodedNodeId: String?,
    val decodedAlias: String?,
    val rssiDbm: Int,
    val seenAtEpochMs: Long
)

/**
 * Manages real Android BLE scanning filtered strictly for [AntComBleConstants.SERVICE_UUID].
 * Never fabricates or simulates peer advertisements.
 */
class BleScannerManager(
    private val context: Context,
    private val permissionManager: BlePermissionManager,
    private val timeProvider: TimeProvider
) {
    interface Listener {
        fun onPeerSighted(sighting: BleScanSighting)
        fun onScanError(errorMessage: String)
        fun onScanStopped()
    }

    private var scanner: BluetoothLeScanner? = null
    private var activeCallback: ScanCallback? = null

    @Volatile
    var isScanning: Boolean = false
        private set

    @SuppressLint("MissingPermission")
    fun startScanning(listener: Listener): AppResult<Unit> {
        if (!permissionManager.areAllRequiredPermissionsGranted()) {
            return AppResult.Error("Missing required Android BLE permissions for scanning.")
        }

        val bluetoothManager =
            context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bluetoothManager?.adapter
            ?: return AppResult.Error("Bluetooth adapter is unavailable on this device.")

        if (!adapter.isEnabled) {
            return AppResult.Error("Bluetooth adapter is disabled. Enable Bluetooth first.")
        }

        val leScanner = adapter.bluetoothLeScanner
            ?: return AppResult.Error("BluetoothLeScanner is unavailable on this device.")

        if (isScanning) {
            return AppResult.Success(Unit)
        }

        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(AntComBleConstants.SERVICE_UUID))
            .build()

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setReportDelay(0L)
            .build()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult?) {
                if (result != null) {
                    handleScanResult(result, listener)
                }
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>?) {
                results?.forEach { handleScanResult(it, listener) }
            }

            override fun onScanFailed(errorCode: Int) {
                isScanning = false
                activeCallback = null
                listener.onScanError(describeScanError(errorCode))
            }
        }

        return try {
            scanner = leScanner
            activeCallback = callback
            leScanner.startScan(listOf(filter), settings, callback)
            isScanning = true
            AppResult.Success(Unit)
        } catch (se: SecurityException) {
            activeCallback = null
            isScanning = false
            AppResult.Error("SecurityException starting BLE scan: ${se.message}", se)
        } catch (ex: Exception) {
            activeCallback = null
            isScanning = false
            AppResult.Error("Failed to start BLE scan: ${ex.message}", ex)
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScanning(listener: Listener? = null) {
        val cb = activeCallback
        val sc = scanner
        activeCallback = null
        isScanning = false
        if (cb != null && sc != null) {
            try {
                sc.stopScan(cb)
            } catch (_: SecurityException) {
                // Permission revoked during teardown.
            } catch (_: IllegalStateException) {
                // Bluetooth adapter already turned off.
            }
        }
        listener?.onScanStopped()
    }

    private fun handleScanResult(result: ScanResult, listener: Listener) {
        val address = result.device?.address ?: return
        val record = result.scanRecord
        val serviceDataBytes =
            record?.getServiceData(ParcelUuid(AntComBleConstants.SCAN_RESPONSE_SERVICE_DATA_UUID))
        val decoded = BleNodeAdvertisementCodec.decode(serviceDataBytes)

        listener.onPeerSighted(
            BleScanSighting(
                hardwareAddress = address,
                decodedNodeId = decoded?.nodeId,
                decodedAlias = decoded?.alias,
                rssiDbm = result.rssi,
                seenAtEpochMs = timeProvider.nowEpochMs()
            )
        )
    }

    private fun describeScanError(errorCode: Int): String = when (errorCode) {
        ScanCallback.SCAN_FAILED_ALREADY_STARTED ->
            "BLE scan failed: scanner with same settings already active."
        ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED ->
            "BLE scan failed: Android Bluetooth application registration failed."
        ScanCallback.SCAN_FAILED_INTERNAL_ERROR ->
            "BLE scan failed: Bluetooth stack internal error."
        ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED ->
            "BLE scan failed: hardware scanning feature unsupported."
        else -> "BLE scan failed with Android error code $errorCode."
    }
}

