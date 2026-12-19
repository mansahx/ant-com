package com.senmay.antcom.core.bluetooth

import com.senmay.antcom.core.protocol.ProtocolConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BleNodeAdvertisementCodecTest {

    @Test
    fun roundTripEncodeDecodePreservesNodeIdAndAlias() {
        val encoded = BleNodeAdvertisementCodec.encode(
            nodeId = "ANT-A1B2C3D4",
            alias = "Rescue-Alpha"
        )
        // 5-byte header + <=16-byte alias = <=21 bytes (+4B 16-bit Service Data AD header <= 25B <= 31B legacy limit)
        assertTrue("Payload must stay within legacy BLE scan response budget", encoded.size <= 21)

        val decoded = BleNodeAdvertisementCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(ProtocolConstants.PROTOCOL_VERSION, decoded!!.protocolVersion)
        assertEquals("ANT-A1B2C3D4", decoded.nodeId)
        assertEquals("Rescue-Alpha", decoded.alias)
    }

    @Test
    fun longAliasIsTruncatedSafelyWithin16Utf8Bytes() {
        val encoded = BleNodeAdvertisementCodec.encode(
            nodeId = "ANT-0F1E2D3C",
            alias = "VeryLongEmergencyCommandStationName"
        )
        assertTrue(encoded.size <= 21)

        val decoded = BleNodeAdvertisementCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals("ANT-0F1E2D3C", decoded!!.nodeId)
        assertNotNull(decoded.alias)
        assertTrue(decoded.alias!!.toByteArray(Charsets.UTF_8).size <= AntComBleConstants.MAX_ADV_ALIAS_BYTES)
    }

    @Test(expected = IllegalArgumentException::class)
    fun encodeRejectsInvalidNodeId() {
        BleNodeAdvertisementCodec.encode(nodeId = "INVALID", alias = "Node")
    }

    @Test
    fun decodeRejectsNullTruncatedOrZeroVersionPayloads() {
        assertNull(BleNodeAdvertisementCodec.decode(null))
        assertNull(BleNodeAdvertisementCodec.decode(byteArrayOf(0x01, 0x0A, 0x0B)))
        assertNull(BleNodeAdvertisementCodec.decode(byteArrayOf(0x00, 0x0A, 0x0B, 0x0C, 0x0D)))
    }
}

