package com.senmay.antcom.core.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BleNodeMetadataCodecTest {

    @Test
    fun roundTripEncodeDecodeSucceeds() {
        val bytes = BleNodeMetadataCodec.encode(
            nodeId = "ANT-99AA88BB",
            alias = "Field Relay 01",
            appVersion = "0.2.0"
        )

        val decoded = BleNodeMetadataCodec.decode(bytes)
        assertNotNull(decoded)
        assertEquals(1, decoded!!.protocolVersion)
        assertEquals("ANT-99AA88BB", decoded.nodeId)
        assertEquals("Field Relay 01", decoded.alias)
        assertEquals("0.2.0", decoded.appVersion)
    }

    @Test
    fun delimiterAndNewlinesInAliasAreSanitized() {
        val bytes = BleNodeMetadataCodec.encode(
            nodeId = "ANT-11223344",
            alias = "Node|One\nTest",
            appVersion = "0.2.0"
        )

        val decoded = BleNodeMetadataCodec.decode(bytes)
        assertNotNull(decoded)
        assertEquals("Node One Test", decoded!!.alias)
    }

    @Test
    fun decodeRejectsMalformedPayloads() {
        assertNull(BleNodeMetadataCodec.decode(null))
        assertNull(BleNodeMetadataCodec.decode("BAD|ANT-11223344|Alias|0.2.0".toByteArray()))
        assertNull(BleNodeMetadataCodec.decode("ANT1|NOT-A-NODE|Alias|0.2.0".toByteArray()))
        assertNull(BleNodeMetadataCodec.decode("ANT1|ANT-11223344".toByteArray()))
    }
}

