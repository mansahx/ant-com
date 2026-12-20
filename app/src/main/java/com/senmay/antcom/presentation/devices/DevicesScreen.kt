package com.senmay.antcom.presentation.devices

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.senmay.antcom.core.bluetooth.BleRadioState
import com.senmay.antcom.domain.model.PeerConnectionState
import com.senmay.antcom.domain.model.PeerDevice
import com.senmay.antcom.presentation.components.AntComCard
import com.senmay.antcom.presentation.components.EmptyStatePanel
import com.senmay.antcom.presentation.components.KeyValueRow
import com.senmay.antcom.presentation.components.PermissionReadinessBanner
import com.senmay.antcom.presentation.components.SectionHeader
import com.senmay.antcom.presentation.components.StageNoticeCard
import com.senmay.antcom.presentation.components.StatusBadge
import com.senmay.antcom.presentation.components.StatusTone
import com.senmay.antcom.presentation.theme.AlertRed
import com.senmay.antcom.presentation.theme.AlertRedBg
import com.senmay.antcom.presentation.theme.CyanAccent
import com.senmay.antcom.presentation.theme.ElectricBlue
import com.senmay.antcom.presentation.theme.OperationalGreen
import com.senmay.antcom.presentation.theme.PureWhite
import com.senmay.antcom.presentation.theme.SecondarySlate
import com.senmay.antcom.presentation.theme.SubtleBorder

@Composable
fun DevicesScreen(
    viewModel: DevicesViewModel,
    onRequestPermissions: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val transport = state.transportStatus
    val hw = state.hardwareState

    val radioTone = when (transport.radioState) {
        BleRadioState.ACTIVE_DUAL_ROLE,
        BleRadioState.SCANNING,
        BleRadioState.ADVERTISING -> StatusTone.OPERATIONAL
        BleRadioState.ERROR -> StatusTone.ERROR
        BleRadioState.IDLE -> StatusTone.NEUTRAL
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            PermissionReadinessBanner(
                hardwareState = hw,
                onRequestPermissions = onRequestPermissions,
                onOpenBluetoothSettings = onOpenBluetoothSettings
            )
        }

        item {
            AntComCard(highlighted = true) {
                SectionHeader(
                    title = "BLE Radio Control Deck",
                    trailing = {
                        StatusBadge(label = transport.radioState.label, tone = radioTone)
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Control real Android BLE discovery and peripheral GATT hosting. Both devices require ANT-COM installed with Bluetooth enabled.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondarySlate
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            if (!hw.allPermissionsGranted) {
                                onRequestPermissions()
                            } else if (!hw.isBluetoothEnabled) {
                                onOpenBluetoothSettings()
                            } else {
                                viewModel.onToggleScan()
                            }
                        },
                        enabled = hw.isBleSupported,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (transport.isScanning) OperationalGreen else ElectricBlue,
                            contentColor = PureWhite
                        )
                    ) {
                        Icon(
                            imageVector = if (transport.isScanning) Icons.Rounded.StopCircle else Icons.Rounded.Radar,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (transport.isScanning) "Stop Scan" else "Scan Peers")
                    }

                    val isHosting = transport.isAdvertising || transport.isGattServerRunning
                    OutlinedButton(
                        onClick = {
                            if (!hw.allPermissionsGranted) {
                                onRequestPermissions()
                            } else if (!hw.isBluetoothEnabled) {
                                onOpenBluetoothSettings()
                            } else {
                                viewModel.onToggleAdvertise()
                            }
                        },
                        enabled = hw.isBleSupported,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            1.dp,
                            if (isHosting) OperationalGreen else ElectricBlue.copy(alpha = 0.65f)
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = if (isHosting) OperationalGreen else CyanAccent
                        )
                    ) {
                        Icon(
                            imageVector = if (isHosting) Icons.Rounded.StopCircle else Icons.Rounded.Sensors,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isHosting) "Stop Adv" else "Advertise")
                    }
                }

                if (transport.isAnyRadioActive) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = viewModel::onStopAllRadio,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, AlertRed.copy(alpha = 0.55f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AlertRed)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PowerSettingsNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Stop All Radio & Close Links")
                    }
                }

                if (transport.lastError != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = AlertRedBg,
                        border = BorderStroke(1.dp, AlertRed.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = transport.lastError,
                            style = MaterialTheme.typography.bodySmall,
                            color = PureWhite,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else if (transport.lastEvent != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    StageNoticeCard(
                        title = "Radio Event",
                        message = transport.lastEvent
                    )
                }
            }
        }

        item {
            AntComCard {
                SectionHeader(title = "ANT-COM GATT Profile Telemetry")
                Spacer(modifier = Modifier.height(6.dp))
                KeyValueRow(
                    label = "Service UUID",
                    value = state.serviceUuid.take(18) + "…",
                    valueColor = CyanAccent,
                    monospaceValue = true
                )
                KeyValueRow(
                    label = "GATT Server",
                    value = if (transport.isGattServerRunning) {
                        "Active (${transport.serverSubscribedClientCount} sub)"
                    } else {
                        "Stopped"
                    },
                    valueColor = if (transport.isGattServerRunning) OperationalGreen else SecondarySlate
                )
                KeyValueRow(
                    label = "Peripheral Advertising",
                    value = if (transport.isAdvertising) "Broadcasting" else "Stopped",
                    valueColor = if (transport.isAdvertising) OperationalGreen else SecondarySlate
                )
                KeyValueRow(
                    label = "Observed / Linked Peers",
                    value = "${state.peers.size} observed • ${transport.activeClientLinkCount} linked",
                    monospaceValue = true
                )
            }
        }

        item {
            SectionHeader(title = "Discovered ANT-COM Peers")
        }

        if (state.peers.isEmpty()) {
            item {
                EmptyStatePanel(
                    icon = Icons.AutoMirrored.Rounded.BluetoothSearching,
                    title = if (transport.isScanning) {
                        "Listening for Nearby ANT-COM Nodes…"
                    } else {
                        "No Nearby ANT-COM Nodes Observed"
                    },
                    description = if (transport.isScanning) {
                        "Scanning for advertisements matching ANT-COM Service UUID. Ensure a second Android device is running ANT-COM with Advertising active."
                    } else {
                        "Tap Scan Peers to listen for real nearby ANT-COM BLE advertisements. No simulated or fabricated devices are ever displayed."
                    },
                    stageTag = if (transport.isScanning) "Live BLE Scan Active" else "Zero Fake Peers Policy"
                )
            }
        } else {
            items(state.peers, key = { it.hardwareAddress ?: it.nodeId }) { peer ->
                PeerDeviceCard(
                    peer = peer,
                    onConnect = { address -> viewModel.onConnectPeer(address) },
                    onDisconnect = { address -> viewModel.onDisconnectPeer(address) }
                )
            }
        }

        if (state.offlineKnownPeers.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Known Peer Registry (Room)",
                    trailing = {
                        StatusBadge(
                            label = "${state.offlineKnownPeers.size} Saved",
                            tone = StatusTone.NEUTRAL
                        )
                    }
                )
            }

            items(state.offlineKnownPeers, key = { "saved-${it.nodeId}" }) { savedPeer ->
                AntComCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(text = savedPeer.alias, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = savedPeer.nodeId,
                                style = MaterialTheme.typography.labelMedium,
                                color = CyanAccent
                            )
                        }
                        StatusBadge(label = "Offline (Saved)", tone = StatusTone.NEUTRAL)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    KeyValueRow(
                        label = "Last RSSI",
                        value = "${savedPeer.rssiDbm} dBm",
                        monospaceValue = true
                    )
                    KeyValueRow(
                        label = "GATT Identity",
                        value = if (savedPeer.isIdentityVerifiedViaGatt) "Previously Verified" else "Advertisement Only",
                        valueColor = SecondarySlate
                    )
                }
            }
        }
    }
}

@Composable
private fun PeerDeviceCard(
    peer: PeerDevice,
    onConnect: (String) -> Unit,
    onDisconnect: (String) -> Unit
) {
    val isConnected = peer.connectionState == PeerConnectionState.CONNECTED
    val isConnecting = peer.connectionState == PeerConnectionState.CONNECTING
    val address = peer.hardwareAddress

    AntComCard(highlighted = isConnected) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(text = peer.alias, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = peer.nodeId,
                    style = MaterialTheme.typography.labelMedium,
                    color = CyanAccent
                )
            }
            StatusBadge(
                label = peer.connectionState.label,
                tone = when (peer.connectionState) {
                    PeerConnectionState.CONNECTED -> StatusTone.OPERATIONAL
                    PeerConnectionState.CONNECTING -> StatusTone.INFO
                    PeerConnectionState.ERROR -> StatusTone.ERROR
                    PeerConnectionState.DISCOVERED -> StatusTone.INFO
                    PeerConnectionState.DISCONNECTED -> StatusTone.NEUTRAL
                }
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(color = SubtleBorder)
        Spacer(modifier = Modifier.height(6.dp))

        if (address != null) {
            KeyValueRow(
                label = "BLE Address",
                value = address,
                monospaceValue = true
            )
        }
        KeyValueRow(
            label = "Signal (RSSI)",
            value = "${peer.rssiDbm} dBm",
            monospaceValue = true
        )
        KeyValueRow(
            label = "GATT Identity",
            value = if (peer.isIdentityVerifiedViaGatt) "Verified (Metadata Read)" else "Advertisement Only",
            valueColor = if (peer.isIdentityVerifiedViaGatt) OperationalGreen else SecondarySlate
        )
        if (peer.negotiatedMtu != null) {
            KeyValueRow(
                label = "Negotiated MTU",
                value = "${peer.negotiatedMtu} bytes",
                valueColor = CyanAccent,
                monospaceValue = true
            )
        }
        if (peer.lastError != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = peer.lastError,
                style = MaterialTheme.typography.bodySmall,
                color = AlertRed
            )
        }

        if (address != null) {
            Spacer(modifier = Modifier.height(10.dp))
            if (isConnected || isConnecting) {
                OutlinedButton(
                    onClick = { onDisconnect(address) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, AlertRed.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AlertRed)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LinkOff,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isConnecting) "Cancel Connection" else "Disconnect GATT")
                }
            } else {
                Button(
                    onClick = { onConnect(address) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricBlue,
                        contentColor = PureWhite
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Link,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Connect GATT Link")
                }
            }
        }
    }
}
