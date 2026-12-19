package com.senmay.antcom.core.protocol

import com.senmay.antcom.core.bluetooth.AntComBleConstants
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Splits serialized [AntComPacket] payloads into MTU-safe BLE transport chunks and
 * reassembles incoming chunks on the receiver side.
 *
 * Chunk Header (4 bytes):
 * - `[0..1]` transferId (16-bit unsigned, big-endian)
 * - `[2]`    chunkIndex (0-based, `0..totalChunks-1`)
 * - `[3]`    totalChunks (`1..255`)
 */
object BlePacketFramer {
    const val CHUNK_HEADER_BYTES: Int = 4
    private const val ATT_OVERHEAD_BYTES: Int = 3
    private const val MIN_USABLE_ATT_BYTES: Int = 20
    private const val MAX_CHUNKS: Int = 255

    private val transferIdCounter = AtomicInteger(1)

    fun nextTransferId(): Int = transferIdCounter.getAndIncrement() and 0xFFFF

    fun maxChunkBodyBytes(negotiatedMtu: Int): Int {
        val usableAtt = (negotiatedMtu - ATT_OVERHEAD_BYTES).coerceAtLeast(MIN_USABLE_ATT_BYTES)
        return (usableAtt - CHUNK_HEADER_BYTES).coerceAtLeast(16)
    }

    fun chunk(
        packetBytes: ByteArray,
        negotiatedMtu: Int = AntComBleConstants.DEFAULT_MTU_BYTES,
        transferId: Int = nextTransferId()
    ): List<ByteArray> {
        require(packetBytes.isNotEmpty()) { "Cannot chunk empty packet" }
        val maxBody = maxChunkBodyBytes(negotiatedMtu)
        val totalChunks = (packetBytes.size + maxBody - 1) / maxBody
        require(totalChunks in 1..MAX_CHUNKS) {
            "Packet requires $totalChunks chunks (max $MAX_CHUNKS) at MTU $negotiatedMtu"
        }

        val tid = transferId and 0xFFFF
        val chunks = ArrayList<ByteArray>(totalChunks)
        var offset = 0
        for (chunkIndex in 0 until totalChunks) {
            val bodyLen = minOf(maxBody, packetBytes.size - offset)
            val frame = ByteArray(CHUNK_HEADER_BYTES + bodyLen)
            frame[0] = ((tid ushr 8) and 0xFF).toByte()
            frame[1] = (tid and 0xFF).toByte()
            frame[2] = chunkIndex.toByte()
            frame[3] = totalChunks.toByte()
            System.arraycopy(packetBytes, offset, frame, CHUNK_HEADER_BYTES, bodyLen)
            chunks.add(frame)
            offset += bodyLen
        }
        return chunks
    }
}

/**
 * Stateful, thread-safe chunk reassembler keyed by `(deviceAddress, transferId)`.
 * Automatically prunes incomplete transfers older than [partialTimeoutMs].
 */
class BleFrameReassembler(
    private val partialTimeoutMs: Long = 10_000L
) {
    private data class TransferKey(val deviceAddress: String, val transferId: Int)

    private class PartialTransfer(
        val totalChunks: Int,
        var updatedAtEpochMs: Long
    ) {
        val chunks: Array<ByteArray?> = arrayOfNulls(totalChunks)
        var receivedCount: Int = 0
    }

    private val activeTransfers = ConcurrentHashMap<TransferKey, PartialTransfer>()

    @Synchronized
    fun onChunkReceived(
        deviceAddress: String,
        chunkFrame: ByteArray,
        nowEpochMs: Long
    ): ByteArray? {
        pruneExpired(nowEpochMs)

        if (chunkFrame.size <= BlePacketFramer.CHUNK_HEADER_BYTES) return null

        val transferId = ((chunkFrame[0].toInt() and 0xFF) shl 8) or
            (chunkFrame[1].toInt() and 0xFF)
        val chunkIndex = chunkFrame[2].toInt() and 0xFF
        val totalChunks = chunkFrame[3].toInt() and 0xFF

        if (totalChunks == 0 || chunkIndex >= totalChunks) return null

        val body = chunkFrame.copyOfRange(BlePacketFramer.CHUNK_HEADER_BYTES, chunkFrame.size)

        // Fast path for single-chunk transfers (typical when MTU == 517)
        if (totalChunks == 1) {
            return body
        }

        val key = TransferKey(deviceAddress, transferId)
        val transfer = activeTransfers[key]?.takeIf { it.totalChunks == totalChunks }
            ?: PartialTransfer(totalChunks, nowEpochMs).also { activeTransfers[key] = it }

        transfer.updatedAtEpochMs = nowEpochMs
        if (transfer.chunks[chunkIndex] == null) {
            transfer.chunks[chunkIndex] = body
            transfer.receivedCount += 1
        }

        if (transfer.receivedCount < transfer.totalChunks) {
            return null
        }

        activeTransfers.remove(key)
        val totalSize = transfer.chunks.sumOf { it?.size ?: 0 }
        val assembled = ByteArray(totalSize)
        var offset = 0
        for (part in transfer.chunks) {
            if (part == null) return null
            System.arraycopy(part, 0, assembled, offset, part.size)
            offset += part.size
        }
        return assembled
    }

    @Synchronized
    fun clearForDevice(deviceAddress: String) {
        val iter = activeTransfers.entries.iterator()
        while (iter.hasNext()) {
            if (iter.next().key.deviceAddress == deviceAddress) {
                iter.remove()
            }
        }
    }

    @Synchronized
    fun clearAll() {
        activeTransfers.clear()
    }

    private fun pruneExpired(nowEpochMs: Long) {
        val iter = activeTransfers.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (nowEpochMs - entry.value.updatedAtEpochMs > partialTimeoutMs) {
                iter.remove()
            }
        }
    }
}

