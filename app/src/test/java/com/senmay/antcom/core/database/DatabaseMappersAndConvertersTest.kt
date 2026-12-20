package com.senmay.antcom.core.database

import com.senmay.antcom.core.protocol.DeliveryStatus
import com.senmay.antcom.core.protocol.MessagePriority
import com.senmay.antcom.core.protocol.MessageType
import com.senmay.antcom.data.local.DatabaseMappers.toDomain
import com.senmay.antcom.data.local.DatabaseMappers.toEntity
import com.senmay.antcom.data.local.DatabaseMappers.toOfflineDomain
import com.senmay.antcom.domain.model.AntMessage
import com.senmay.antcom.domain.model.MessageDirection
import com.senmay.antcom.domain.model.PeerConnectionState
import com.senmay.antcom.domain.model.PeerDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DatabaseMappersAndConvertersTest {

    @Test
    fun typeConvertersRoundTripAllEnumsAndFallbackSafelyOnUnknownValues() {
        val converters = AntComTypeConverters()

        MessageType.entries.forEach { type ->
            assertEquals(type, converters.toMessageType(converters.fromMessageType(type)))
        }
        MessagePriority.entries.forEach { priority ->
            assertEquals(priority, converters.toMessagePriority(converters.fromMessagePriority(priority)))
        }
        DeliveryStatus.entries.forEach { status ->
            assertEquals(status, converters.toDeliveryStatus(converters.fromDeliveryStatus(status)))
        }
        MessageDirection.entries.forEach { dir ->
            assertEquals(dir, converters.toMessageDirection(converters.fromMessageDirection(dir)))
        }

        assertEquals(MessageType.DATA, converters.toMessageType("FUTURE_TYPE"))
        assertEquals(MessagePriority.NORMAL, converters.toMessagePriority("UNKNOWN"))
        assertEquals(DeliveryStatus.QUEUED, converters.toDeliveryStatus("UNKNOWN"))
        assertEquals(MessageDirection.OUTBOUND, converters.toMessageDirection("UNKNOWN"))
    }

    @Test
    fun persistedPeerAlwaysRestoresAsDisconnectedWithoutFabricatingActiveMtu() {
        val activePeer = PeerDevice(
            nodeId = "ANT-BBA0362E",
            alias = "Node-362E",
            hardwareAddress = "63:B8:17:35:19:D5",
            rssiDbm = -73,
            connectionState = PeerConnectionState.CONNECTED,
            lastSeenEpochMs = 5_000L,
            negotiatedMtu = 517,
            isIdentityVerifiedViaGatt = true
        )

        val entity = activePeer.toEntity(firstSeenEpochMs = 1_000L)
        val restored = entity.toOfflineDomain()

        assertEquals("ANT-BBA0362E", restored.nodeId)
        assertEquals("Node-362E", restored.alias)
        assertEquals(-73, restored.rssiDbm)
        assertEquals(PeerConnectionState.DISCONNECTED, restored.connectionState)
        assertNull(restored.negotiatedMtu)
        assertEquals(true, restored.isIdentityVerifiedViaGatt)
    }

    @Test
    fun messageEntityRoundTripPreservesAllFields() {
        val original = AntMessage(
            messageId = "11111111-2222-3333-4444-555555555555",
            senderId = "ANT-6F600B2E",
            destinationId = "ANT-BBA0362E",
            payload = "Emergency medical kit needed",
            messageType = MessageType.EMERGENCY,
            priority = MessagePriority.EMERGENCY,
            ttl = 3,
            deliveryStatus = DeliveryStatus.ACKNOWLEDGED,
            direction = MessageDirection.OUTBOUND,
            createdAtEpochMs = 10_000L,
            acknowledgedAtEpochMs = 10_145L,
            retryCount = 1,
            failureReason = null
        )

        val restored = original.toEntity().toDomain()
        assertEquals(original, restored)
    }
}

