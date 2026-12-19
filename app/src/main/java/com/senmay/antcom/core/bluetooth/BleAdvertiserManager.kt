package com.senmay.antcom.core.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.os.ParcelUuid
import com.senmay.antcom.core.common.AppResult

/**
 * Manages real Android BLE Peripheral advertising for ANT-COM nodes.
 *
 * Primary advertisement broadcasts the 128-bit [AntComBleConstants.SERVICE_UUID]
 * (21 bytes total, well inside the 31-byte legacy BLE limit).
 * Scan response carries compact binary Node ID + alias via [BleNodeAdvertisementCodec].
 */
class BleAdvertiserManager(
    private val context: Context,
    private val permissionManager: BlePermissionManager
) {
    interface Listener {
        fun onAdvertisingStarted()
        fun onAdvertisingStopped()
        fun onAdvertisingError(errorMessage: String)
    }

    private var advertiser: BluetoothLeAdvertiser? = null
    private var activeCallback: AdvertiseCallback? = null

    @Volatile
    var isAdvertising: Boolean = false
        private set

    @SuppressLint("MissingPermission")
    fun startAdvertising(
        nodeId: String,
        alias: String,
        listener: Listener
    ): AppResult<Unit> {
        if (!permissionManager.areAllRequiredPermissionsGranted()) {
            return AppResult.Error("Missing required Android BLE permissions for advertising.")
        }

        val bluetoothManager =
            context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bluetoothManager?.adapter
            ?: return AppResult.Error("Bluetooth adapter is unavailable on this device.")

        if (!adapter.isEnabled) {
            return AppResult.Error("Bluetooth adapter is disabled. Enable Bluetooth first.")
        }

        if (!adapter.isMultipleAdvertisementSupported) {
            return AppResult.Error("This device chipset does not support BLE peripheral advertising.")
        }

        val leAdvertiser = adapter.bluetoothLeAdvertiser
            ?: return AppResult.Error("BluetoothLeAdvertiser service is unavailable.")

        if (isAdvertising) {
            return AppResult.Success(Unit)
        }

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true)
            .setTimeout(0)
            .build()

        val advertiseData = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addServiceUuid(ParcelUuid(AntComBleConstants.SERVICE_UUID))
            .build()

        val serviceDataBytes = BleNodeAdvertisementCodec.encode(
            nodeId = nodeId,
            alias = alias
        )
        val scanResponse = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addServiceData(
                ParcelUuid(AntComBleConstants.SCAN_RESPONSE_SERVICE_DATA_UUID),
                serviceDataBytes
            )
            .build()

        val callback = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                isAdvertising = true
                listener.onAdvertisingStarted()
            }

            override fun onStartFailure(errorCode: Int) {
                isAdvertising = false
                activeCallback = null
                listener.onAdvertisingError(describeAdvertiseError(errorCode))
            }
        }

        return try {
            advertiser = leAdvertiser
            activeCallback = callback
            leAdvertiser.startAdvertising(settings, advertiseData, scanResponse, callback)
            AppResult.Success(Unit)
        } catch (se: SecurityException) {
            activeCallback = null
            isAdvertising = false
            AppResult.Error("SecurityException starting BLE advertising: ${se.message}", se)
        } catch (ex: Exception) {
            activeCallback = null
            isAdvertising = false
            AppResult.Error("Failed to start BLE advertising: ${ex.message}", ex)
        }
    }

    @SuppressLint("MissingPermission")
    fun stopAdvertising(listener: Listener? = null) {
        val cb = activeCallback
        val adv = advertiser
        activeCallback = null
        isAdvertising = false
        if (cb != null && adv != null) {
            try {
                adv.stopAdvertising(cb)
            } catch (_: SecurityException) {
                // Adapter permission revoked or turned off during teardown.
            } catch (_: IllegalStateException) {
                // Adapter already disabled.
            }
        }
        listener?.onAdvertisingStopped()
    }

    private fun describeAdvertiseError(errorCode: Int): String = when (errorCode) {
        AdvertiseCallback.ADVERTISE_FAILED_DATA_TOO_LARGE ->
            "BLE advertise failed: payload exceeded 31-byte legacy packet limit."
        AdvertiseCallback.ADVERTISE_FAILED_TOO_MANY_ADVERTISERS ->
            "BLE advertise failed: hardware advertiser slots exhausted."
        AdvertiseCallback.ADVERTISE_FAILED_ALREADY_STARTED ->
            "BLE advertise failed: advertising already active."
        AdvertiseCallback.ADVERTISE_FAILED_INTERNAL_ERROR ->
            "BLE advertise failed: Android Bluetooth stack internal error."
        AdvertiseCallback.ADVERTISE_FAILED_FEATURE_UNSUPPORTED ->
            "BLE advertise failed: peripheral advertising unsupported on hardware."
        else -> "BLE advertise failed with Android error code $errorCode."
    }
}

