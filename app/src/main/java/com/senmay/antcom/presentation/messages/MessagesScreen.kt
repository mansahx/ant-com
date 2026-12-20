package com.senmay.antcom.presentation.messages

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ScheduleSend
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.senmay.antcom.core.protocol.DeliveryStatus
import com.senmay.antcom.core.protocol.MessagePriority
import com.senmay.antcom.core.protocol.ProtocolConstants
import com.senmay.antcom.domain.model.AntMessage
import com.senmay.antcom.domain.model.MessageDirection
import com.senmay.antcom.presentation.components.AntComCard
import com.senmay.antcom.presentation.components.EmptyStatePanel
import com.senmay.antcom.presentation.components.KeyValueRow
import com.senmay.antcom.presentation.components.SectionHeader
import com.senmay.antcom.presentation.components.StageNoticeCard
import com.senmay.antcom.presentation.components.StatusBadge
import com.senmay.antcom.presentation.components.StatusTone
import com.senmay.antcom.presentation.theme.AlertRed
import com.senmay.antcom.presentation.theme.AlertRedBg
import com.senmay.antcom.presentation.theme.BlueSurfaceTint
import com.senmay.antcom.presentation.theme.CyanAccent
import com.senmay.antcom.presentation.theme.DeepBlack
import com.senmay.antcom.presentation.theme.ElectricBlue
import com.senmay.antcom.presentation.theme.ElevatedNavy
import com.senmay.antcom.presentation.theme.MonoCodeStyle
import com.senmay.antcom.presentation.theme.OperationalGreen
import com.senmay.antcom.presentation.theme.PureWhite
import com.senmay.antcom.presentation.theme.SecondarySlate
import com.senmay.antcom.presentation.theme.StandbyAmber
import com.senmay.antcom.presentation.theme.SubtleBorder

@Composable
fun MessagesScreen(
    viewModel: MessagesViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val payloadBytesCount = state.draftText.trim().toByteArray(Charsets.UTF_8).size
    val hasRecipient = state.selectedRecipientNodeId != null
    val isOnlineTarget = state.isSelectedRecipientOnline

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            AntComCard(highlighted = isOnlineTarget) {
                SectionHeader(
                    title = "Packet Composer",
                    trailing = {
                        StatusBadge(
                            label = when {
                                state.connectedPeerCount > 0 -> "${state.connectedPeerCount} Linked"
                                state.recipientOptions.isNotEmpty() -> "Outbox Ready"
                                else -> "No Peers"
                            },
                            tone = when {
                                state.connectedPeerCount > 0 -> StatusTone.OPERATIONAL
                                state.recipientOptions.isNotEmpty() -> StatusTone.INFO
                                else -> StatusTone.WARNING
                            }
                        )
                    }
                )
                Spacer(modifier = Modifier.height(8.dp))
                KeyValueRow(
                    label = "Origin Node",
                    value = state.localNodeId,
                    valueColor = CyanAccent,
                    monospaceValue = true
                )
                KeyValueRow(
                    label = "Storage & Integrity",
                    value = "Room DB • TTL ${state.defaultTtl} • CRC-32 + ACK",
                    monospaceValue = true
                )

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "DESTINATION PEER",
                    style = MaterialTheme.typography.labelSmall,
                    color = SecondarySlate
                )
                Spacer(modifier = Modifier.height(6.dp))

                if (state.recipientOptions.isEmpty()) {
                    StageNoticeCard(
                        title = "No Known ANT-COM Peers Yet",
                        message = "Discover and connect to a nearby peer on the Devices tab. Discovered peers are saved in Room so you can queue offline outbox messages later."
                    )
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.recipientOptions, key = { it.nodeId }) { peer ->
                            val selected = peer.nodeId == state.selectedRecipientNodeId
                            val suffix = if (peer.isOnline) "Online" else "Outbox"
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.onRecipientSelected(peer.nodeId) },
                                label = { Text("${peer.alias} • $suffix") },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = ElevatedNavy,
                                    labelColor = SecondarySlate,
                                    selectedContainerColor = BlueSurfaceTint,
                                    selectedLabelColor = if (peer.isOnline) OperationalGreen else CyanAccent
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    when {
                                        selected && peer.isOnline -> OperationalGreen
                                        selected -> ElectricBlue
                                        else -> SubtleBorder
                                    }
                                )
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "PRIORITY HEADER",
                    style = MaterialTheme.typography.labelSmall,
                    color = SecondarySlate
                )
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(COMPOSER_PRIORITIES) { priority ->
                        val selected = priority == state.selectedPriority
                        val activeBorder = if (priority == MessagePriority.EMERGENCY) {
                            AlertRed
                        } else {
                            ElectricBlue
                        }
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.onPrioritySelected(priority) },
                            label = { Text(priority.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = ElevatedNavy,
                                labelColor = SecondarySlate,
                                selectedContainerColor = if (priority == MessagePriority.EMERGENCY) {
                                    AlertRedBg
                                } else {
                                    BlueSurfaceTint
                                },
                                selectedLabelColor = if (priority == MessagePriority.EMERGENCY) {
                                    AlertRed
                                } else {
                                    CyanAccent
                                }
                            ),
                            border = BorderStroke(
                                1.dp,
                                if (selected) activeBorder else SubtleBorder
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = state.draftText,
                    onValueChange = viewModel::onDraftChanged,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(
                            text = when {
                                isOnlineTarget -> "Enter message payload to transmit over BLE…"
                                hasRecipient -> "Enter payload to queue in Room offline outbox…"
                                else -> "Discover a peer on Devices tab first…"
                            },
                            color = SecondarySlate
                        )
                    },
                    supportingText = {
                        Text(
                            text = "$payloadBytesCount / ${ProtocolConstants.MAX_PAYLOAD_BYTES} bytes (UTF-8)",
                            style = MonoCodeStyle,
                            color = if (payloadBytesCount > ProtocolConstants.MAX_PAYLOAD_BYTES) {
                                AlertRed
                            } else {
                                SecondarySlate
                            }
                        )
                    },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ElectricBlue,
                        unfocusedBorderColor = SubtleBorder,
                        focusedContainerColor = DeepBlack,
                        unfocusedContainerColor = DeepBlack,
                        focusedTextColor = PureWhite,
                        unfocusedTextColor = PureWhite
                    )
                )

                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = viewModel::onSendPacket,
                    enabled = hasRecipient &&
                        state.draftText.isNotBlank() &&
                        payloadBytesCount <= ProtocolConstants.MAX_PAYLOAD_BYTES,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.selectedPriority == MessagePriority.EMERGENCY) {
                            AlertRed
                        } else {
                            ElectricBlue
                        },
                        contentColor = PureWhite
                    )
                ) {
                    Icon(
                        imageVector = if (isOnlineTarget) {
                            Icons.AutoMirrored.Rounded.Send
                        } else {
                            Icons.AutoMirrored.Rounded.ScheduleSend
                        },
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        when {
                            !isOnlineTarget && hasRecipient -> "Queue in Offline Outbox (Room)"
                            state.selectedPriority == MessagePriority.EMERGENCY -> "Transmit Emergency Packet"
                            else -> "Transmit Packet (ACK Verified)"
                        }
                    )
                }

                if (state.composerNotice != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    if (state.isNoticeError) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = AlertRedBg,
                            border = BorderStroke(1.dp, AlertRed.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = state.composerNotice.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = PureWhite,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        StageNoticeCard(
                            title = "Protocol Dispatch",
                            message = state.composerNotice.orEmpty()
                        )
                    }
                }
            }
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(MessageFilter.entries) { filter ->
                    val selected = filter == state.selectedFilter
                    val label = if (filter == MessageFilter.PENDING && state.pendingOutboxCount > 0) {
                        "${filter.label} (${state.pendingOutboxCount})"
                    } else {
                        filter.label
                    }
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.onFilterSelected(filter) },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = ElevatedNavy,
                            labelColor = SecondarySlate,
                            selectedContainerColor = BlueSurfaceTint,
                            selectedLabelColor = CyanAccent
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (selected) ElectricBlue else SubtleBorder
                        )
                    )
                }
            }
        }

        item {
            SectionHeader(
                title = "Persisted Packet Ledger (Room)",
                trailing = {
                    StatusBadge(
                        label = "${state.messages.size} Stored",
                        tone = StatusTone.INFO
                    )
                }
            )
        }

        if (state.messages.isEmpty()) {
            item {
                EmptyStatePanel(
                    icon = Icons.Rounded.Forum,
                    title = "No Recorded Packet Exchanges",
                    description = "All sent, received, and queued offline packets are stored locally in Room. Messages only reach ACK Verified after a valid receiver ACK arrives.",
                    stageTag = "Room DB + Explicit ACK"
                )
            }
        } else {
            items(state.messages, key = { it.messageId }) { message ->
                MessageLedgerCard(
                    message = message,
                    onRetry = { viewModel.onRetryMessage(message.messageId) }
                )
            }
        }
    }
}

@Composable
private fun MessageLedgerCard(
    message: AntMessage,
    onRetry: () -> Unit
) {
    val isInbound = message.direction == MessageDirection.INBOUND
    val isRelay = message.direction == MessageDirection.RELAY
    val badgeLabel = when {
        isRelay && message.deliveryStatus == DeliveryStatus.SENT_UNACKED -> "Relayed Hop"
        isRelay -> "Buffered (S&F)"
        isInbound -> "Received • ACK Sent"
        message.deliveryStatus == DeliveryStatus.ACKNOWLEDGED -> "ACK Verified"
        else -> message.deliveryStatus.label
    }
    val badgeTone = when {
        isRelay && message.deliveryStatus == DeliveryStatus.SENT_UNACKED -> StatusTone.INFO
        isRelay -> StatusTone.WARNING
        isInbound -> StatusTone.OPERATIONAL
        message.deliveryStatus == DeliveryStatus.ACKNOWLEDGED -> StatusTone.OPERATIONAL
        message.deliveryStatus == DeliveryStatus.FAILED -> StatusTone.ERROR
        else -> StatusTone.WARNING
    }

    AntComCard(highlighted = message.messageType.name == "EMERGENCY") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusBadge(
                label = when (message.direction) {
                    MessageDirection.INBOUND -> "INBOUND"
                    MessageDirection.OUTBOUND -> "OUTBOUND"
                    MessageDirection.RELAY -> "RELAY"
                },
                tone = when (message.direction) {
                    MessageDirection.INBOUND -> StatusTone.INFO
                    MessageDirection.RELAY -> StatusTone.WARNING
                    MessageDirection.OUTBOUND -> StatusTone.NEUTRAL
                }
            )
            StatusBadge(label = badgeLabel, tone = badgeTone)
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "${message.senderId} -> ${message.destinationId}",
            style = MonoCodeStyle,
            color = CyanAccent
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = message.payload,
            style = MaterialTheme.typography.bodyLarge,
            color = PureWhite
        )

        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(color = SubtleBorder)
        Spacer(modifier = Modifier.height(6.dp))

        KeyValueRow(
            label = "Packet ID",
            value = message.messageId.take(8).uppercase(),
            monospaceValue = true
        )
        KeyValueRow(
            label = "Header",
            value = "${message.messageType.name} • ${message.priority.label} • TTL ${message.ttl}",
            valueColor = if (message.priority == MessagePriority.EMERGENCY) AlertRed else PureWhite,
            monospaceValue = true
        )

        if (!isInbound && message.acknowledgedAtEpochMs != null) {
            val rttMs = (message.acknowledgedAtEpochMs - message.createdAtEpochMs).coerceAtLeast(0L)
            KeyValueRow(
                label = "ACK Latency",
                value = "$rttMs ms",
                valueColor = OperationalGreen,
                monospaceValue = true
            )
        } else if (!isInbound && message.deliveryStatus == DeliveryStatus.QUEUED) {
            KeyValueRow(
                label = "Outbox Policy",
                value = "Auto-flushes on peer link",
                valueColor = StandbyAmber
            )
        } else if (!isInbound && message.retryCount > 0) {
            KeyValueRow(
                label = "Retries",
                value = "${message.retryCount}",
                valueColor = StandbyAmber,
                monospaceValue = true
            )
        }

        if (message.failureReason != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = message.failureReason,
                style = MaterialTheme.typography.bodySmall,
                color = AlertRed
            )
        }

        if (!isInbound && !isRelay && (
            message.deliveryStatus == DeliveryStatus.FAILED ||
                message.deliveryStatus == DeliveryStatus.QUEUED
            )
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onRetry,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.7f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = CyanAccent)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (message.deliveryStatus == DeliveryStatus.QUEUED) "Send Now" else "Retry Packet")
            }
        }
    }
}

private val COMPOSER_PRIORITIES = listOf(
    MessagePriority.NORMAL,
    MessagePriority.HIGH,
    MessagePriority.EMERGENCY
)
