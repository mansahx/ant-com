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
import com.senmay.antcom.core.protocol.AntComProtocolEngine
import com.senmay.antcom.data.local.LocalPreferencesDataSource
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
import com.senmay.antcom.domain.usecase.ObserveBleTransportStatusUseCase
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
 * Manual dependency injection container for ANT-COM (Stages A & B).
 * Wires real BLE scanning, advertising, GATT Server/Client, and live adapter observation.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val timeProvider: TimeProvider = SystemTimeProvider()
    private val localPreferences = LocalPreferencesDataSource(appContext)
    val blePermissionManager = BlePermissionManager(appContext)
    private val bleCapabilityInspector = BleCapabilityInspector(appContext, blePermissionManager)

    val systemStatusRepository: SystemStatusRepository = SystemStatusRepositoryImpl(
        capabilityInspector = bleCapabilityInspector,
        permissionManager = blePermissionManager,
        localPreferences = localPreferences,
        timeProvider = timeProvider
    )

    val deviceRepository: DeviceRepository = DeviceRepositoryImpl()
    val messageRepository: MessageRepository = MessageRepositoryImpl()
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

    val protocolEngine: AntComProtocolEngine = AntComProtocolEngine(
        transport = bleTransportController,
        deviceRepository = deviceRepository,
        messageRepository = messageRepository,
        settingsRepository = settingsRepository,
        timeProvider = timeProvider,
        scope = applicationScope
    )

    val networkRepository: NetworkRepository = NetworkRepositoryImpl(
        settingsRepository = settingsRepository,
        deviceRepository = deviceRepository,
        messageRepository = messageRepository,
        scope = applicationScope
    )

    val bluetoothAdapterStateReceiver = BluetoothAdapterStateReceiver { isEnabled ->
        systemStatusRepository.refresh()
        bleTransportController.onBluetoothAdapterStateChanged(isEnabled)
    }

    val observeSystemStatusUseCase = ObserveSystemStatusUseCase(systemStatusRepository)
    val refreshSystemStatusUseCase = RefreshSystemStatusUseCase(systemStatusRepository)
    val observePeersUseCase = ObservePeersUseCase(deviceRepository)
    val observeBleTransportStatusUseCase = ObserveBleTransportStatusUseCase(bleRadioRepository)
    val observeMessagesUseCase = ObserveMessagesUseCase(messageRepository)
    val observeNetworkTelemetryUseCase = ObserveNetworkTelemetryUseCase(networkRepository)
    val observeSettingsUseCase = ObserveSettingsUseCase(settingsRepository)
    val updateNodeAliasUseCase = UpdateNodeAliasUseCase(settingsRepository, systemStatusRepository)
    val sendDirectMessageUseCase = SendDirectMessageUseCase(protocolEngine)
    val retryFailedMessageUseCase = RetryFailedMessageUseCase(protocolEngine)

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
                        observeBleTransportStatus = observeBleTransportStatusUseCase
                    ) as T
                }

                modelClass.isAssignableFrom(SettingsViewModel::class.java) -> {
                    SettingsViewModel(
                        observeSystemStatus = observeSystemStatusUseCase,
                        observeSettings = observeSettingsUseCase,
                        updateNodeAlias = updateNodeAliasUseCase,
                        settingsRepository = settingsRepository,
                        refreshSystemStatus = refreshSystemStatusUseCase
                    ) as T
                }

                else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
        }
    }
}
