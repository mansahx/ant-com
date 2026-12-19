package com.senmay.antcom.data.repository

import com.senmay.antcom.core.common.AppResult
import com.senmay.antcom.domain.model.AppSettings
import com.senmay.antcom.domain.model.RelayEngineState
import com.senmay.antcom.domain.repository.SettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NetworkRepositoryTest {

    @Test
    fun stageAInitialTelemetryHasZeroFabricatedPeersOrMessages() {
        val testScope = TestScope(UnconfinedTestDispatcher())
        val fakeSettingsRepo = object : SettingsRepository {
            private val _settings = MutableStateFlow(
                AppSettings(
                    nodeId = "ANT-DEADBEEF",
                    nodeAlias = "Node-BEEF",
                    defaultTtl = 1,
                    preferEmergencyPriority = false,
                    applicationId = "com.senmay.antcom",
                    versionName = "0.1.0",
                    developerName = "Ibramansah",
                    minSdk = 26
                )
            )
            override val settings: StateFlow<AppSettings> = _settings
            override fun updateNodeAlias(newAlias: String) = AppResult.Success(newAlias)
            override fun updateDefaultTtl(newTtl: Int) = AppResult.Success(newTtl)
            override fun updatePreferEmergencyPriority(enabled: Boolean) = Unit
        }

        val deviceRepo = DeviceRepositoryImpl()
        val messageRepo = MessageRepositoryImpl()
        val networkRepo = NetworkRepositoryImpl(
            settingsRepository = fakeSettingsRepo,
            deviceRepository = deviceRepo,
            messageRepository = messageRepo,
            scope = testScope
        )

        val telemetry = networkRepo.telemetry.value
        assertEquals("ANT-DEADBEEF", telemetry.localNodeId)
        assertEquals(0, telemetry.discoveredPeerCount)
        assertEquals(0, telemetry.activeGattLinks)
        assertEquals(0, telemetry.queuedMessageCount)
        assertEquals(0, telemetry.acknowledgedMessageCount)
        assertEquals(RelayEngineState.STANDBY_STAGE_E, telemetry.relayEngineState)
        assertFalse(telemetry.multiHopAvailable)
    }
}

