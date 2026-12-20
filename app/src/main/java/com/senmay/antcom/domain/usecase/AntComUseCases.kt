package com.senmay.antcom.domain.usecase

import com.senmay.antcom.core.bluetooth.BleTransportStatus
import com.senmay.antcom.core.common.AppResult
import com.senmay.antcom.core.protocol.AntComProtocolEngine
import com.senmay.antcom.core.protocol.MessagePriority
import com.senmay.antcom.core.protocol.MessageType
import com.senmay.antcom.domain.model.AntMessage
import com.senmay.antcom.domain.model.AppSettings
import com.senmay.antcom.domain.model.NetworkTelemetry
import com.senmay.antcom.domain.model.PeerDevice
import com.senmay.antcom.domain.model.SystemSnapshot
import com.senmay.antcom.domain.repository.BleRadioRepository
import com.senmay.antcom.domain.repository.DeviceRepository
import com.senmay.antcom.domain.repository.MessageRepository
import com.senmay.antcom.domain.repository.NetworkRepository
import com.senmay.antcom.domain.repository.SettingsRepository
import com.senmay.antcom.domain.repository.SystemStatusRepository
import kotlinx.coroutines.flow.StateFlow

class ObserveSystemStatusUseCase(
    private val repository: SystemStatusRepository
) {
    operator fun invoke(): StateFlow<SystemSnapshot> = repository.systemSnapshot
}

class RefreshSystemStatusUseCase(
    private val repository: SystemStatusRepository
) {
    operator fun invoke() = repository.refresh()
}

class ObservePeersUseCase(
    private val repository: DeviceRepository
) {
    operator fun invoke(): StateFlow<List<PeerDevice>> = repository.discoveredPeers
}

class ObserveKnownPeersUseCase(
    private val repository: DeviceRepository
) {
    operator fun invoke(): StateFlow<List<PeerDevice>> = repository.knownPeers
}

class ObserveBleTransportStatusUseCase(
    private val repository: BleRadioRepository
) {
    operator fun invoke(): StateFlow<BleTransportStatus> = repository.transportStatus
}

class ObserveMessagesUseCase(
    private val repository: MessageRepository
) {
    operator fun invoke(): StateFlow<List<AntMessage>> = repository.messages
}

class ObserveNetworkTelemetryUseCase(
    private val repository: NetworkRepository
) {
    operator fun invoke(): StateFlow<NetworkTelemetry> = repository.telemetry
}

class ObserveSettingsUseCase(
    private val repository: SettingsRepository
) {
    operator fun invoke(): StateFlow<AppSettings> = repository.settings
}

class UpdateNodeAliasUseCase(
    private val repository: SettingsRepository,
    private val systemStatusRepository: SystemStatusRepository
) {
    operator fun invoke(alias: String): AppResult<String> {
        val result = repository.updateNodeAlias(alias)
        if (result is AppResult.Success) {
            systemStatusRepository.refresh()
        }
        return result
    }
}

class SendDirectMessageUseCase(
    private val protocolEngine: AntComProtocolEngine
) {
    operator fun invoke(
        destinationNodeId: String,
        payload: String,
        messageType: MessageType,
        priority: MessagePriority,
        queueIfOffline: Boolean = true
    ): AppResult<AntMessage> = protocolEngine.sendDirectMessage(
        destinationNodeId = destinationNodeId,
        textPayload = payload,
        messageType = messageType,
        priority = priority,
        queueIfOffline = queueIfOffline
    )
}

class RetryFailedMessageUseCase(
    private val protocolEngine: AntComProtocolEngine
) {
    operator fun invoke(messageId: String): AppResult<Unit> =
        protocolEngine.retryFailedMessage(messageId)
}

class ClearLocalStorageUseCase(
    private val messageRepository: MessageRepository,
    private val deviceRepository: DeviceRepository,
    private val clearRelayQueueAction: () -> Unit = {}
) {
    fun clearMessages() = messageRepository.clearAllMessages()
    fun clearKnownPeers() = deviceRepository.clearKnownPeers()
    fun clearRelayQueue() = clearRelayQueueAction()
}
