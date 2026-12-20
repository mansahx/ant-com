package com.senmay.antcom.data.local

import com.senmay.antcom.core.database.entity.MessageEntity
import com.senmay.antcom.core.database.entity.PeerEntity
import com.senmay.antcom.core.database.entity.RelayPacketEntity
import com.senmay.antcom.core.relay.RelayQueueItem
import com.senmay.antcom.domain.model.AntMessage
import com.senmay.antcom.domain.model.PeerConnectionState
import com.senmay.antcom.domain.model.PeerDevice

/**
 * Pure mapping helpers between Room entities and domain models.
 * Persisted peers are always mapped as [PeerConnectionState.DISCONNECTED] so historical
 * rows never fabricate an active RF connection after app restart.
 */
object DatabaseMappers {

    fun PeerEntity.toOfflineDomain(): PeerDevice = PeerDevice(
        nodeId = nodeId,
        alias = alias,
        hardwareAddress = lastHardwareAddress,
        rssiDbm = lastRssiDbm,
        connectionState = PeerConnectionState.DISCONNECTED,
        lastSeenEpochMs = lastSeenEpochMs,
        negotiatedMtu = null,
        isIdentityVerifiedViaGatt = isIdentityVerifiedViaGatt,
        lastError = null
    )

    fun PeerDevice.toEntity(firstSeenEpochMs: Long): PeerEntity = PeerEntity(
        nodeId = nodeId,
        alias = alias,
        lastHardwareAddress = hardwareAddress,
        lastRssiDbm = rssiDbm,
        isIdentityVerifiedViaGatt = isIdentityVerifiedViaGatt,
        firstSeenEpochMs = firstSeenEpochMs,
        lastSeenEpochMs = lastSeenEpochMs
    )

    fun MessageEntity.toDomain(): AntMessage = AntMessage(
        messageId = messageId,
        senderId = senderId,
        destinationId = destinationId,
        payload = payload,
        messageType = messageType,
        priority = priority,
        ttl = ttl,
        deliveryStatus = deliveryStatus,
        direction = direction,
        createdAtEpochMs = createdAtEpochMs,
        acknowledgedAtEpochMs = acknowledgedAtEpochMs,
        retryCount = retryCount,
        failureReason = failureReason
    )

    fun AntMessage.toEntity(): MessageEntity = MessageEntity(
        messageId = messageId,
        senderId = senderId,
        destinationId = destinationId,
        payload = payload,
        messageType = messageType,
        priority = priority,
        ttl = ttl,
        deliveryStatus = deliveryStatus,
        direction = direction,
        createdAtEpochMs = createdAtEpochMs,
        acknowledgedAtEpochMs = acknowledgedAtEpochMs,
        retryCount = retryCount,
        failureReason = failureReason
    )

    fun RelayPacketEntity.toDomain(): RelayQueueItem = RelayQueueItem(
        messageId = messageId,
        senderId = senderId,
        destinationId = destinationId,
        messageType = messageType,
        priority = priority,
        remainingTtl = remainingTtl,
        wireBytes = wireBytes,
        receivedFromNodeId = receivedFromNodeId,
        forwardedToNodeIds = forwardedToNodeIdsCsv
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet(),
        enqueuedAtEpochMs = enqueuedAtEpochMs,
        expiresAtEpochMs = expiresAtEpochMs
    )

    fun RelayQueueItem.toEntity(): RelayPacketEntity = RelayPacketEntity(
        messageId = messageId,
        senderId = senderId,
        destinationId = destinationId,
        messageType = messageType,
        priority = priority,
        remainingTtl = remainingTtl,
        wireBytes = wireBytes,
        receivedFromNodeId = receivedFromNodeId,
        forwardedToNodeIdsCsv = forwardedToNodeIds.sorted().joinToString(","),
        enqueuedAtEpochMs = enqueuedAtEpochMs,
        expiresAtEpochMs = expiresAtEpochMs
    )
}

