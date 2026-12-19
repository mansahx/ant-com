package com.senmay.antcom.core.bluetooth

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.senmay.antcom.domain.model.BluetoothHardwareState

/**
 * Inspects real Android Bluetooth & BLE hardware capabilities without fabricating radio states.
 */
class BleCapabilityInspector(
    private val context: Context,
    private val permissionManager: BlePermissionManager
) {
    fun inspect(): BluetoothHardwareState {
        val packageManager = context.packageManager
        val hasBluetoothFeature =
            packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)
        val hasBleFeature =
            packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)

        val bluetoothManager =
            context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter? = bluetoothManager?.adapter

        val isAdapterPresent = adapter != null
        val isBluetoothEnabled = try {
            adapter?.isEnabled == true
        } catch (_: SecurityException) {
            false
        }

        val isPeripheralAdvertisingSupported = try {
            hasBleFeature && adapter != null && adapter.isMultipleAdvertisementSupported
        } catch (_: SecurityException) {
            false
        }

        val permissions = permissionManager.inspectPermissions()

        return BluetoothHardwareState(
            androidSdkInt = Build.VERSION.SDK_INT,
            androidRelease = Build.VERSION.RELEASE ?: "Unknown",
            isBluetoothSupported = hasBluetoothFeature && isAdapterPresent,
            isBleSupported = hasBleFeature && isAdapterPresent,
            isBluetoothEnabled = isBluetoothEnabled,
            isPeripheralAdvertisingSupported = isPeripheralAdvertisingSupported,
            permissions = permissions
        )
    }
}

