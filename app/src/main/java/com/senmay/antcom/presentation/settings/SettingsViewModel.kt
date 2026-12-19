package com.senmay.antcom.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.senmay.antcom.core.common.AppResult
import com.senmay.antcom.core.protocol.ProtocolConstants
import com.senmay.antcom.domain.model.AppSettings
import com.senmay.antcom.domain.model.BluetoothHardwareState
import com.senmay.antcom.domain.repository.SettingsRepository
import com.senmay.antcom.domain.usecase.ObserveSettingsUseCase
import com.senmay.antcom.domain.usecase.ObserveSystemStatusUseCase
import com.senmay.antcom.domain.usecase.RefreshSystemStatusUseCase
import com.senmay.antcom.domain.usecase.UpdateNodeAliasUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class SettingsUiState(
    val settings: AppSettings,
    val hardwareState: BluetoothHardwareState,
    val aliasInput: String,
    val feedbackMessage: String?,
    val isFeedbackError: Boolean
)

class SettingsViewModel(
    observeSystemStatus: ObserveSystemStatusUseCase,
    observeSettings: ObserveSettingsUseCase,
    private val updateNodeAlias: UpdateNodeAliasUseCase,
    private val settingsRepository: SettingsRepository,
    private val refreshSystemStatus: RefreshSystemStatusUseCase
) : ViewModel() {

    private val aliasInput = MutableStateFlow(observeSettings().value.nodeAlias)
    private val feedbackState = MutableStateFlow<Pair<String?, Boolean>>(null to false)

    val uiState: StateFlow<SettingsUiState> = combine(
        observeSettings(),
        observeSystemStatus(),
        aliasInput,
        feedbackState
    ) { settings, snapshot, alias, feedback ->
        SettingsUiState(
            settings = settings,
            hardwareState = snapshot.hardwareState,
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

    fun refreshDiagnostics() {
        refreshSystemStatus()
    }
}

