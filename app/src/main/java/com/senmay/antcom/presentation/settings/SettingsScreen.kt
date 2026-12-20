package com.senmay.antcom.presentation.settings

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.senmay.antcom.core.protocol.ProtocolConstants
import com.senmay.antcom.presentation.components.AntComCard
import com.senmay.antcom.presentation.components.KeyValueRow
import com.senmay.antcom.presentation.components.SectionHeader
import com.senmay.antcom.presentation.components.StatusBadge
import com.senmay.antcom.presentation.components.StatusTone
import com.senmay.antcom.presentation.theme.AlertRed
import com.senmay.antcom.presentation.theme.CyanAccent
import com.senmay.antcom.presentation.theme.DeepBlack
import com.senmay.antcom.presentation.theme.ElectricBlue
import com.senmay.antcom.presentation.theme.ElevatedNavy
import com.senmay.antcom.presentation.theme.MonoCodeStyle
import com.senmay.antcom.presentation.theme.OperationalGreen
import com.senmay.antcom.presentation.theme.PureWhite
import com.senmay.antcom.presentation.theme.SecondarySlate
import com.senmay.antcom.presentation.theme.SubtleBorder

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onRequestPermissions: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onOpenAppSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val settings = state.settings
    val hw = state.hardwareState

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            AntComCard(highlighted = true) {
                SectionHeader(title = "Local Node Configuration")
                Spacer(modifier = Modifier.height(8.dp))
                KeyValueRow(
                    label = "Persistent Node ID",
                    value = settings.nodeId,
                    valueColor = CyanAccent,
                    monospaceValue = true
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = state.aliasInput,
                    onValueChange = viewModel::onAliasInputChanged,
                    label = { Text("Node Alias") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ElectricBlue,
                        unfocusedBorderColor = SubtleBorder,
                        focusedLabelColor = CyanAccent,
                        unfocusedLabelColor = SecondarySlate,
                        focusedContainerColor = DeepBlack,
                        unfocusedContainerColor = DeepBlack,
                        focusedTextColor = PureWhite,
                        unfocusedTextColor = PureWhite
                    )
                )
                if (state.feedbackMessage != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = state.feedbackMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.isFeedbackError) AlertRed else OperationalGreen
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = viewModel::onSaveAlias,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricBlue,
                        contentColor = PureWhite
                    )
                ) {
                    Text("Save Node Alias")
                }
            }
        }

        item {
            AntComCard {
                SectionHeader(
                    title = "Protocol Preferences",
                    trailing = {
                        StatusBadge(label = "Stage C / E Prep", tone = StatusTone.INFO)
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Default Packet TTL",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Allowed hop budget (${ProtocolConstants.MIN_TTL}–${ProtocolConstants.MAX_TTL}; >=2 enables relay)",
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondarySlate
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = viewModel::onDecrementTtl,
                            enabled = settings.defaultTtl > ProtocolConstants.MIN_TTL,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            border = BorderStroke(1.dp, SubtleBorder)
                        ) {
                            Text("-", color = PureWhite)
                        }
                        Text(
                            text = settings.defaultTtl.toString(),
                            style = MonoCodeStyle,
                            color = CyanAccent
                        )
                        OutlinedButton(
                            onClick = viewModel::onIncrementTtl,
                            enabled = settings.defaultTtl < ProtocolConstants.MAX_TTL,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            border = BorderStroke(1.dp, SubtleBorder)
                        ) {
                            Text("+", color = PureWhite)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = SubtleBorder)
                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Default Emergency Priority",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Tag new draft packets with EMERGENCY priority header.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondarySlate
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = settings.preferEmergencyPriority,
                        onCheckedChange = viewModel::onEmergencyPriorityToggled,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = PureWhite,
                            checkedTrackColor = ElectricBlue,
                            uncheckedThumbColor = SecondarySlate,
                            uncheckedTrackColor = ElevatedNavy
                        )
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = SubtleBorder)
                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Relay Foundation (Experimental)",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Store-and-forward packets for neighboring nodes (TTL>1, dedup & loop guard).",
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondarySlate
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = settings.relayEnabled,
                        onCheckedChange = viewModel::onRelayEnabledToggled,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = PureWhite,
                            checkedTrackColor = ElectricBlue,
                            uncheckedThumbColor = SecondarySlate,
                            uncheckedTrackColor = ElevatedNavy
                        )
                    )
                }
            }
        }

        item {
            AntComCard {
                SectionHeader(title = "Android BLE Permissions")
                Spacer(modifier = Modifier.height(10.dp))
                hw.permissions.forEachIndexed { index, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = item.displayName,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = item.rationale,
                                style = MaterialTheme.typography.bodySmall,
                                color = SecondarySlate
                            )
                        }
                        StatusBadge(
                            label = if (item.isGranted) "Granted" else "Missing",
                            tone = if (item.isGranted) StatusTone.OPERATIONAL else StatusTone.WARNING,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                    if (index < hw.permissions.lastIndex) {
                        HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onRequestPermissions,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElectricBlue,
                            contentColor = PureWhite
                        )
                    ) {
                        Text("Request BLE")
                    }
                    OutlinedButton(
                        onClick = onOpenBluetoothSettings,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CyanAccent)
                    ) {
                        Text("BT Settings")
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onOpenAppSettings,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SubtleBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SecondarySlate)
                ) {
                    Text("Open Android App Permission Settings")
                }
            }
        }

        item {
            AntComCard {
                SectionHeader(
                    title = "Local Storage (Room SQLite)",
                    trailing = {
                        StatusBadge(label = "Stage D Active", tone = StatusTone.OPERATIONAL)
                    }
                )
                Spacer(modifier = Modifier.height(6.dp))
                KeyValueRow(
                    label = "Persisted Peers",
                    value = "${state.storageStats.persistedPeerCount}",
                    valueColor = CyanAccent,
                    monospaceValue = true
                )
                KeyValueRow(
                    label = "Stored Messages",
                    value = "${state.storageStats.persistedMessageCount}",
                    monospaceValue = true
                )
                KeyValueRow(
                    label = "Pending Outbox",
                    value = "${state.storageStats.pendingOutboxCount}",
                    monospaceValue = true
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = viewModel::onClearMessages,
                        enabled = state.storageStats.persistedMessageCount > 0,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, AlertRed.copy(alpha = 0.55f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AlertRed)
                    ) {
                        Text("Clear Messages")
                    }
                    OutlinedButton(
                        onClick = viewModel::onClearKnownPeers,
                        enabled = state.storageStats.persistedPeerCount > 0,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = SecondarySlate)
                    ) {
                        Text("Clear Peers")
                    }
                }
            }
        }

        item {
            AntComCard {
                SectionHeader(title = "Application & Research Info")
                Spacer(modifier = Modifier.height(6.dp))
                KeyValueRow(label = "Project", value = "ANT-COM")
                KeyValueRow(
                    label = "Application ID",
                    value = settings.applicationId,
                    monospaceValue = true
                )
                KeyValueRow(
                    label = "Version",
                    value = settings.versionName,
                    monospaceValue = true
                )
                KeyValueRow(label = "Developer", value = settings.developerName)
                KeyValueRow(
                    label = "Minimum SDK",
                    value = "API ${settings.minSdk} (Android 8.0)",
                    monospaceValue = true
                )
                KeyValueRow(
                    label = "Device Runtime",
                    value = "API ${hw.androidSdkInt} (Android ${hw.androidRelease})",
                    monospaceValue = true
                )
            }
        }
    }
}

