package com.senmay.antcom.presentation.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.ui.graphics.vector.ImageVector

enum class AntComDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    DASHBOARD("dashboard", "Dashboard", Icons.Rounded.Dashboard),
    DEVICES("devices", "Devices", Icons.AutoMirrored.Rounded.BluetoothSearching),
    MESSAGES("messages", "Messages", Icons.Rounded.Forum),
    NETWORK("network", "Network", Icons.Rounded.Hub),
    SETTINGS("settings", "Settings", Icons.Rounded.Settings)
}

