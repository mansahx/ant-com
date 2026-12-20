package com.senmay.antcom.data.model

data class LocalNodeConfig(
    val nodeId: String,
    val nodeAlias: String,
    val defaultTtl: Int,
    val preferEmergencyPriority: Boolean,
    val relayEnabled: Boolean = true
)

