package com.senmay.antcom.data.repository

import com.senmay.antcom.core.bluetooth.AntComBleConstants
import com.senmay.antcom.core.protocol.DeliveryStatus
import com.senmay.antcom.domain.model.NetworkTelemetry
import com.senmay.antcom.domain.model.PeerConnectionState
import com.senmay.antcom.domain.model.RelayEngineState
import com.senmay.antcom.domain.repository.DeviceRepository
import com.senmay.antcom.domain.repository.MessageRepository
import com.senmay.antcom.domain.repository.NetworkRepository
import com.senmay.antcom.domain.repository.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * Aggregates real local telemetry from settings, observed peers, and observed messages.
 * Multi-hop relaying is explicitly reported as inactive until Stage E.
 */
class NetworkRepositoryImpl(
    settingsRepository: SettingsRepository,
    deviceRepository: DeviceRepository,
    messageRepository: MessageRepository,
    scope: CoroutineScope
) : NetworkRepository {

    override val telemetry: StateFlow<NetworkTelemetry> = combine(
        settingsRepository.settings,
        deviceRepository.discoveredPeers,
        messageRepository.messages
    ) { settings, peers, messages ->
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
            relayEngineState = RelayEngineState.STANDBY_STAGE_E,
            multiHopAvailable = false,
            duplicateCacheSize = 0,
            defaultTtl = settings.defaultTtl,
            bleServiceUuid = AntComBleConstants.SERVICE_UUID.toString()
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
            relayEngineState = RelayEngineState.STANDBY_STAGE_E,
            multiHopAvailable = false,
            duplicateCacheSize = 0,
            defaultTtl = settingsRepository.settings.value.defaultTtl,
            bleServiceUuid = AntComBleConstants.SERVICE_UUID.toString()
        )
    )
}

