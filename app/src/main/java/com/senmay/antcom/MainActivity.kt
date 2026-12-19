package com.senmay.antcom

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.senmay.antcom.presentation.navigation.AntComApp
import com.senmay.antcom.presentation.theme.AntComTheme

class MainActivity : ComponentActivity() {

    private val appContainer
        get() = (application as AntComApplication).appContainer

    private val blePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        // Refresh real hardware & runtime permission state immediately after system dialog closes.
        appContainer.systemStatusRepository.refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#080B12")),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#111827"))
        )

        setContent {
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        appContainer.systemStatusRepository.refresh()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
            }

            AntComTheme {
                AntComApp(
                    appContainer = appContainer,
                    onRequestPermissions = ::requestBlePermissions,
                    onOpenBluetoothSettings = ::openBluetoothSettings,
                    onOpenAppSettings = ::openAppPermissionSettings
                )
            }
        }
    }

    private fun requestBlePermissions() {
        val permissions = appContainer.systemStatusRepository.requiredBlePermissions()
        if (permissions.isNotEmpty()) {
            blePermissionLauncher.launch(permissions.toTypedArray())
        }
    }

    private fun openBluetoothSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }
    }

    private fun openAppPermissionSettings() {
        runCatching {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null)
            )
            startActivity(intent)
        }
    }
}

