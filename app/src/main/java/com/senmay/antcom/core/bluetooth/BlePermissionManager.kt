package com.senmay.antcom.core.bluetooth

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.senmay.antcom.domain.model.PermissionCheckItem

/**
 * Evaluates Android API-level-scoped runtime permissions required for BLE discovery,
 * peripheral advertising, and GATT communication.
 */
class BlePermissionManager(
    private val context: Context
) {
    fun requiredPermissions(sdkInt: Int = Build.VERSION.SDK_INT): List<String> {
        return if (sdkInt >= Build.VERSION_CODES.S) {
            listOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            listOf(
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        }
    }

    fun inspectPermissions(sdkInt: Int = Build.VERSION.SDK_INT): List<PermissionCheckItem> {
        return requiredPermissions(sdkInt).map { permission ->
            val granted = ContextCompat.checkSelfPermission(
                context,
                permission
            ) == PackageManager.PERMISSION_GRANTED
            PermissionCheckItem(
                permission = permission,
                displayName = friendlyName(permission),
                rationale = rationaleFor(permission),
                isGranted = granted
            )
        }
    }

    fun areAllRequiredPermissionsGranted(sdkInt: Int = Build.VERSION.SDK_INT): Boolean {
        return inspectPermissions(sdkInt).all { it.isGranted }
    }

    private fun friendlyName(permission: String): String = when (permission) {
        Manifest.permission.BLUETOOTH_SCAN -> "Bluetooth Scan"
        Manifest.permission.BLUETOOTH_ADVERTISE -> "Bluetooth Advertise"
        Manifest.permission.BLUETOOTH_CONNECT -> "Bluetooth Connect"
        Manifest.permission.ACCESS_FINE_LOCATION -> "Fine Location (Legacy BLE Scan)"
        else -> permission.substringAfterLast('.')
    }

    private fun rationaleFor(permission: String): String = when (permission) {
        Manifest.permission.BLUETOOTH_SCAN -> "Required to discover nearby ANT-COM BLE nodes."
        Manifest.permission.BLUETOOTH_ADVERTISE -> "Required to broadcast this node's ANT-COM service UUID."
        Manifest.permission.BLUETOOTH_CONNECT -> "Required to open GATT client/server links for packet exchange."
        Manifest.permission.ACCESS_FINE_LOCATION -> "Required by Android 8–11 to receive BLE scan results."
        else -> "Required for Android Bluetooth Low Energy operation."
    }
}

