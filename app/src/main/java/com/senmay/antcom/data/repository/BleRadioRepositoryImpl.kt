package com.senmay.antcom.data.repository

import com.senmay.antcom.core.bluetooth.BleTransportController
import com.senmay.antcom.core.bluetooth.BleTransportStatus
import com.senmay.antcom.core.common.AppResult
import com.senmay.antcom.domain.repository.BleRadioRepository
import kotlinx.coroutines.flow.StateFlow

class BleRadioRepositoryImpl(
    private val bleTransportController: BleTransportController
) : BleRadioRepository {
    override val transportStatus: StateFlow<BleTransportStatus> =
        bleTransportController.transportStatus

    override fun startScanning(): AppResult<Unit> = bleTransportController.startScanning()

    override fun stopScanning() = bleTransportController.stopScanning()

    override fun startAdvertisingAndServer(): AppResult<Unit> =
        bleTransportController.startAdvertisingAndServer()

    override fun stopAdvertisingAndServer() = bleTransportController.stopAdvertisingAndServer()

    override fun connectToPeer(hardwareAddress: String): AppResult<Unit> =
        bleTransportController.connectToPeer(hardwareAddress)

    override fun disconnectPeer(hardwareAddress: String) =
        bleTransportController.disconnectPeer(hardwareAddress)

    override fun stopAllRadio() = bleTransportController.stopAll()
}

