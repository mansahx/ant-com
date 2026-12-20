package com.senmay.antcom.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.senmay.antcom.core.common.AppResult
import com.senmay.antcom.core.protocol.DeliveryStatus
import com.senmay.antcom.core.protocol.ProtocolConstants
import com.senmay.antcom.domain.model.AppSettings
import com.senmay.antcom.domain.model.BluetoothHardwareState
import com.senmay.antcom.domain.repository.SettingsRepository
import com.senmay.antcom.domain.usecase.ClearLocalStorageUseCase
import com.senmay.antcom.domain.usecase.ObserveKnownPeersUseCase
import com.senmay.antcom.domain.usecase.ObserveMessagesUseCase
import com.senmay.antcom.domain.usecase.ObserveSettingsUseCase
import com.senmay.antcom.domain.usecase.ObserveSystemStatusUseCase
import com.senmay.antcom.domain.usecase.RefreshSystemStatusUseCase
import com.senmay.antcom.domain.usecase.UpdateNodeAliasUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class StorageStats(
    val persistedPeerCount: Int = 0,
    val persistedMessageCount: Int = 0,
    val pendingOutboxCount: Int = 0
)

data class SettingsUiState(
    val settings: AppSettings,
    val hardwareState: BluetoothHardwareState,
    val storageStats: StorageStats,
    val aliasInput: String,
    val feedbackMessage: String?,
    val isFeedbackError: Boolean
)

class SettingsViewModel(
    observeSystemStatus: ObserveSystemStatusUseCase,
    observeSettings: ObserveSettingsUseCase,
    observeKnownPeers: ObserveKnownPeersUseCase,
    observeMessages: ObserveMessagesUseCase,
    private val updateNodeAlias: UpdateNodeAliasUseCase,
    private val settingsRepository: SettingsRepository,
    private val clearLocalStorage: ClearLocalStorageUseCase,
    private val refreshSystemStatus: RefreshSystemStatusUseCase
) : ViewModel() {

    private val aliasInput = MutableStateFlow(observeSettings().value.nodeAlias)
    private val feedbackState = MutableStateFlow<Pair<String?, Boolean>>(null to false)

    private val storageStatsFlow = combine(
        observeKnownPeers(),
        observeMessages()
    ) { peers, messages ->
        StorageStats(
            persistedPeerCount = peers.size,
            persistedMessageCount = messages.size,
            pendingOutboxCount = messages.count {
                it.deliveryStatus == DeliveryStatus.QUEUED ||
                    it.deliveryStatus == DeliveryStatus.TRANSMITTING ||
                    it.deliveryStatus == DeliveryStatus.SENT_UNACKED
            }
        )
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        observeSettings(),
        observeSystemStatus(),
        storageStatsFlow,
        aliasInput,
        feedbackState
    ) { settings, snapshot, stats, alias, feedback ->
        SettingsUiState(
            settings = settings,
            hardwareState = snapshot.hardwareState,
            storageStats = stats,
            aliasInput = alias,
            feedbackMessage = feedback.first,
            isFeedbackError = feedback.second
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(
            settings = observeSettings().value,
            hardwareState = observeSystemStatus().value.hardwareState,
            storageStats = StorageStats(),
            aliasInput = observeSettings().value.nodeAlias,
            feedbackMessage = null,
            isFeedbackError = false
        )
    )

    fun onAliasInputChanged(value: String) {
        aliasInput.value = value
        if (feedbackState.value.first != null) {
            feedbackState.value = null to false
        }
    }

    fun onSaveAlias() {
        when (val result = updateNodeAlias(aliasInput.value)) {
            is AppResult.Success -> {
                aliasInput.value = result.data
                feedbackState.value = "Node alias saved locally as \"${result.data}\"." to false
            }

            is AppResult.Error -> {
                feedbackState.value = result.message to true
            }
        }
    }

    fun onIncrementTtl() {
        val current = uiState.value.settings.defaultTtl
        if (current < ProtocolConstants.MAX_TTL) {
            settingsRepository.updateDefaultTtl(current + 1)
        }
    }

    fun onDecrementTtl() {
        val current = uiState.value.settings.defaultTtl
        if (current > ProtocolConstants.MIN_TTL) {
            settingsRepository.updateDefaultTtl(current - 1)
        }
    }

    fun onEmergencyPriorityToggled(enabled: Boolean) {
        settingsRepository.updatePreferEmergencyPriority(enabled)
    }

    fun onRelayEnabledToggled(enabled: Boolean) {
        settingsRepository.updateRelayEnabled(enabled)
    }

    fun onClearMessages() {
        clearLocalStorage.clearMessages()
        feedbackState.value = "Room message ledger cleared." to false
    }

    fun onClearKnownPeers() {
        clearLocalStorage.clearKnownPeers()
        feedbackState.value = "Room peer registry cleared." to false
    }

    fun refreshDiagnostics() {
        refreshSystemStatus()
    }
}
