package com.senmay.antcom.presentation.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.senmay.antcom.di.AppContainer
import com.senmay.antcom.presentation.dashboard.DashboardScreen
import com.senmay.antcom.presentation.dashboard.DashboardViewModel
import com.senmay.antcom.presentation.devices.DevicesScreen
import com.senmay.antcom.presentation.devices.DevicesViewModel
import com.senmay.antcom.presentation.messages.MessagesScreen
import com.senmay.antcom.presentation.messages.MessagesViewModel
import com.senmay.antcom.presentation.network.NetworkScreen
import com.senmay.antcom.presentation.network.NetworkViewModel
import com.senmay.antcom.presentation.settings.SettingsScreen
import com.senmay.antcom.presentation.settings.SettingsViewModel
import com.senmay.antcom.presentation.theme.BlueSurfaceTint
import com.senmay.antcom.presentation.theme.CyanAccent
import com.senmay.antcom.presentation.theme.DarkNavy
import com.senmay.antcom.presentation.theme.DeepBlack
import com.senmay.antcom.presentation.theme.ElectricBlue
import com.senmay.antcom.presentation.theme.MonoCodeStyle
import com.senmay.antcom.presentation.theme.PureWhite
import com.senmay.antcom.presentation.theme.SecondarySlate
import com.senmay.antcom.presentation.theme.SubtleBorder

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AntComApp(
    appContainer: AppContainer,
    onRequestPermissions: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onOpenAppSettings: () -> Unit
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val systemSnapshot by appContainer.systemStatusRepository.systemSnapshot.collectAsStateWithLifecycle()

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = DeepBlack,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = DeepBlack,
                        titleContentColor = PureWhite
                    ),
                    title = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "ANT-COM",
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = PureWhite
                                    )
                                    Text(
                                        text = "v${systemSnapshot.nodeIdentity.appVersion}",
                                        style = MonoCodeStyle,
                                        color = CyanAccent
                                    )
                                }
                                Text(
                                    text = "Adaptive Network Communication",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SecondarySlate
                                )
                            }

                            Text(
                                text = systemSnapshot.nodeIdentity.nodeId,
                                style = MonoCodeStyle,
                                color = CyanAccent,
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(DarkNavy)
                                    .border(1.dp, SubtleBorder, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                )
                HorizontalDivider(color = SubtleBorder)
            }
        },
        bottomBar = {
            Column {
                HorizontalDivider(color = SubtleBorder)
                NavigationBar(
                    containerColor = DarkNavy,
                    tonalElevation = 0.dp
                ) {
                    AntComDestination.entries.forEach { destination ->
                        val selected = currentDestination?.hierarchy?.any {
                            it.route == destination.route
                        } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(destination.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = destination.icon,
                                    contentDescription = destination.label
                                )
                            },
                            label = {
                                Text(
                                    text = destination.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = CyanAccent,
                                selectedTextColor = PureWhite,
                                indicatorColor = BlueSurfaceTint,
                                unselectedIconColor = SecondarySlate,
                                unselectedTextColor = SecondarySlate
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = AntComDestination.DASHBOARD.route,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            composable(AntComDestination.DASHBOARD.route) {
                val vm: DashboardViewModel = viewModel(factory = appContainer.viewModelFactory)
                DashboardScreen(
                    viewModel = vm,
                    onRequestPermissions = onRequestPermissions,
                    onOpenBluetoothSettings = onOpenBluetoothSettings
                )
            }
            composable(AntComDestination.DEVICES.route) {
                val vm: DevicesViewModel = viewModel(factory = appContainer.viewModelFactory)
                DevicesScreen(
                    viewModel = vm,
                    onRequestPermissions = onRequestPermissions,
                    onOpenBluetoothSettings = onOpenBluetoothSettings
                )
            }
            composable(AntComDestination.MESSAGES.route) {
                val vm: MessagesViewModel = viewModel(factory = appContainer.viewModelFactory)
                MessagesScreen(viewModel = vm)
            }
            composable(AntComDestination.NETWORK.route) {
                val vm: NetworkViewModel = viewModel(factory = appContainer.viewModelFactory)
                NetworkScreen(viewModel = vm)
            }
            composable(AntComDestination.SETTINGS.route) {
                val vm: SettingsViewModel = viewModel(factory = appContainer.viewModelFactory)
                SettingsScreen(
                    viewModel = vm,
                    onRequestPermissions = onRequestPermissions,
                    onOpenBluetoothSettings = onOpenBluetoothSettings,
                    onOpenAppSettings = onOpenAppSettings
                )
            }
        }
    }
}

