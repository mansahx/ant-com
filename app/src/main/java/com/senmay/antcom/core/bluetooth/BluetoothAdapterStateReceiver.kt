package com.senmay.antcom.core.bluetooth

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat

/**
 * Observes live Android Bluetooth adapter ON/OFF transitions so UI diagnostics and
 * active BLE radio sessions immediately react to system radio toggles.
 */
class BluetoothAdapterStateReceiver(
    private val onStateChanged: (isEnabled: Boolean) -> Unit
) : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
        val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
        when (state) {
            BluetoothAdapter.STATE_ON -> onStateChanged(true)
            BluetoothAdapter.STATE_OFF,
            BluetoothAdapter.STATE_TURNING_OFF -> onStateChanged(false)
        }
    }

    fun register(context: Context) {
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        ContextCompat.registerReceiver(
            context,
            this,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
    }

    fun unregister(context: Context) {
        runCatching { context.unregisterReceiver(this) }
    }
}

