package com.senmay.antcom.presentation.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.senmay.antcom.core.bluetooth.AntComBleConstants
import com.senmay.antcom.core.bluetooth.BleTransportStatus
import com.senmay.antcom.domain.model.BluetoothHardwareState
import com.senmay.antcom.domain.model.PeerDevice
import com.senmay.antcom.domain.repository.BleRadioRepository
import com.senmay.antcom.domain.usecase.ObserveBleTransportStatusUseCase
import com.senmay.antcom.domain.usecase.ObserveKnownPeersUseCase
import com.senmay.antcom.domain.usecase.ObservePeersUseCase
import com.senmay.antcom.domain.usecase.ObserveSystemStatusUseCase
import com.senmay.antcom.domain.usecase.RefreshSystemStatusUseCase
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class DevicesUiState(
    val hardwareState: BluetoothHardwareState,
    val peers: List<PeerDevice>,
    val offlineKnownPeers: List<PeerDevice>,
    val transportStatus: BleTransportStatus,
    val serviceUuid: String
)

class DevicesViewModel(
    observeSystemStatus: ObserveSystemStatusUseCase,
    observePeers: ObservePeersUseCase,
    observeKnownPeers: ObserveKnownPeersUseCase,
    observeBleTransportStatus: ObserveBleTransportStatusUseCase,
    private val bleRadioRepository: BleRadioRepository,
    private val refreshSystemStatus: RefreshSystemStatusUseCase
) : ViewModel() {

    val uiState: StateFlow<DevicesUiState> = combine(
        observeSystemStatus(),
        observePeers(),
        observeKnownPeers(),
        observeBleTransportStatus()
    ) { snapshot, peers, knownPeers, transport ->
        val activeNodeIds = peers.map { it.nodeId }.toSet()
        val offlineKnown = knownPeers.filterNot { it.nodeId in activeNodeIds }
        DevicesUiState(
            hardwareState = snapshot.hardwareState,
            peers = peers,
            offlineKnownPeers = offlineKnown,
            transportStatus = transport,
            serviceUuid = AntComBleConstants.SERVICE_UUID.toString()
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DevicesUiState(
            hardwareState = observeSystemStatus().value.hardwareState,
            peers = observePeers().value,
            offlineKnownPeers = observeKnownPeers().value,
            transportStatus = observeBleTransportStatus().value,
            serviceUuid = AntComBleConstants.SERVICE_UUID.toString()
        )
    )

    fun onToggleScan() {
        refreshSystemStatus()
        if (uiState.value.transportStatus.isScanning) {
            bleRadioRepository.stopScanning()
        } else {
            bleRadioRepository.startScanning()
        }
    }

    fun onToggleAdvertise() {
        refreshSystemStatus()
        val status = uiState.value.transportStatus
        if (status.isAdvertising || status.isGattServerRunning) {
            bleRadioRepository.stopAdvertisingAndServer()
        } else {
            bleRadioRepository.startAdvertisingAndServer()
        }
    }

    fun onStopAllRadio() {
        bleRadioRepository.stopAllRadio()
    }

    fun onConnectPeer(hardwareAddress: String) {
        refreshSystemStatus()
        bleRadioRepository.connectToPeer(hardwareAddress)
    }

    fun onDisconnectPeer(hardwareAddress: String) {
        bleRadioRepository.disconnectPeer(hardwareAddress)
    }
}
