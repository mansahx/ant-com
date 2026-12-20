package com.senmay.antcom.di

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.senmay.antcom.BuildConfig
import com.senmay.antcom.core.bluetooth.AntComBleController
import com.senmay.antcom.core.bluetooth.AntComGattClient
import com.senmay.antcom.core.bluetooth.AntComGattServer
import com.senmay.antcom.core.bluetooth.BleAdvertiserManager
import com.senmay.antcom.core.bluetooth.BleCapabilityInspector
import com.senmay.antcom.core.bluetooth.BleNodeMetadataCodec
import com.senmay.antcom.core.bluetooth.BlePermissionManager
import com.senmay.antcom.core.bluetooth.BleScannerManager
import com.senmay.antcom.core.bluetooth.BleTransportController
import com.senmay.antcom.core.bluetooth.BluetoothAdapterStateReceiver
import com.senmay.antcom.core.common.SystemTimeProvider
import com.senmay.antcom.core.common.TimeProvider
import com.senmay.antcom.core.database.AntComDatabase
import com.senmay.antcom.core.protocol.AntComProtocolEngine
import com.senmay.antcom.core.relay.RelayEngine
import com.senmay.antcom.data.local.LocalPreferencesDataSource
import com.senmay.antcom.data.local.RoomMessageLocalDataSource
import com.senmay.antcom.data.local.RoomPeerLocalDataSource
import com.senmay.antcom.data.local.RoomRelayLocalDataSource
import com.senmay.antcom.data.local.RoomSeenPacketLocalDataSource
import com.senmay.antcom.data.repository.BleRadioRepositoryImpl
import com.senmay.antcom.data.repository.DeviceRepositoryImpl
import com.senmay.antcom.data.repository.MessageRepositoryImpl
import com.senmay.antcom.data.repository.NetworkRepositoryImpl
import com.senmay.antcom.data.repository.SettingsRepositoryImpl
import com.senmay.antcom.data.repository.SystemStatusRepositoryImpl
import com.senmay.antcom.domain.repository.BleRadioRepository
import com.senmay.antcom.domain.repository.DeviceRepository
import com.senmay.antcom.domain.repository.MessageRepository
import com.senmay.antcom.domain.repository.NetworkRepository
import com.senmay.antcom.domain.repository.SettingsRepository
import com.senmay.antcom.domain.repository.SystemStatusRepository
import com.senmay.antcom.domain.usecase.ClearLocalStorageUseCase
import com.senmay.antcom.domain.usecase.ObserveBleTransportStatusUseCase
import com.senmay.antcom.domain.usecase.ObserveKnownPeersUseCase
import com.senmay.antcom.domain.usecase.ObserveMessagesUseCase
import com.senmay.antcom.domain.usecase.ObserveNetworkTelemetryUseCase
import com.senmay.antcom.domain.usecase.ObservePeersUseCase
import com.senmay.antcom.domain.usecase.ObserveSettingsUseCase
import com.senmay.antcom.domain.usecase.ObserveSystemStatusUseCase
import com.senmay.antcom.domain.usecase.RefreshSystemStatusUseCase
import com.senmay.antcom.domain.usecase.RetryFailedMessageUseCase
import com.senmay.antcom.domain.usecase.SendDirectMessageUseCase
import com.senmay.antcom.domain.usecase.UpdateNodeAliasUseCase
import com.senmay.antcom.presentation.dashboard.DashboardViewModel
import com.senmay.antcom.presentation.devices.DevicesViewModel
import com.senmay.antcom.presentation.messages.MessagesViewModel
import com.senmay.antcom.presentation.network.NetworkViewModel
import com.senmay.antcom.presentation.settings.SettingsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Manual dependency injection container for ANT-COM (Stages A–D).
 * Wires Room Database persistence, real BLE transport, and explicit ACK protocol engine.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val timeProvider: TimeProvider = SystemTimeProvider()
    private val localPreferences = LocalPreferencesDataSource(appContext)
    val database: AntComDatabase = AntComDatabase.getInstance(appContext)

    private val peerLocalDataSource = RoomPeerLocalDataSource(database.peerDao())
    private val messageLocalDataSource = RoomMessageLocalDataSource(database.messageDao())
    private val seenPacketLocalDataSource = RoomSeenPacketLocalDataSource(database.seenPacketDao())
    private val relayLocalDataSource = RoomRelayLocalDataSource(database.relayPacketDao())

    val blePermissionManager = BlePermissionManager(appContext)
    private val bleCapabilityInspector = BleCapabilityInspector(appContext, blePermissionManager)

    val systemStatusRepository: SystemStatusRepository = SystemStatusRepositoryImpl(
        capabilityInspector = bleCapabilityInspector,
        permissionManager = blePermissionManager,
        localPreferences = localPreferences,
        timeProvider = timeProvider
    )

    val deviceRepository: DeviceRepository = DeviceRepositoryImpl(
        localDataSource = peerLocalDataSource,
        ioScope = applicationScope
    )
    val messageRepository: MessageRepository = MessageRepositoryImpl(
        localDataSource = messageLocalDataSource,
        ioScope = applicationScope
    )
    val settingsRepository: SettingsRepository = SettingsRepositoryImpl(localPreferences)

    private val bleAdvertiserManager = BleAdvertiserManager(appContext, blePermissionManager)
    private val bleScannerManager = BleScannerManager(appContext, blePermissionManager, timeProvider)
    private val antComGattServer = AntComGattServer(
        context = appContext,
        permissionManager = blePermissionManager,
        metadataBytesProvider = {
            val config = localPreferences.loadOrInitializeConfig()
            BleNodeMetadataCodec.encode(
                nodeId = config.nodeId,
                alias = config.nodeAlias,
                appVersion = BuildConfig.VERSION_NAME
            )
        }
    )
    private val antComGattClient = AntComGattClient(appContext, blePermissionManager)

    val bleTransportController: BleTransportController = AntComBleController(
        context = appContext,
        advertiserManager = bleAdvertiserManager,
        scannerManager = bleScannerManager,
        gattServer = antComGattServer,
        gattClient = antComGattClient,
        deviceRepository = deviceRepository,
        localPreferences = localPreferences,
        timeProvider = timeProvider,
        scope = applicationScope
    )

    val bleRadioRepository: BleRadioRepository = BleRadioRepositoryImpl(bleTransportController)

    val relayEngine: RelayEngine = RelayEngine(
        timeProvider = timeProvider,
        scope = applicationScope,
        seenPacketLocalDataSource = seenPacketLocalDataSource,
        relayLocalDataSource = relayLocalDataSource
    )

    val protocolEngine: AntComProtocolEngine = AntComProtocolEngine(
        transport = bleTransportController,
        deviceRepository = deviceRepository,
        messageRepository = messageRepository,
        settingsRepository = settingsRepository,
        timeProvider = timeProvider,
        scope = applicationScope,
        relayEngine = relayEngine
    )

    val networkRepository: NetworkRepository = NetworkRepositoryImpl(
        settingsRepository = settingsRepository,
        deviceRepository = deviceRepository,
        messageRepository = messageRepository,
        scope = applicationScope,
        seenPacketCountFlow = seenPacketLocalDataSource.observeCount(),
        relayMetricsFlow = relayEngine.metrics
    )

    val bluetoothAdapterStateReceiver = BluetoothAdapterStateReceiver { isEnabled ->
        systemStatusRepository.refresh()
        bleTransportController.onBluetoothAdapterStateChanged(isEnabled)
    }

    val observeSystemStatusUseCase = ObserveSystemStatusUseCase(systemStatusRepository)
    val refreshSystemStatusUseCase = RefreshSystemStatusUseCase(systemStatusRepository)
    val observePeersUseCase = ObservePeersUseCase(deviceRepository)
    val observeKnownPeersUseCase = ObserveKnownPeersUseCase(deviceRepository)
    val observeBleTransportStatusUseCase = ObserveBleTransportStatusUseCase(bleRadioRepository)
    val observeMessagesUseCase = ObserveMessagesUseCase(messageRepository)
    val observeNetworkTelemetryUseCase = ObserveNetworkTelemetryUseCase(networkRepository)
    val observeSettingsUseCase = ObserveSettingsUseCase(settingsRepository)
    val updateNodeAliasUseCase = UpdateNodeAliasUseCase(settingsRepository, systemStatusRepository)
    val sendDirectMessageUseCase = SendDirectMessageUseCase(protocolEngine)
    val retryFailedMessageUseCase = RetryFailedMessageUseCase(protocolEngine)
    val clearLocalStorageUseCase = ClearLocalStorageUseCase(
        messageRepository = messageRepository,
        deviceRepository = deviceRepository,
        clearRelayQueueAction = { relayEngine.clearRelayQueue() }
    )

    val viewModelFactory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return when {
                modelClass.isAssignableFrom(DashboardViewModel::class.java) -> {
                    DashboardViewModel(
                        observeSystemStatus = observeSystemStatusUseCase,
                        observeNetworkTelemetry = observeNetworkTelemetryUseCase,
                        observeBleTransportStatus = observeBleTransportStatusUseCase,
                        refreshSystemStatus = refreshSystemStatusUseCase
                    ) as T
                }

                modelClass.isAssignableFrom(DevicesViewModel::class.java) -> {
                    DevicesViewModel(
                        observeSystemStatus = observeSystemStatusUseCase,
                        observePeers = observePeersUseCase,
                        observeKnownPeers = observeKnownPeersUseCase,
                        observeBleTransportStatus = observeBleTransportStatusUseCase,
                        bleRadioRepository = bleRadioRepository,
                        refreshSystemStatus = refreshSystemStatusUseCase
                    ) as T
                }

                modelClass.isAssignableFrom(MessagesViewModel::class.java) -> {
                    MessagesViewModel(
                        observeSystemStatus = observeSystemStatusUseCase,
                        observeMessages = observeMessagesUseCase,
                        observePeers = observePeersUseCase,
                        observeKnownPeers = observeKnownPeersUseCase,
                        observeSettings = observeSettingsUseCase,
                        sendDirectMessage = sendDirectMessageUseCase,
                        retryFailedMessage = retryFailedMessageUseCase
                    ) as T
                }

                modelClass.isAssignableFrom(NetworkViewModel::class.java) -> {
                    NetworkViewModel(
                        observeSystemStatus = observeSystemStatusUseCase,
                        observeNetworkTelemetry = observeNetworkTelemetryUseCase,
                        observePeers = observePeersUseCase,
                        observeBleTransportStatus = observeBleTransportStatusUseCase,
                        settingsRepository = settingsRepository,
                        clearLocalStorage = clearLocalStorageUseCase
                    ) as T
                }

                modelClass.isAssignableFrom(SettingsViewModel::class.java) -> {
                    SettingsViewModel(
                        observeSystemStatus = observeSystemStatusUseCase,
                        observeSettings = observeSettingsUseCase,
                        observeKnownPeers = observeKnownPeersUseCase,
                        observeMessages = observeMessagesUseCase,
                        updateNodeAlias = updateNodeAliasUseCase,
                        settingsRepository = settingsRepository,
                        clearLocalStorage = clearLocalStorageUseCase,
                        refreshSystemStatus = refreshSystemStatusUseCase
                    ) as T
                }

                else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
        }
    }
}
