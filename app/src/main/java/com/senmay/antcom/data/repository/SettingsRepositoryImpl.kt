package com.senmay.antcom.data.repository

import com.senmay.antcom.BuildConfig
import com.senmay.antcom.core.common.AppResult
import com.senmay.antcom.core.protocol.ProtocolConstants
import com.senmay.antcom.data.local.LocalPreferencesDataSource
import com.senmay.antcom.domain.model.AppSettings
import com.senmay.antcom.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsRepositoryImpl(
    private val localPreferences: LocalPreferencesDataSource
) : SettingsRepository {

    private val _settings = MutableStateFlow(buildSettings())
    override val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    override fun updateNodeAlias(newAlias: String): AppResult<String> {
        val sanitized = newAlias.trim()
        if (sanitized.isEmpty()) {
            return AppResult.Error("Node alias cannot be empty.")
        }
        if (sanitized.length > MAX_ALIAS_LENGTH) {
            return AppResult.Error("Node alias must be $MAX_ALIAS_LENGTH characters or fewer.")
        }
        localPreferences.saveNodeAlias(sanitized)
        _settings.value = buildSettings()
        return AppResult.Success(sanitized)
    }

    override fun updateDefaultTtl(newTtl: Int): AppResult<Int> {
        if (newTtl !in ProtocolConstants.MIN_TTL..ProtocolConstants.MAX_TTL) {
            return AppResult.Error(
                "TTL must be between ${ProtocolConstants.MIN_TTL} and ${ProtocolConstants.MAX_TTL}."
            )
        }
        localPreferences.saveDefaultTtl(newTtl)
        _settings.value = buildSettings()
        return AppResult.Success(newTtl)
    }

    override fun updatePreferEmergencyPriority(enabled: Boolean) {
        localPreferences.savePreferEmergencyPriority(enabled)
        _settings.value = buildSettings()
    }

    override fun updateRelayEnabled(enabled: Boolean) {
        localPreferences.saveRelayEnabled(enabled)
        _settings.value = buildSettings()
    }

    private fun buildSettings(): AppSettings {
        val config = localPreferences.loadOrInitializeConfig()
        return AppSettings(
            nodeId = config.nodeId,
            nodeAlias = config.nodeAlias,
            defaultTtl = config.defaultTtl,
            preferEmergencyPriority = config.preferEmergencyPriority,
            relayEnabled = config.relayEnabled,
            applicationId = BuildConfig.APPLICATION_ID,
            versionName = BuildConfig.VERSION_NAME,
            developerName = DEVELOPER_NAME,
            minSdk = MIN_SDK_VERSION
        )
    }

    private companion object {
        const val MAX_ALIAS_LENGTH = 24
        const val DEVELOPER_NAME = "Ibramansah"
        const val MIN_SDK_VERSION = 26
    }
}

