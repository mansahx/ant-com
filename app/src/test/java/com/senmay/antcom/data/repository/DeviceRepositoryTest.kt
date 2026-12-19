package com.senmay.antcom.data.repository

import com.senmay.antcom.core.bluetooth.BleScanSighting
import com.senmay.antcom.core.bluetooth.GattNodeMetadata
import com.senmay.antcom.domain.model.PeerConnectionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceRepositoryTest {

    @Test
    fun scanSightingAndGattMetadataUpgradePeerAccurately() {
        val repo = DeviceRepositoryImpl()
        val mac = "AA:BB:CC:DD:EE:01"

        // Initial sighting without scan response metadata uses fallback BLE address ID
        repo.upsertScanSighting(
            BleScanSighting(
                hardwareAddress = mac,
                decodedNodeId = null,
                decodedAlias = null,
                rssiDbm = -72,
                seenAtEpochMs = 1_000L
            )
        )
        val initial = repo.discoveredPeers.value.single()
        assertEquals("BLE-CCDDEE01", initial.nodeId)
        assertFalse(initial.isIdentityVerifiedViaGatt)
        assertEquals(PeerConnectionState.DISCOVERED, initial.connectionState)

        // GATT metadata read verifies canonical ANT-COM identity
        repo.applyVerifiedMetadata(
            hardwareAddress = mac,
            metadata = GattNodeMetadata(
                protocolVersion = 1,
                nodeId = "ANT-CAFE1234",
                alias = "Medic-Unit",
                appVersion = "0.2.0"
            ),
            updatedAtEpochMs = 2_000L
        )
        repo.updateConnectionState(
            hardwareAddress = mac,
            state = PeerConnectionState.CONNECTED,
            negotiatedMtu = 517
        )

        val linked = repo.discoveredPeers.value.single()
        assertEquals("ANT-CAFE1234", linked.nodeId)
        assertEquals("Medic-Unit", linked.alias)
        assertTrue(linked.isIdentityVerifiedViaGatt)
        assertEquals(PeerConnectionState.CONNECTED, linked.connectionState)
        assertEquals(517, linked.negotiatedMtu)

        // Subsequent scan sighting updates RSSI without overwriting GATT-verified identity
        repo.upsertScanSighting(
            BleScanSighting(
                hardwareAddress = mac,
                decodedNodeId = null,
                decodedAlias = null,
                rssiDbm = -60,
                seenAtEpochMs = 3_000L
            )
        )
        val updated = repo.discoveredPeers.value.single()
        assertEquals("ANT-CAFE1234", updated.nodeId)
        assertEquals(-60, updated.rssiDbm)
    }

    @Test
    fun stalePruningRemovesUnconnectedPeersButPreservesConnectedLinks() {
        val repo = DeviceRepositoryImpl()
        val activeMac = "AA:BB:CC:DD:EE:01"
        val staleMac = "AA:BB:CC:DD:EE:02"

        repo.upsertScanSighting(
            BleScanSighting(activeMac, "ANT-11111111", "Node-1", -65, 1_000L)
        )
        repo.updateConnectionState(activeMac, PeerConnectionState.CONNECTED, negotiatedMtu = 247)

        repo.upsertScanSighting(
            BleScanSighting(staleMac, "ANT-22222222", "Node-2", -80, 1_000L)
        )

        repo.pruneStalePeers(nowEpochMs = 40_000L, staleThresholdMs = 30_000L)
        assertEquals(1, repo.discoveredPeers.value.size)
        assertEquals(activeMac, repo.discoveredPeers.value.single().hardwareAddress)

        // Adapter OFF disconnects all links and clears negotiated MTU
        repo.markAllDisconnected()
        val afterOff = repo.discoveredPeers.value.single()
        assertEquals(PeerConnectionState.DISCONNECTED, afterOff.connectionState)
        assertNull(afterOff.negotiatedMtu)
    }
}

