package com.senmay.antcom.data.local

import android.content.Context
import android.content.SharedPreferences
import com.senmay.antcom.core.common.NodeIdGenerator
import com.senmay.antcom.core.protocol.ProtocolConstants
import com.senmay.antcom.data.model.LocalNodeConfig

/**
 * Lightweight local preference store for node identity and operator preferences.
 * Message history and peer persistence will migrate to Room Database in Stage D.
 */
class LocalPreferencesDataSource(
    context: Context
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadOrInitializeConfig(): LocalNodeConfig {
        val existingId = prefs.getString(KEY_NODE_ID, null)
        val nodeId = if (existingId != null && NodeIdGenerator.isValid(existingId)) {
            existingId
        } else {
            val generated = NodeIdGenerator.generate()
            prefs.edit().putString(KEY_NODE_ID, generated).apply()
            generated
        }

        val alias = prefs.getString(KEY_NODE_ALIAS, null)
            ?.takeIf { it.isNotBlank() }
            ?: NodeIdGenerator.defaultAliasFor(nodeId).also { defaultAlias ->
                prefs.edit().putString(KEY_NODE_ALIAS, defaultAlias).apply()
            }

        val defaultTtl = prefs.getInt(KEY_DEFAULT_TTL, ProtocolConstants.DEFAULT_DIRECT_TTL)
            .coerceIn(ProtocolConstants.MIN_TTL, ProtocolConstants.MAX_TTL)

        val preferEmergency = prefs.getBoolean(KEY_PREFER_EMERGENCY, false)
        val relayEnabled = prefs.getBoolean(KEY_RELAY_ENABLED, true)

        return LocalNodeConfig(
            nodeId = nodeId,
            nodeAlias = alias,
            defaultTtl = defaultTtl,
            preferEmergencyPriority = preferEmergency,
            relayEnabled = relayEnabled
        )
    }

    fun saveNodeAlias(alias: String) {
        prefs.edit().putString(KEY_NODE_ALIAS, alias).apply()
    }

    fun saveDefaultTtl(ttl: Int) {
        prefs.edit().putInt(KEY_DEFAULT_TTL, ttl).apply()
    }

    fun savePreferEmergencyPriority(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PREFER_EMERGENCY, enabled).apply()
    }

    fun saveRelayEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_RELAY_ENABLED, enabled).apply()
    }

    private companion object {
        const val PREFS_NAME = "antcom_node_prefs"
        const val KEY_NODE_ID = "node_id"
        const val KEY_NODE_ALIAS = "node_alias"
        const val KEY_DEFAULT_TTL = "default_ttl"
        const val KEY_PREFER_EMERGENCY = "prefer_emergency_priority"
        const val KEY_RELAY_ENABLED = "relay_enabled"
    }
}

