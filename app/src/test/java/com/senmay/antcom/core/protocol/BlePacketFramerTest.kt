package com.senmay.antcom.core.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlePacketFramerTest {

    @Test
    fun singleChunkFastPathAt517MtuReassemblesImmediately() {
        val original = ByteArray(250) { (it * 7).toByte() }
        val chunks = BlePacketFramer.chunk(original, negotiatedMtu = 517, transferId = 42)
        assertEquals(1, chunks.size)

        val reassembler = BleFrameReassembler()
        val assembled = reassembler.onChunkReceived("AA:BB:CC:DD:EE:01", chunks.single(), 1_000L)
        assertNotNull(assembled)
        assertArrayEquals(original, assembled)
    }

    @Test
    fun multiChunkPacketAtDefault23MtuReassemblesOutOfOrderAndIgnoresDuplicateChunks() {
        val original = ByteArray(300) { (it and 0xFF).toByte() }
        val chunks = BlePacketFramer.chunk(original, negotiatedMtu = 23, transferId = 99)
        assertTrue("Expected multiple chunks at MTU 23", chunks.size > 10)
        chunks.forEach { chunk ->
            assertTrue("Chunk must fit ATT MTU 23 usable payload (<=20B)", chunk.size <= 20)
        }

        val reassembler = BleFrameReassembler()
        val reversed = chunks.reversed()
        var output: ByteArray? = null
        // Feed first reversed chunk twice to simulate duplicate radio notification
        assertNull(reassembler.onChunkReceived("AA:BB:CC:DD:EE:01", reversed.first(), 1_000L))
        for (chunk in reversed) {
            output = reassembler.onChunkReceived("AA:BB:CC:DD:EE:01", chunk, 1_100L)
        }
        assertNotNull(output)
        assertArrayEquals(original, output)
    }

    @Test
    fun staleIncompleteTransferIsPrunedAfterTimeout() {
        val original = ByteArray(100) { it.toByte() }
        val chunks = BlePacketFramer.chunk(original, negotiatedMtu = 23, transferId = 7)
        assertTrue(chunks.size >= 2)

        val reassembler = BleFrameReassembler(partialTimeoutMs = 5_000L)
        // Receive chunk 0 at t=1000ms
        assertNull(reassembler.onChunkReceived("AA:BB:CC:DD:EE:01", chunks[0], 1_000L))
        // Receive remaining chunks after timeout -> chunk 0 was pruned, so transfer stays incomplete
        var assembled: ByteArray? = null
        for (i in 1 until chunks.size) {
            assembled = reassembler.onChunkReceived("AA:BB:CC:DD:EE:01", chunks[i], 10_000L)
        }
        assertNull(assembled)
    }

    @Test
    fun malformedChunkHeadersAreRejected() {
        val reassembler = BleFrameReassembler()
        assertNull(reassembler.onChunkReceived("AA:BB:CC:DD:EE:01", byteArrayOf(0, 1, 0), 1_000L))
        // totalChunks == 0
        assertNull(reassembler.onChunkReceived("AA:BB:CC:DD:EE:01", byteArrayOf(0, 1, 0, 0, 99), 1_000L))
        // chunkIndex >= totalChunks
        assertNull(reassembler.onChunkReceived("AA:BB:CC:DD:EE:01", byteArrayOf(0, 1, 2, 2, 99), 1_000L))
    }
}

