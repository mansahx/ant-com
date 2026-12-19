package com.senmay.antcom.core.bluetooth

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.senmay.antcom.AntComApplication
import com.senmay.antcom.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Foreground service (`connectedDevice`) keeping ANT-COM BLE scanning, peripheral advertising,
 * and GATT client/server sessions operational while the user switches apps or locks the screen.
 */
class AntComBleForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var statusObserverJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_RADIO) {
            val app = application as? AntComApplication
            app?.appContainer?.bleTransportController?.stopAll()
            stopSelfSafely()
            return START_NOT_STICKY
        }

        val app = application as? AntComApplication
        val status = app?.appContainer?.bleTransportController?.transportStatus?.value
            ?: BleTransportStatus()

        if (!promoteToForeground(status)) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (statusObserverJob == null && app != null) {
            statusObserverJob = serviceScope.launch {
                app.appContainer.bleTransportController.transportStatus.collectLatest { current ->
                    if (!current.isAnyRadioActive) {
                        stopSelfSafely()
                    } else {
                        updateNotification(current)
                    }
                }
            }
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        statusObserverJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun promoteToForeground(status: BleTransportStatus): Boolean {
        val notification = buildNotification(status)
        return try {
            val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, foregroundType)
            true
        } catch (_: SecurityException) {
            // Android 14+ requires connectedDevice BLE permissions before foreground promotion.
            false
        } catch (_: IllegalStateException) {
            false
        }
    }

    private fun updateNotification(status: BleTransportStatus) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        manager.notify(NOTIFICATION_ID, buildNotification(status))
    }

    private fun buildNotification(status: BleTransportStatus): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, AntComBleForegroundService::class.java).apply {
            action = ACTION_STOP_RADIO
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val detail = buildString {
            append(status.radioState.label)
            if (status.isGattServerRunning) append(" • GATT Server ON")
            if (status.activeClientLinkCount > 0) {
                append(" • ${status.activeClientLinkCount} link(s)")
            }
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("ANT-COM BLE Radio Active")
            .setContentText(detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentPendingIntent)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Stop Radio",
                stopPendingIntent
            )
            .build()
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "ANT-COM BLE Transport",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Displays active Bluetooth Low Energy discovery, advertising, and GATT status."
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun stopSelfSafely() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        private const val CHANNEL_ID = "antcom_ble_transport"
        private const val NOTIFICATION_ID = 4102
        const val ACTION_START_RADIO = "com.senmay.antcom.action.START_BLE_RADIO"
        const val ACTION_STOP_RADIO = "com.senmay.antcom.action.STOP_BLE_RADIO"

        fun start(context: Context) {
            val intent = Intent(context, AntComBleForegroundService::class.java).apply {
                action = ACTION_START_RADIO
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
                // Gracefully degrade to in-process BLE operation if foreground start is restricted.
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, AntComBleForegroundService::class.java)
            runCatching { context.stopService(intent) }
        }
    }
}

