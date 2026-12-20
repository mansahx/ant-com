package com.senmay.antcom.data.repository

import com.senmay.antcom.core.bluetooth.AntComBleConstants
import com.senmay.antcom.core.protocol.DeliveryStatus
import com.senmay.antcom.core.relay.RelayMetricsSnapshot
import com.senmay.antcom.domain.model.NetworkTelemetry
import com.senmay.antcom.domain.model.PeerConnectionState
import com.senmay.antcom.domain.model.RelayEngineState
import com.senmay.antcom.domain.repository.DeviceRepository
import com.senmay.antcom.domain.repository.MessageRepository
import com.senmay.antcom.domain.repository.NetworkRepository
import com.senmay.antcom.domain.repository.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

/**
 * Aggregates real local telemetry from settings, observed peers, Room messages,
 * duplicate cache size, and live Stage E Relay Foundation counters.
 *
 * Note: `multiHopAvailable` remains `false` until validated empirically on 3+ physical devices,
 * while `relayEngineState` accurately reports `EXPERIMENTAL_ACTIVE` or `DISABLED`.
 */
class NetworkRepositoryImpl(
    settingsRepository: SettingsRepository,
    deviceRepository: DeviceRepository,
    messageRepository: MessageRepository,
    scope: CoroutineScope,
    seenPacketCountFlow: Flow<Int> = flowOf(0),
    relayMetricsFlow: Flow<RelayMetricsSnapshot>? = null
) : NetworkRepository {

    private val effectiveRelayMetrics: Flow<RelayMetricsSnapshot> =
        relayMetricsFlow ?: flowOf(RelayMetricsSnapshot(isRelayEnabled = false))

    override val telemetry: StateFlow<NetworkTelemetry> = combine(
        settingsRepository.settings,
        deviceRepository.discoveredPeers,
        messageRepository.messages,
        seenPacketCountFlow,
        effectiveRelayMetrics
    ) { settings, peers, messages, seenCount, relayMetrics ->
        val relayState = when {
            relayMetricsFlow == null -> RelayEngineState.STANDBY_STAGE_E
            relayMetrics.isRelayEnabled -> RelayEngineState.EXPERIMENTAL_ACTIVE
            else -> RelayEngineState.DISABLED
        }
        NetworkTelemetry(
            localNodeId = settings.nodeId,
            localAlias = settings.nodeAlias,
            discoveredPeerCount = peers.size,
            activeGattLinks = peers.count { it.connectionState == PeerConnectionState.CONNECTED },
            queuedMessageCount = messages.count {
                it.deliveryStatus == DeliveryStatus.QUEUED ||
                    it.deliveryStatus == DeliveryStatus.TRANSMITTING ||
                    it.deliveryStatus == DeliveryStatus.SENT_UNACKED
            },
            acknowledgedMessageCount = messages.count {
                it.deliveryStatus == DeliveryStatus.ACKNOWLEDGED
            },
            relayEngineState = relayState,
            multiHopAvailable = false,
            duplicateCacheSize = seenCount,
            defaultTtl = settings.defaultTtl,
            bleServiceUuid = AntComBleConstants.SERVICE_UUID.toString(),
            relayQueueCount = relayMetrics.queuedRelayCount,
            relayedHopsCount = relayMetrics.forwardedHopCount,
            droppedDuplicateCount = relayMetrics.droppedDuplicateCount,
            droppedExpiredTtlCount = relayMetrics.droppedExpiredTtlCount
        )
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = NetworkTelemetry(
            localNodeId = settingsRepository.settings.value.nodeId,
            localAlias = settingsRepository.settings.value.nodeAlias,
            discoveredPeerCount = 0,
            activeGattLinks = 0,
            queuedMessageCount = 0,
            acknowledgedMessageCount = 0,
            relayEngineState = if (relayMetricsFlow == null) {
                RelayEngineState.STANDBY_STAGE_E
            } else if (settingsRepository.settings.value.relayEnabled) {
                RelayEngineState.EXPERIMENTAL_ACTIVE
            } else {
                RelayEngineState.DISABLED
            },
            multiHopAvailable = false,
            duplicateCacheSize = 0,
            defaultTtl = settingsRepository.settings.value.defaultTtl,
            bleServiceUuid = AntComBleConstants.SERVICE_UUID.toString()
        )
    )
}
