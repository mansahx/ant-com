package com.senmay.antcom.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.senmay.antcom.domain.model.BluetoothHardwareState
import com.senmay.antcom.presentation.theme.AlertRed
import com.senmay.antcom.presentation.theme.AlertRedBg
import com.senmay.antcom.presentation.theme.BlueSurfaceTint
import com.senmay.antcom.presentation.theme.CyanAccent
import com.senmay.antcom.presentation.theme.CyanSurfaceTint
import com.senmay.antcom.presentation.theme.DarkNavy
import com.senmay.antcom.presentation.theme.DeepBlack
import com.senmay.antcom.presentation.theme.ElectricBlue
import com.senmay.antcom.presentation.theme.ElevatedNavy
import com.senmay.antcom.presentation.theme.MonoCodeStyle
import com.senmay.antcom.presentation.theme.MonoMetricStyle
import com.senmay.antcom.presentation.theme.OperationalGreen
import com.senmay.antcom.presentation.theme.OperationalGreenBg
import com.senmay.antcom.presentation.theme.PureWhite
import com.senmay.antcom.presentation.theme.SecondarySlate
import com.senmay.antcom.presentation.theme.StandbyAmber
import com.senmay.antcom.presentation.theme.StandbyAmberBg
import com.senmay.antcom.presentation.theme.SubtleBorder

enum class StatusTone {
    OPERATIONAL,
    INFO,
    WARNING,
    ERROR,
    NEUTRAL
}

@Composable
fun AntComCard(
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val borderColor = if (highlighted) ElectricBlue.copy(alpha = 0.55f) else SubtleBorder
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = DarkNavy,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            content = content
        )
    }
}

@Composable
fun StatusBadge(
    label: String,
    tone: StatusTone,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = when (tone) {
        StatusTone.OPERATIONAL -> OperationalGreenBg to OperationalGreen
        StatusTone.INFO -> CyanSurfaceTint to CyanAccent
        StatusTone.WARNING -> StandbyAmberBg to StandbyAmber
        StatusTone.ERROR -> AlertRedBg to AlertRed
        StatusTone.NEUTRAL -> ElevatedNavy to SecondarySlate
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(1.dp, fg.copy(alpha = 0.35f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(fg)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                color = fg,
                fontWeight = FontWeight.SemiBold
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.titleSmall,
            color = SecondarySlate,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (trailing != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
fun MetricTile(
    label: String,
    value: String,
    subtitle: String,
    accentColor: Color = CyanAccent,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = ElevatedNavy.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, SubtleBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = SecondarySlate,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MonoMetricStyle.copy(color = accentColor),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = SecondarySlate,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun KeyValueRow(
    label: String,
    value: String,
    valueColor: Color = PureWhite,
    monospaceValue: Boolean = false,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = SecondarySlate,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = if (monospaceValue) {
                MonoCodeStyle.copy(color = valueColor)
            } else {
                MaterialTheme.typography.bodyMedium.copy(
                    color = valueColor,
                    fontWeight = FontWeight.Medium
                )
            },
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun EmptyStatePanel(
    icon: ImageVector,
    title: String,
    description: String,
    stageTag: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    AntComCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(BlueSurfaceTint)
                    .border(1.dp, ElectricBlue.copy(alpha = 0.4f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = CyanAccent,
                    modifier = Modifier.size(28.dp)
                )
            }
            StatusBadge(label = stageTag, tone = StatusTone.INFO)
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = PureWhite,
                textAlign = TextAlign.Center
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = SecondarySlate,
                textAlign = TextAlign.Center
            )
            if (actionLabel != null && onActionClick != null) {
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedButton(
                    onClick = onActionClick,
                    border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.7f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CyanAccent)
                ) {
                    Text(text = actionLabel)
                }
            }
        }
    }
}

@Composable
fun PermissionReadinessBanner(
    hardwareState: BluetoothHardwareState,
    onRequestPermissions: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    when {
        !hardwareState.isBleSupported -> {
            BannerCard(
                modifier = modifier,
                icon = Icons.Rounded.BluetoothDisabled,
                tone = StatusTone.ERROR,
                title = "BLE Hardware Unavailable",
                description = "This device does not report Android Bluetooth Low Energy hardware support. ANT-COM will not simulate BLE peers or links."
            )
        }

        !hardwareState.allPermissionsGranted -> {
            BannerCard(
                modifier = modifier,
                icon = Icons.Rounded.GppMaybe,
                tone = StatusTone.WARNING,
                title = "Bluetooth Permissions Required",
                description = "Missing ${hardwareState.missingPermissions.size} runtime permission(s) for API ${hardwareState.androidSdkInt} BLE discovery and GATT access.",
                primaryActionLabel = "Grant Permissions",
                onPrimaryAction = onRequestPermissions
            )
        }

        !hardwareState.isBluetoothEnabled -> {
            BannerCard(
                modifier = modifier,
                icon = Icons.Rounded.BluetoothDisabled,
                tone = StatusTone.WARNING,
                title = "Bluetooth Radio Disabled",
                description = "BLE hardware is available and permissions are granted, but the system Bluetooth adapter is currently turned off.",
                primaryActionLabel = "Open Bluetooth Settings",
                onPrimaryAction = onOpenBluetoothSettings
            )
        }

        else -> {
            BannerCard(
                modifier = modifier,
                icon = Icons.Rounded.Info,
                tone = StatusTone.OPERATIONAL,
                title = "Hardware & Permissions Ready",
                description = "BLE radio is enabled and permissions are granted. Use the Devices tab to scan for nearby ANT-COM nodes, advertise this device, and establish GATT links."
            )
        }
    }
}

@Composable
private fun BannerCard(
    icon: ImageVector,
    tone: StatusTone,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    primaryActionLabel: String? = null,
    onPrimaryAction: (() -> Unit)? = null
) {
    val (accent, bg) = when (tone) {
        StatusTone.OPERATIONAL -> OperationalGreen to OperationalGreenBg
        StatusTone.INFO -> CyanAccent to CyanSurfaceTint
        StatusTone.WARNING -> StandbyAmber to StandbyAmberBg
        StatusTone.ERROR -> AlertRed to AlertRedBg
        StatusTone.NEUTRAL -> SecondarySlate to ElevatedNavy
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = DarkNavy,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(bg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(color = PureWhite)
                    )
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondarySlate
                    )
                }
            }

            if (primaryActionLabel != null && onPrimaryAction != null) {
                Button(
                    onClick = onPrimaryAction,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricBlue,
                        contentColor = PureWhite
                    )
                ) {
                    Text(
                        text = primaryActionLabel,
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
fun StageNoticeCard(
    title: String,
    message: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = DeepBlack,
        border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = CyanAccent,
                modifier = Modifier.size(18.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = PureWhite
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondarySlate
                )
            }
        }
    }
}

