package com.senmay.antcom.presentation.network

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.senmay.antcom.core.bluetooth.BleTransportStatus
import com.senmay.antcom.domain.model.BluetoothHardwareState
import com.senmay.antcom.domain.model.NetworkTelemetry
import com.senmay.antcom.domain.model.PeerDevice
import com.senmay.antcom.domain.repository.SettingsRepository
import com.senmay.antcom.domain.usecase.ClearLocalStorageUseCase
import com.senmay.antcom.domain.usecase.ObserveBleTransportStatusUseCase
import com.senmay.antcom.domain.usecase.ObserveNetworkTelemetryUseCase
import com.senmay.antcom.domain.usecase.ObservePeersUseCase
import com.senmay.antcom.domain.usecase.ObserveSystemStatusUseCase
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class NetworkUiState(
    val telemetry: NetworkTelemetry,
    val hardwareState: BluetoothHardwareState,
    val observedPeers: List<PeerDevice>,
    val transportStatus: BleTransportStatus,
    val isRelayEnabled: Boolean
)

class NetworkViewModel(
    observeSystemStatus: ObserveSystemStatusUseCase,
    observeNetworkTelemetry: ObserveNetworkTelemetryUseCase,
    observePeers: ObservePeersUseCase,
    observeBleTransportStatus: ObserveBleTransportStatusUseCase,
    private val settingsRepository: SettingsRepository,
    private val clearLocalStorage: ClearLocalStorageUseCase
) : ViewModel() {

    val uiState: StateFlow<NetworkUiState> = combine(
        observeSystemStatus(),
        observeNetworkTelemetry(),
        observePeers(),
        observeBleTransportStatus(),
        settingsRepository.settings
    ) { snapshot, telemetry, peers, transport, settings ->
        NetworkUiState(
            telemetry = telemetry,
            hardwareState = snapshot.hardwareState,
            observedPeers = peers,
            transportStatus = transport,
            isRelayEnabled = settings.relayEnabled
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = NetworkUiState(
            telemetry = observeNetworkTelemetry().value,
            hardwareState = observeSystemStatus().value.hardwareState,
            observedPeers = observePeers().value,
            transportStatus = observeBleTransportStatus().value,
            isRelayEnabled = settingsRepository.settings.value.relayEnabled
        )
    )

    fun onRelayEnabledChanged(enabled: Boolean) {
        settingsRepository.updateRelayEnabled(enabled)
    }

    fun onClearRelayQueue() {
        clearLocalStorage.clearRelayQueue()
    }
}
