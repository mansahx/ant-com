package com.senmay.antcom.presentation.network

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.senmay.antcom.core.bluetooth.BleTransportStatus
import com.senmay.antcom.domain.model.BluetoothHardwareState
import com.senmay.antcom.domain.model.NetworkTelemetry
import com.senmay.antcom.domain.model.PeerDevice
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
    val transportStatus: BleTransportStatus
)

class NetworkViewModel(
    observeSystemStatus: ObserveSystemStatusUseCase,
    observeNetworkTelemetry: ObserveNetworkTelemetryUseCase,
    observePeers: ObservePeersUseCase,
    observeBleTransportStatus: ObserveBleTransportStatusUseCase
) : ViewModel() {

    val uiState: StateFlow<NetworkUiState> = combine(
        observeSystemStatus(),
        observeNetworkTelemetry(),
        observePeers(),
        observeBleTransportStatus()
    ) { snapshot, telemetry, peers, transport ->
        NetworkUiState(
            telemetry = telemetry,
            hardwareState = snapshot.hardwareState,
            observedPeers = peers,
            transportStatus = transport
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = NetworkUiState(
            telemetry = observeNetworkTelemetry().value,
            hardwareState = observeSystemStatus().value.hardwareState,
            observedPeers = observePeers().value,
            transportStatus = observeBleTransportStatus().value
        )
    )
}
