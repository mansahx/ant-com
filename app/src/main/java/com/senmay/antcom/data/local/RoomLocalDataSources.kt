package com.senmay.antcom.data.local

import com.senmay.antcom.core.database.dao.MessageDao
import com.senmay.antcom.core.database.dao.PeerDao
import com.senmay.antcom.core.database.dao.RelayPacketDao
import com.senmay.antcom.core.database.dao.SeenPacketDao
import com.senmay.antcom.core.database.entity.SeenPacketEntity
import com.senmay.antcom.core.relay.RelayQueueItem
import com.senmay.antcom.data.local.DatabaseMappers.toDomain
import com.senmay.antcom.data.local.DatabaseMappers.toEntity
import com.senmay.antcom.data.local.DatabaseMappers.toOfflineDomain
import com.senmay.antcom.domain.model.AntMessage
import com.senmay.antcom.domain.model.PeerDevice
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface PeerLocalDataSource {
    fun observePeers(): Flow<List<PeerDevice>>
    suspend fun upsertPeer(peer: PeerDevice)
    suspend fun clearAll()
}

interface MessageLocalDataSource {
    fun observeMessages(): Flow<List<AntMessage>>
    suspend fun upsertMessage(message: AntMessage)
    suspend fun findById(messageId: String): AntMessage?
    suspend fun findQueuedOutboundFor(destinationId: String): List<AntMessage>
    suspend fun requeueInterruptedTransmissions()
    suspend fun clearAll()
}

interface SeenPacketLocalDataSource {
    fun observeCount(): Flow<Int>
    suspend fun loadAllIds(): Set<String>
    suspend fun recordSeen(messageId: String, firstSeenEpochMs: Long, expiresAtEpochMs: Long)
    suspend fun pruneExpired(nowEpochMs: Long)
    suspend fun clearAll()
}

interface RelayLocalDataSource {
    fun observeQueue(): Flow<List<RelayQueueItem>>
    fun observeCount(): Flow<Int>
    suspend fun loadAllOrdered(): List<RelayQueueItem>
    suspend fun upsert(item: RelayQueueItem)
    suspend fun deleteById(messageId: String)
    suspend fun pruneExpired(nowEpochMs: Long)
    suspend fun clearAll()
}

class RoomPeerLocalDataSource(
    private val peerDao: PeerDao
) : PeerLocalDataSource {

    override fun observePeers(): Flow<List<PeerDevice>> =
        peerDao.observeAllPeers().map { entities -> entities.map { it.toOfflineDomain() } }

    override suspend fun upsertPeer(peer: PeerDevice) {
        val existing = peerDao.findByNodeId(peer.nodeId)
        val firstSeen = existing?.firstSeenEpochMs ?: peer.lastSeenEpochMs
        val verified = (existing?.isIdentityVerifiedViaGatt == true) || peer.isIdentityVerifiedViaGatt
        val mergedAlias = if (existing?.isIdentityVerifiedViaGatt == true && !peer.isIdentityVerifiedViaGatt) {
            existing.alias
        } else {
            peer.alias
        }
        peerDao.upsert(
            peer.copy(
                alias = mergedAlias,
                isIdentityVerifiedViaGatt = verified
            ).toEntity(firstSeenEpochMs = firstSeen)
        )
    }

    override suspend fun clearAll() {
        peerDao.clearAll()
    }
}

class RoomMessageLocalDataSource(
    private val messageDao: MessageDao
) : MessageLocalDataSource {

    override fun observeMessages(): Flow<List<AntMessage>> =
        messageDao.observeAllMessages().map { list -> list.map { it.toDomain() } }

    override suspend fun upsertMessage(message: AntMessage) {
        messageDao.upsert(message.toEntity())
    }

    override suspend fun findById(messageId: String): AntMessage? =
        messageDao.findById(messageId)?.toDomain()

    override suspend fun findQueuedOutboundFor(destinationId: String): List<AntMessage> =
        messageDao.findQueuedOutboundForDestination(destinationId).map { it.toDomain() }

    override suspend fun requeueInterruptedTransmissions() {
        messageDao.requeueInterruptedTransmissions()
    }

    override suspend fun clearAll() {
        messageDao.clearAll()
    }
}

class RoomSeenPacketLocalDataSource(
    private val seenPacketDao: SeenPacketDao
) : SeenPacketLocalDataSource {

    override fun observeCount(): Flow<Int> = seenPacketDao.observeCount()

    override suspend fun loadAllIds(): Set<String> = seenPacketDao.loadAllIds().toSet()

    override suspend fun recordSeen(
        messageId: String,
        firstSeenEpochMs: Long,
        expiresAtEpochMs: Long
    ) {
        seenPacketDao.insertIgnore(
            SeenPacketEntity(
                messageId = messageId,
                firstSeenEpochMs = firstSeenEpochMs,
                expiresAtEpochMs = expiresAtEpochMs
            )
        )
    }

    override suspend fun pruneExpired(nowEpochMs: Long) {
        seenPacketDao.pruneExpired(nowEpochMs)
    }

    override suspend fun clearAll() {
        seenPacketDao.clearAll()
    }
}

class RoomRelayLocalDataSource(
    private val relayPacketDao: RelayPacketDao
) : RelayLocalDataSource {

    override fun observeQueue(): Flow<List<RelayQueueItem>> =
        relayPacketDao.observeAll().map { entities -> entities.map { it.toDomain() } }

    override fun observeCount(): Flow<Int> = relayPacketDao.observeCount()

    override suspend fun loadAllOrdered(): List<RelayQueueItem> =
        relayPacketDao.loadAllOrdered().map { it.toDomain() }

    override suspend fun upsert(item: RelayQueueItem) {
        relayPacketDao.upsert(item.toEntity())
    }

    override suspend fun deleteById(messageId: String) {
        relayPacketDao.deleteById(messageId)
    }

    override suspend fun pruneExpired(nowEpochMs: Long) {
        relayPacketDao.pruneExpired(nowEpochMs)
    }

    override suspend fun clearAll() {
        relayPacketDao.clearAll()
    }
}

