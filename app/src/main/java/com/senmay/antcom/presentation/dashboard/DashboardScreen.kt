package com.senmay.antcom.presentation.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.senmay.antcom.core.bluetooth.BleRadioState
import com.senmay.antcom.domain.model.RelayEngineState
import com.senmay.antcom.domain.model.StageStatus
import com.senmay.antcom.presentation.components.AntComCard
import com.senmay.antcom.presentation.components.KeyValueRow
import com.senmay.antcom.presentation.components.MetricTile
import com.senmay.antcom.presentation.components.PermissionReadinessBanner
import com.senmay.antcom.presentation.components.SectionHeader
import com.senmay.antcom.presentation.components.StatusBadge
import com.senmay.antcom.presentation.components.StatusTone
import com.senmay.antcom.presentation.theme.AlertRed
import com.senmay.antcom.presentation.theme.CyanAccent
import com.senmay.antcom.presentation.theme.ElectricBlue
import com.senmay.antcom.presentation.theme.MonoCodeStyle
import com.senmay.antcom.presentation.theme.OperationalGreen
import com.senmay.antcom.presentation.theme.PureWhite
import com.senmay.antcom.presentation.theme.SecondarySlate
import com.senmay.antcom.presentation.theme.StandbyAmber
import com.senmay.antcom.presentation.theme.SubtleBorder

@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onRequestPermissions: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snapshot = state.systemSnapshot
    val hw = snapshot.hardwareState
    val telemetry = state.telemetry
    val transport = state.transportStatus

    val radioBadgeTone = when (transport.radioState) {
        BleRadioState.ACTIVE_DUAL_ROLE,
        BleRadioState.SCANNING,
        BleRadioState.ADVERTISING -> StatusTone.OPERATIONAL
        BleRadioState.ERROR -> StatusTone.ERROR
        BleRadioState.IDLE -> if (hw.isHardwareReadyForStageB) StatusTone.INFO else StatusTone.WARNING
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            AntComCard(highlighted = true) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "LOCAL NODE IDENTITY",
                            style = MaterialTheme.typography.labelSmall,
                            color = SecondarySlate
                        )
                        Text(
                            text = snapshot.nodeIdentity.alias,
                            style = MaterialTheme.typography.headlineSmall,
                            color = PureWhite
                        )
                    }
                    StatusBadge(
                        label = transport.radioState.label,
                        tone = radioBadgeTone
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = SubtleBorder)
                Spacer(modifier = Modifier.height(8.dp))

                KeyValueRow(
                    label = "Node Identifier",
                    value = snapshot.nodeIdentity.nodeId,
                    valueColor = CyanAccent,
                    monospaceValue = true
                )
                KeyValueRow(
                    label = "BLE GATT Server",
                    value = if (transport.isGattServerRunning) {
                        "Running (${transport.serverSubscribedClientCount} sub)"
                    } else {
                        "Stopped"
                    },
                    valueColor = if (transport.isGattServerRunning) OperationalGreen else SecondarySlate
                )
                KeyValueRow(
                    label = "Protocol Spec",
                    value = snapshot.nodeIdentity.protocolVersion,
                    monospaceValue = true
                )
                KeyValueRow(
                    label = "Build Version",
                    value = "v${snapshot.nodeIdentity.appVersion} (Stage E)",
                    monospaceValue = true
                )
            }
        }

        item {
            PermissionReadinessBanner(
                hardwareState = hw,
                onRequestPermissions = onRequestPermissions,
                onOpenBluetoothSettings = onOpenBluetoothSettings
            )
        }

        item {
            SectionHeader(title = "Live Network Telemetry")
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricTile(
                        label = "Discovered Peers",
                        value = telemetry.discoveredPeerCount.toString(),
                        subtitle = if (transport.isScanning) "Scanning active" else "Scanner idle",
                        accentColor = CyanAccent,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "Active GATT Links",
                        value = telemetry.activeGattLinks.toString(),
                        subtitle = "${transport.serverSubscribedClientCount} server sub(s)",
                        accentColor = if (telemetry.activeGattLinks > 0) OperationalGreen else ElectricBlue,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricTile(
                        label = "Queued Packets",
                        value = telemetry.queuedMessageCount.toString(),
                        subtitle = "${telemetry.acknowledgedMessageCount} ACK verified",
                        accentColor = PureWhite,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "Relay Engine",
                        value = when (telemetry.relayEngineState) {
                            RelayEngineState.EXPERIMENTAL_ACTIVE,
                            RelayEngineState.ACTIVE -> "EXP"
                            else -> "OFF"
                        },
                        subtitle = "${telemetry.relayQueueCount} S&F • ${telemetry.relayedHopsCount} hops",
                        accentColor = when (telemetry.relayEngineState) {
                            RelayEngineState.EXPERIMENTAL_ACTIVE,
                            RelayEngineState.ACTIVE -> CyanAccent
                            else -> StandbyAmber
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        item {
            AntComCard {
                SectionHeader(
                    title = "Hardware Diagnostics",
                    trailing = {
                        IconButton(
                            onClick = viewModel::refreshDiagnostics,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh hardware diagnostics",
                                tint = CyanAccent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                )
                Spacer(modifier = Modifier.height(6.dp))
                KeyValueRow(
                    label = "Android Runtime",
                    value = "Android ${hw.androidRelease} (API ${hw.androidSdkInt})",
                    monospaceValue = true
                )
                KeyValueRow(
                    label = "BLE Hardware Support",
                    value = if (hw.isBleSupported) "Supported" else "Unavailable",
                    valueColor = if (hw.isBleSupported) OperationalGreen else AlertRed
                )
                KeyValueRow(
                    label = "BLE Peripheral Advertising",
                    value = if (hw.isPeripheralAdvertisingSupported) "Supported" else "Unavailable / Off",
                    valueColor = if (hw.isPeripheralAdvertisingSupported) OperationalGreen else StandbyAmber
                )
                KeyValueRow(
                    label = "Bluetooth Adapter",
                    value = if (hw.isBluetoothEnabled) "Enabled" else "Disabled",
                    valueColor = if (hw.isBluetoothEnabled) OperationalGreen else StandbyAmber
                )
                KeyValueRow(
                    label = "Runtime Permissions",
                    value = "${hw.permissions.count { it.isGranted }}/${hw.permissions.size} Granted",
                    valueColor = if (hw.allPermissionsGranted) OperationalGreen else StandbyAmber,
                    monospaceValue = true
                )
            }
        }

        item {
            AntComCard {
                SectionHeader(title = "Architecture Roadmap Status")
                Spacer(modifier = Modifier.height(10.dp))
                snapshot.milestones.forEachIndexed { index, milestone ->
                    val tone = when (milestone.status) {
                        StageStatus.COMPLETED -> StatusTone.OPERATIONAL
                        StageStatus.ARCHITECTURE_READY -> StatusTone.INFO
                        StageStatus.PLANNED -> StatusTone.NEUTRAL
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = milestone.code,
                                    style = MonoCodeStyle,
                                    color = CyanAccent
                                )
                                Text(
                                    text = milestone.title,
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Text(
                                text = milestone.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = SecondarySlate
                            )
                        }
                        StatusBadge(
                            label = milestone.status.label,
                            tone = tone,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                    if (index < snapshot.milestones.lastIndex) {
                        HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
                    }
                }
            }
        }
    }
}
