package com.senmay.antcom.presentation.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.senmay.antcom.core.bluetooth.BleTransportStatus
import com.senmay.antcom.domain.model.NetworkTelemetry
import com.senmay.antcom.domain.model.SystemSnapshot
import com.senmay.antcom.domain.usecase.ObserveBleTransportStatusUseCase
import com.senmay.antcom.domain.usecase.ObserveNetworkTelemetryUseCase
import com.senmay.antcom.domain.usecase.ObserveSystemStatusUseCase
import com.senmay.antcom.domain.usecase.RefreshSystemStatusUseCase
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class DashboardUiState(
    val systemSnapshot: SystemSnapshot,
    val telemetry: NetworkTelemetry,
    val transportStatus: BleTransportStatus
)

class DashboardViewModel(
    observeSystemStatus: ObserveSystemStatusUseCase,
    observeNetworkTelemetry: ObserveNetworkTelemetryUseCase,
    observeBleTransportStatus: ObserveBleTransportStatusUseCase,
    private val refreshSystemStatus: RefreshSystemStatusUseCase
) : ViewModel() {

    val uiState: StateFlow<DashboardUiState> = combine(
        observeSystemStatus(),
        observeNetworkTelemetry(),
        observeBleTransportStatus()
    ) { snapshot, telemetry, transport ->
        DashboardUiState(
            systemSnapshot = snapshot,
            telemetry = telemetry,
            transportStatus = transport
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DashboardUiState(
            systemSnapshot = observeSystemStatus().value,
            telemetry = observeNetworkTelemetry().value,
            transportStatus = observeBleTransportStatus().value
        )
    )

    fun refreshDiagnostics() {
        refreshSystemStatus()
    }
}
