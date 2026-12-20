package com.senmay.antcom.core.bluetooth

import android.content.Context
import com.senmay.antcom.core.common.AppResult
import com.senmay.antcom.core.common.TimeProvider
import com.senmay.antcom.core.protocol.BleFrameReassembler
import com.senmay.antcom.core.protocol.BlePacketFramer
import com.senmay.antcom.data.local.LocalPreferencesDataSource
import com.senmay.antcom.domain.model.PeerConnectionState
import com.senmay.antcom.domain.repository.DeviceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Coordinates real BLE Scanning, Peripheral Advertising, GATT Server, GATT Client links,
 * and MTU-chunked full-duplex binary packet transport for ANT-COM Stages B & C.
 */
class AntComBleController(
    private val context: Context,
    private val advertiserManager: BleAdvertiserManager,
    private val scannerManager: BleScannerManager,
    private val gattServer: AntComGattServer,
    private val gattClient: AntComGattClient,
    private val deviceRepository: DeviceRepository,
    private val localPreferences: LocalPreferencesDataSource,
    private val timeProvider: TimeProvider,
    private val scope: CoroutineScope
) : BleTransportController {

    private val _transportStatus = MutableStateFlow(BleTransportStatus())
    override val transportStatus: StateFlow<BleTransportStatus> = _transportStatus.asStateFlow()

    private val frameReassembler = BleFrameReassembler()
    private var staleSweepJob: Job? = null

    @Volatile
    private var inboundPacketListener: ((String, ByteArray, Boolean) -> Unit)? = null

    @Volatile
    private var clientLinkReadyListener: ((String) -> Unit)? = null

    @Volatile
    private var linkClosedListener: ((String) -> Unit)? = null

    override fun setInboundPacketListener(
        listener: (deviceAddress: String, packetBytes: ByteArray, viaServer: Boolean) -> Unit
    ) {
        inboundPacketListener = listener
    }

    override fun setClientLinkReadyListener(listener: (hardwareAddress: String) -> Unit) {
        clientLinkReadyListener = listener
    }

    override fun setLinkClosedListener(listener: (hardwareAddress: String) -> Unit) {
        linkClosedListener = listener
    }

    override fun sendPacketBytes(
        hardwareAddress: String,
        packetBytes: ByteArray,
        preferredChannel: BleLinkChannel?,
        onResult: (AppResult<Unit>) -> Unit
    ) {
        val useServer = when (preferredChannel) {
            BleLinkChannel.GATT_SERVER_NOTIFY -> gattServer.hasSubscribedClient(hardwareAddress)
            BleLinkChannel.GATT_CLIENT_WRITE -> false
            null -> !gattClient.isConnected(hardwareAddress) && gattServer.hasSubscribedClient(hardwareAddress)
        }

        val useClient = when (preferredChannel) {
            BleLinkChannel.GATT_CLIENT_WRITE -> gattClient.isConnected(hardwareAddress)
            BleLinkChannel.GATT_SERVER_NOTIFY -> !useServer && gattClient.isConnected(hardwareAddress)
            null -> gattClient.isConnected(hardwareAddress)
        }

        when {
            useClient -> {
                val mtu = gattClient.negotiatedMtuFor(hardwareAddress)
                val chunks = BlePacketFramer.chunk(packetBytes, mtu)
                gattClient.enqueueWriteChunks(hardwareAddress, chunks, onResult)
            }

            useServer -> {
                val mtu = gattServer.negotiatedMtuFor(hardwareAddress)
                val chunks = BlePacketFramer.chunk(packetBytes, mtu)
                gattServer.enqueueNotificationChunks(hardwareAddress, chunks, onResult)
            }

            else -> {
                onResult(AppResult.Error("No active BLE GATT link to $hardwareAddress."))
            }
        }
    }

    override fun isLinkActive(hardwareAddress: String): Boolean =
        gattClient.isConnected(hardwareAddress) || gattServer.hasSubscribedClient(hardwareAddress)

    override fun reportProtocolEvent(eventMessage: String) {
        updateStatus { it.copy(lastEvent = eventMessage) }
    }

    private val scannerListener = object : BleScannerManager.Listener {
        override fun onPeerSighted(sighting: BleScanSighting) {
            deviceRepository.upsertScanSighting(sighting)
        }

        override fun onScanError(errorMessage: String) {
            stopStalePeerSweeper()
            updateStatus {
                it.copy(
                    isScanning = false,
                    lastError = errorMessage,
                    lastEvent = null
                )
            }
        }

        override fun onScanStopped() {
            stopStalePeerSweeper()
            updateStatus {
                it.copy(
                    isScanning = false,
                    lastEvent = "BLE peer scanning stopped."
                )
            }
        }
    }

    private val advertiserListener = object : BleAdvertiserManager.Listener {
        override fun onAdvertisingStarted() {
            updateStatus {
                it.copy(
                    isAdvertising = true,
                    lastError = null,
                    lastEvent = "Advertising ANT-COM Service UUID & local Node ID."
                )
            }
        }

        override fun onAdvertisingStopped() {
            updateStatus {
                it.copy(
                    isAdvertising = false,
                    lastEvent = "BLE advertising stopped."
                )
            }
        }

        override fun onAdvertisingError(errorMessage: String) {
            updateStatus {
                it.copy(
                    isAdvertising = false,
                    lastError = errorMessage
                )
            }
        }
    }

    private val gattServerListener = object : AntComGattServer.Listener {
        override fun onGattServerStarted() {
            updateStatus {
                it.copy(
                    isGattServerRunning = true,
                    lastError = null,
                    lastEvent = "ANT-COM GATT Server registered (Metadata/RX/TX)."
                )
            }
        }

        override fun onGattServerStopped() {
            updateStatus {
                it.copy(
                    isGattServerRunning = false,
                    serverSubscribedClientCount = 0
                )
            }
        }

        override fun onGattServerError(errorMessage: String) {
            updateStatus {
                it.copy(
                    isGattServerRunning = false,
                    lastError = errorMessage
                )
            }
        }

        override fun onSubscribedClientCountChanged(count: Int) {
            updateStatus {
                it.copy(serverSubscribedClientCount = count)
            }
        }

        override fun onClientDisconnected(deviceAddress: String) {
            frameReassembler.clearForDevice(deviceAddress)
            if (!gattClient.isConnected(deviceAddress)) {
                deviceRepository.updateConnectionState(
                    hardwareAddress = deviceAddress,
                    state = PeerConnectionState.DISCONNECTED
                )
                linkClosedListener?.invoke(deviceAddress)
            }
        }

        override fun onInboundChunkReceived(deviceAddress: String, chunkBytes: ByteArray) {
            val assembled = frameReassembler.onChunkReceived(
                deviceAddress = deviceAddress,
                chunkFrame = chunkBytes,
                nowEpochMs = timeProvider.nowEpochMs()
            ) ?: return
            inboundPacketListener?.invoke(deviceAddress, assembled, true)
        }
    }

    private val gattClientListener = object : AntComGattClient.Listener {
        override fun onConnectionStateChanged(
            hardwareAddress: String,
            state: PeerConnectionState,
            negotiatedMtu: Int?,
            errorMessage: String?
        ) {
            if (state == PeerConnectionState.DISCONNECTED || state == PeerConnectionState.ERROR) {
                frameReassembler.clearForDevice(hardwareAddress)
                if (!gattServer.hasSubscribedClient(hardwareAddress)) {
                    linkClosedListener?.invoke(hardwareAddress)
                }
            }
            deviceRepository.updateConnectionState(
                hardwareAddress = hardwareAddress,
                state = state,
                negotiatedMtu = negotiatedMtu,
                errorMessage = errorMessage
            )
            updateStatus {
                it.copy(
                    lastError = if (state == PeerConnectionState.ERROR) errorMessage else it.lastError,
                    lastEvent = when (state) {
                        PeerConnectionState.CONNECTING -> "Opening GATT link to $hardwareAddress…"
                        PeerConnectionState.CONNECTED -> "GATT link verified to $hardwareAddress (MTU ${negotiatedMtu ?: AntComBleConstants.DEFAULT_MTU_BYTES}B)."
                        PeerConnectionState.DISCONNECTED -> "Disconnected from $hardwareAddress."
                        PeerConnectionState.ERROR -> null
                        PeerConnectionState.DISCOVERED -> it.lastEvent
                    }
                )
            }
            if (state == PeerConnectionState.CONNECTED) {
                clientLinkReadyListener?.invoke(hardwareAddress)
            }
        }

        override fun onPeerMetadataVerified(
            hardwareAddress: String,
            metadata: GattNodeMetadata
        ) {
            deviceRepository.applyVerifiedMetadata(
                hardwareAddress = hardwareAddress,
                metadata = metadata,
                updatedAtEpochMs = timeProvider.nowEpochMs()
            )
        }

        override fun onNotificationChunkReceived(hardwareAddress: String, chunkBytes: ByteArray) {
            val assembled = frameReassembler.onChunkReceived(
                deviceAddress = hardwareAddress,
                chunkFrame = chunkBytes,
                nowEpochMs = timeProvider.nowEpochMs()
            ) ?: return
            inboundPacketListener?.invoke(hardwareAddress, assembled, false)
        }

        override fun onActiveLinkCountChanged(activeCount: Int) {
            updateStatus {
                it.copy(activeClientLinkCount = activeCount)
            }
        }
    }

    override fun startScanning(): AppResult<Unit> {
        val result = scannerManager.startScanning(scannerListener)
        when (result) {
            is AppResult.Success -> {
                startStalePeerSweeper()
                updateStatus {
                    it.copy(
                        isScanning = true,
                        lastError = null,
                        lastEvent = "Scanning for nearby ANT-COM BLE nodes…"
                    )
                }
            }

            is AppResult.Error -> {
                updateStatus { it.copy(lastError = result.message) }
            }
        }
        return result
    }

    override fun stopScanning() {
        scannerManager.stopScanning(scannerListener)
    }

    override fun startAdvertisingAndServer(): AppResult<Unit> {
        val serverResult = gattServer.start(gattServerListener)
        if (serverResult is AppResult.Error) {
            updateStatus { it.copy(lastError = serverResult.message) }
            return serverResult
        }

        val config = localPreferences.loadOrInitializeConfig()
        val advResult = advertiserManager.startAdvertising(
            nodeId = config.nodeId,
            alias = config.nodeAlias,
            listener = advertiserListener
        )
        if (advResult is AppResult.Error) {
            gattServer.stop()
            updateStatus { it.copy(lastError = advResult.message) }
            return advResult
        }

        updateStatus {
            it.copy(
                lastError = null,
                lastEvent = "Starting GATT Server and BLE peripheral advertising (${config.nodeId})…"
            )
        }
        return AppResult.Success(Unit)
    }

    override fun stopAdvertisingAndServer() {
        advertiserManager.stopAdvertising(advertiserListener)
        gattServer.stop()
    }

    override fun connectToPeer(hardwareAddress: String): AppResult<Unit> {
        val result = gattClient.connect(hardwareAddress, gattClientListener)
        if (result is AppResult.Error) {
            updateStatus { it.copy(lastError = result.message) }
        }
        return result
    }

    override fun disconnectPeer(hardwareAddress: String) {
        gattClient.disconnect(hardwareAddress, gattClientListener)
    }

    override fun disconnectAll() {
        gattClient.disconnectAll(gattClientListener)
    }

    override fun stopAll() {
        stopStalePeerSweeper()
        frameReassembler.clearAll()
        scannerManager.stopScanning(null)
        advertiserManager.stopAdvertising(null)
        gattServer.stop()
        gattClient.disconnectAll(null)
        deviceRepository.markAllDisconnected()
        _transportStatus.value = BleTransportStatus(
            radioState = BleRadioState.IDLE,
            lastEvent = "All BLE radio services stopped."
        )
        AntComBleForegroundService.stop(context)
    }

    override fun onBluetoothAdapterStateChanged(isEnabled: Boolean) {
        if (!isEnabled) {
            stopStalePeerSweeper()
            frameReassembler.clearAll()
            scannerManager.stopScanning(null)
            advertiserManager.stopAdvertising(null)
            gattServer.stop()
            gattClient.disconnectAll(null)
            deviceRepository.markAllDisconnected()
            _transportStatus.value = BleTransportStatus(
                radioState = BleRadioState.IDLE,
                lastError = "Bluetooth adapter turned off; active BLE sessions stopped."
            )
            AntComBleForegroundService.stop(context)
        } else {
            updateStatus {
                it.copy(
                    lastError = null,
                    lastEvent = "Bluetooth adapter enabled and ready."
                )
            }
        }
    }

    private fun startStalePeerSweeper() {
        staleSweepJob?.cancel()
        staleSweepJob = scope.launch {
            while (isActive) {
                delay(AntComBleConstants.PEER_SWEEP_INTERVAL_MS)
                deviceRepository.pruneStalePeers(
                    nowEpochMs = timeProvider.nowEpochMs(),
                    staleThresholdMs = AntComBleConstants.PEER_STALE_TIMEOUT_MS
                )
            }
        }
    }

    private fun stopStalePeerSweeper() {
        staleSweepJob?.cancel()
        staleSweepJob = null
    }

    private fun updateStatus(transform: (BleTransportStatus) -> BleTransportStatus) {
        var wasActive = false
        var nowActive = false
        _transportStatus.update { previous ->
            wasActive = previous.isAnyRadioActive
            val updated = transform(previous)
            val computedState = when {
                updated.isScanning && (updated.isAdvertising || updated.isGattServerRunning) ->
                    BleRadioState.ACTIVE_DUAL_ROLE
                updated.isScanning -> BleRadioState.SCANNING
                updated.isAdvertising || updated.isGattServerRunning -> BleRadioState.ADVERTISING
                updated.lastError != null && !updated.isAnyRadioActive -> BleRadioState.ERROR
                else -> BleRadioState.IDLE
            }
            val finalStatus = updated.copy(radioState = computedState)
            nowActive = finalStatus.isAnyRadioActive
            finalStatus
        }

        if (!wasActive && nowActive) {
            AntComBleForegroundService.start(context)
        } else if (wasActive && !nowActive) {
            AntComBleForegroundService.stop(context)
        }
    }
}
