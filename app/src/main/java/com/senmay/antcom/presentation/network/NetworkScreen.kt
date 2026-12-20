package com.senmay.antcom.presentation.network

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.senmay.antcom.domain.model.PeerConnectionState
import com.senmay.antcom.domain.model.PeerDevice
import com.senmay.antcom.domain.model.RelayEngineState
import com.senmay.antcom.presentation.components.AntComCard
import com.senmay.antcom.presentation.components.KeyValueRow
import com.senmay.antcom.presentation.components.SectionHeader
import com.senmay.antcom.presentation.components.StageNoticeCard
import com.senmay.antcom.presentation.components.StatusBadge
import com.senmay.antcom.presentation.components.StatusTone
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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NetworkScreen(
    viewModel: NetworkViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val telemetry = state.telemetry
    val hw = state.hardwareState

    val relayBadgeTone = when (telemetry.relayEngineState) {
        RelayEngineState.EXPERIMENTAL_ACTIVE,
        RelayEngineState.ACTIVE -> StatusTone.INFO
        RelayEngineState.DISABLED -> StatusTone.NEUTRAL
        RelayEngineState.STANDBY_STAGE_E -> StatusTone.WARNING
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            AntComCard(highlighted = true) {
                SectionHeader(
                    title = "Local Topology Radar",
                    trailing = {
                        StatusBadge(
                            label = "${telemetry.discoveredPeerCount} Neighbors",
                            tone = if (telemetry.discoveredPeerCount > 0) StatusTone.OPERATIONAL else StatusTone.INFO
                        )
                    }
                )
                Spacer(modifier = Modifier.height(12.dp))
                NodeTopologyCanvas(
                    localNodeId = telemetry.localNodeId,
                    isRadioActive = state.transportStatus.isAnyRadioActive,
                    isBluetoothReady = hw.isBluetoothEnabled && hw.isBleSupported,
                    peers = state.observedPeers,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Plots real local and observed BLE neighbors. Green links indicate verified GATT sessions eligible for Stage E store-and-forward relaying.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondarySlate
                )
            }
        }

        item {
            AntComCard {
                SectionHeader(
                    title = "Relay & Store-and-Forward Engine",
                    trailing = {
                        StatusBadge(label = telemetry.relayEngineState.label, tone = relayBadgeTone)
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))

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
                            text = "Deterministic Relay Foundation",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Forward non-local packets with TTL>1, duplicate filtering, and Room store-and-forward.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondarySlate
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = state.isRelayEnabled,
                        onCheckedChange = viewModel::onRelayEnabledChanged,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = PureWhite,
                            checkedTrackColor = ElectricBlue,
                            uncheckedThumbColor = SecondarySlate,
                            uncheckedTrackColor = ElevatedNavy
                        )
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = SubtleBorder)
                Spacer(modifier = Modifier.height(8.dp))

                KeyValueRow(
                    label = "Local Node ID",
                    value = telemetry.localNodeId,
                    valueColor = CyanAccent,
                    monospaceValue = true
                )
                KeyValueRow(
                    label = "Multi-Hop RF Status",
                    value = if (telemetry.multiHopAvailable) {
                        "Validated"
                    } else {
                        "Experimental (Pending 3-Phone RF Test)"
                    },
                    valueColor = StandbyAmber
                )
                KeyValueRow(
                    label = "Store-and-Forward Queue",
                    value = "${telemetry.relayQueueCount} frame(s)",
                    valueColor = if (telemetry.relayQueueCount > 0) CyanAccent else PureWhite,
                    monospaceValue = true
                )
                KeyValueRow(
                    label = "Relayed Hops Forwarded",
                    value = "${telemetry.relayedHopsCount}",
                    valueColor = if (telemetry.relayedHopsCount > 0) OperationalGreen else PureWhite,
                    monospaceValue = true
                )
                KeyValueRow(
                    label = "Duplicate Cache / Dropped",
                    value = "${telemetry.duplicateCacheSize} IDs • ${telemetry.droppedDuplicateCount} dropped",
                    monospaceValue = true
                )
                KeyValueRow(
                    label = "Expired TTL Dropped",
                    value = "${telemetry.droppedExpiredTtlCount}",
                    monospaceValue = true
                )
                KeyValueRow(
                    label = "Configured Default TTL",
                    value = "${telemetry.defaultTtl} hop(s)",
                    monospaceValue = true
                )

                if (telemetry.relayQueueCount > 0) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = viewModel::onClearRelayQueue,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = SecondarySlate)
                    ) {
                        Text("Clear Buffered Relay Queue")
                    }
                }
            }
        }

        item {
            AntComCard {
                SectionHeader(title = "Protocol Frame & Relay Pipeline")
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PROTOCOL_FIELDS.forEach { field ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ElevatedNavy,
                            border = BorderStroke(1.dp, SubtleBorder)
                        ) {
                            Text(
                                text = field,
                                style = MonoCodeStyle,
                                color = CyanAccent,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                StageNoticeCard(
                    title = "Research Scope Guardrail",
                    message = "Stage E implements deterministic store-and-forward relaying (TTL decrement, duplicate detection, loop prevention, and end-to-end ACK forwarding). Q-Learning and adaptive routing remain intentionally excluded pending 3-device physical RF validation."
                )
            }
        }
    }
}

@Composable
private fun NodeTopologyCanvas(
    localNodeId: String,
    isRadioActive: Boolean,
    isBluetoothReady: Boolean,
    peers: List<PeerDevice>,
    modifier: Modifier = Modifier
) {
    val nodeGlowColor = when {
        isRadioActive -> OperationalGreen
        isBluetoothReady -> ElectricBlue
        else -> StandbyAmber
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = DeepBlack,
        border = BorderStroke(1.dp, SubtleBorder)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val maxRadius = minOf(size.width, size.height) * 0.42f

                // Concentric telemetry rings
                listOf(0.4f, 0.7f, 1.0f).forEach { factor ->
                    drawCircle(
                        color = SubtleBorder.copy(alpha = 0.7f),
                        radius = maxRadius * factor,
                        center = center,
                        style = Stroke(width = 1.2.dp.toPx())
                    )
                }

                // Crosshair axis lines
                drawLine(
                    color = SubtleBorder.copy(alpha = 0.45f),
                    start = Offset(center.x - maxRadius, center.y),
                    end = Offset(center.x + maxRadius, center.y),
                    strokeWidth = 1.dp.toPx()
                )
                drawLine(
                    color = SubtleBorder.copy(alpha = 0.45f),
                    start = Offset(center.x, center.y - maxRadius),
                    end = Offset(center.x, center.y + maxRadius),
                    strokeWidth = 1.dp.toPx()
                )

                // Plot real observed peers only (zero fabricated nodes)
                if (peers.isNotEmpty()) {
                    val angleStep = (2.0 * PI) / peers.size
                    peers.forEachIndexed { index, peer ->
                        val angle = angleStep * index
                        val distanceFactor = if (peer.connectionState == PeerConnectionState.CONNECTED) {
                            0.62f
                        } else {
                            0.84f
                        }
                        val peerOffset = Offset(
                            x = center.x + (maxRadius * distanceFactor * cos(angle)).toFloat(),
                            y = center.y + (maxRadius * distanceFactor * sin(angle)).toFloat()
                        )
                        val isLinked = peer.connectionState == PeerConnectionState.CONNECTED
                        drawLine(
                            color = if (isLinked) {
                                OperationalGreen.copy(alpha = 0.85f)
                            } else {
                                ElectricBlue.copy(alpha = 0.45f)
                            },
                            start = center,
                            end = peerOffset,
                            strokeWidth = if (isLinked) 2.2.dp.toPx() else 1.2.dp.toPx()
                        )
                        drawCircle(
                            color = if (isLinked) OperationalGreen else CyanAccent,
                            radius = if (isLinked) 7.dp.toPx() else 5.5.dp.toPx(),
                            center = peerOffset
                        )
                    }
                }

                // Local node radial glow
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            nodeGlowColor.copy(alpha = 0.35f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = 34.dp.toPx()
                    ),
                    radius = 34.dp.toPx(),
                    center = center
                )

                // Local node core dot
                drawCircle(
                    color = ElectricBlue,
                    radius = 12.dp.toPx(),
                    center = center
                )
                drawCircle(
                    color = CyanAccent,
                    radius = 6.dp.toPx(),
                    center = center
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "LOCAL NODE: $localNodeId",
                    style = MonoCodeStyle,
                    color = PureWhite
                )
            }
        }
    }
}

private val PROTOCOL_FIELDS = listOf(
    "CRC-32",
    "MESSAGE_ID (16B)",
    "SENDER_ID",
    "DEST_ID",
    "TTL DECREMENT",
    "DEDUP CACHE",
    "LOOP GUARD",
    "STORE & FORWARD",
    "END-TO-END ACK"
)
