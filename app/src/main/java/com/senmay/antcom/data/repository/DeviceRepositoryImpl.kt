package com.senmay.antcom.data.repository

import com.senmay.antcom.core.bluetooth.BleScanSighting
import com.senmay.antcom.core.bluetooth.GattNodeMetadata
import com.senmay.antcom.core.common.NodeIdGenerator
import com.senmay.antcom.data.local.PeerLocalDataSource
import com.senmay.antcom.domain.model.PeerConnectionState
import com.senmay.antcom.domain.model.PeerDevice
import com.senmay.antcom.domain.repository.DeviceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Combines live BLE peer sightings (`discoveredPeers`) with Room-persisted historical
 * ANT-COM nodes (`knownPeers`). Persisted peers never fabricate live connection states.
 */
class DeviceRepositoryImpl(
    private val localDataSource: PeerLocalDataSource? = null,
    private val ioScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) : DeviceRepository {

    private val peersByAddress = ConcurrentHashMap<String, PeerDevice>()
    private val _discoveredPeers = MutableStateFlow<List<PeerDevice>>(emptyList())
    override val discoveredPeers: StateFlow<List<PeerDevice>> = _discoveredPeers.asStateFlow()

    private val _knownPeers = MutableStateFlow<List<PeerDevice>>(emptyList())
    override val knownPeers: StateFlow<List<PeerDevice>> = _knownPeers.asStateFlow()

    init {
        if (localDataSource != null) {
            ioScope.launch {
                localDataSource.observePeers().collect { persisted ->
                    _knownPeers.value = persisted
                }
            }
        }
    }

    override fun upsertScanSighting(sighting: BleScanSighting) {
        val address = sighting.hardwareAddress
        val updatedPeer = peersByAddress.compute(address) { _, existing ->
            val resolvedNodeId = when {
                existing?.isIdentityVerifiedViaGatt == true -> existing.nodeId
                sighting.decodedNodeId != null -> sighting.decodedNodeId
                existing != null -> existing.nodeId
                else -> fallbackNodeId(address)
            }
            val resolvedAlias = when {
                existing?.isIdentityVerifiedViaGatt == true -> existing.alias
                !sighting.decodedAlias.isNullOrBlank() -> sighting.decodedAlias
                existing != null && existing.alias != UNIDENTIFIED_ALIAS -> existing.alias
                sighting.decodedNodeId != null -> NodeIdGenerator.defaultAliasFor(sighting.decodedNodeId)
                else -> UNIDENTIFIED_ALIAS
            }
            val resolvedState = existing?.connectionState ?: PeerConnectionState.DISCOVERED

            PeerDevice(
                nodeId = resolvedNodeId,
                alias = resolvedAlias,
                hardwareAddress = address,
                rssiDbm = sighting.rssiDbm,
                connectionState = resolvedState,
                lastSeenEpochMs = sighting.seenAtEpochMs,
                negotiatedMtu = existing?.negotiatedMtu,
                isIdentityVerifiedViaGatt = existing?.isIdentityVerifiedViaGatt ?: false,
                lastError = existing?.lastError
            )
        }
        publishSorted()
        if (updatedPeer != null && NodeIdGenerator.isValid(updatedPeer.nodeId)) {
            persistPeer(updatedPeer)
        }
    }

    override fun updateConnectionState(
        hardwareAddress: String,
        state: PeerConnectionState,
        negotiatedMtu: Int?,
        errorMessage: String?
    ) {
        val existing = peersByAddress[hardwareAddress] ?: return
        peersByAddress[hardwareAddress] = existing.copy(
            connectionState = state,
            negotiatedMtu = if (state == PeerConnectionState.CONNECTED) {
                negotiatedMtu ?: existing.negotiatedMtu
            } else if (state == PeerConnectionState.DISCONNECTED || state == PeerConnectionState.ERROR) {
                null
            } else {
                existing.negotiatedMtu
            },
            lastError = when (state) {
                PeerConnectionState.ERROR -> errorMessage
                PeerConnectionState.CONNECTED, PeerConnectionState.CONNECTING -> null
                else -> existing.lastError
            }
        )
        publishSorted()
    }

    override fun applyVerifiedMetadata(
        hardwareAddress: String,
        metadata: GattNodeMetadata,
        updatedAtEpochMs: Long
    ) {
        val existing = peersByAddress[hardwareAddress]
        val updated = if (existing != null) {
            existing.copy(
                nodeId = metadata.nodeId,
                alias = metadata.alias,
                lastSeenEpochMs = updatedAtEpochMs,
                isIdentityVerifiedViaGatt = true,
                lastError = null
            )
        } else {
            PeerDevice(
                nodeId = metadata.nodeId,
                alias = metadata.alias,
                hardwareAddress = hardwareAddress,
                rssiDbm = 0,
                connectionState = PeerConnectionState.CONNECTING,
                lastSeenEpochMs = updatedAtEpochMs,
                isIdentityVerifiedViaGatt = true
            )
        }
        peersByAddress[hardwareAddress] = updated
        publishSorted()
        persistPeer(updated)
    }

    override fun pruneStalePeers(nowEpochMs: Long, staleThresholdMs: Long) {
        var changed = false
        val iterator = peersByAddress.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val peer = entry.value
            val isActiveLink = peer.connectionState == PeerConnectionState.CONNECTED ||
                peer.connectionState == PeerConnectionState.CONNECTING
            if (!isActiveLink && (nowEpochMs - peer.lastSeenEpochMs) > staleThresholdMs) {
                iterator.remove()
                changed = true
            }
        }
        if (changed) {
            publishSorted()
        }
    }

    override fun markAllDisconnected() {
        var changed = false
        peersByAddress.keys.forEach { address ->
            val current = peersByAddress[address] ?: return@forEach
            if (current.connectionState == PeerConnectionState.CONNECTED ||
                current.connectionState == PeerConnectionState.CONNECTING
            ) {
                peersByAddress[address] = current.copy(
                    connectionState = PeerConnectionState.DISCONNECTED,
                    negotiatedMtu = null
                )
                changed = true
            }
        }
        if (changed) {
            publishSorted()
        }
    }

    override fun clearKnownPeers() {
        localDataSource?.let { ds ->
            ioScope.launch { ds.clearAll() }
        }
    }

    private fun persistPeer(peer: PeerDevice) {
        localDataSource?.let { ds ->
            ioScope.launch { ds.upsertPeer(peer) }
        }
    }

    private fun publishSorted() {
        _discoveredPeers.value = peersByAddress.values
            .sortedWith(
                compareByDescending<PeerDevice> {
                    it.connectionState == PeerConnectionState.CONNECTED
                }.thenByDescending {
                    it.connectionState == PeerConnectionState.CONNECTING
                }.thenByDescending {
                    it.rssiDbm
                }.thenByDescending {
                    it.lastSeenEpochMs
                }
            )
    }

    private fun fallbackNodeId(address: String): String {
        val compact = address.replace(":", "").uppercase().takeLast(8).padStart(8, '0')
        return "BLE-$compact"
    }

    private companion object {
        const val UNIDENTIFIED_ALIAS = "ANT-COM Peer (Unverified)"
    }
}
