package com.senmay.antcom.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NodeIdGeneratorTest {

    @Test
    fun generatedNodeIdMatchesExpectedFormat() {
        val first = NodeIdGenerator.generate()
        val second = NodeIdGenerator.generate()

        assertTrue("Expected valid format, got $first", NodeIdGenerator.isValid(first))
        assertTrue("Expected valid format, got $second", NodeIdGenerator.isValid(second))
        assertNotEquals(first, second)
    }

    @Test
    fun isValidRejectsMalformedIds() {
        assertFalse(NodeIdGenerator.isValid(""))
        assertFalse(NodeIdGenerator.isValid("ANT-1234"))
        assertFalse(NodeIdGenerator.isValid("ANT-1234567G"))
        assertFalse(NodeIdGenerator.isValid("ant-1234abcd"))
        assertFalse(NodeIdGenerator.isValid("NODE-12345678"))
        assertTrue(NodeIdGenerator.isValid("ANT-01AF9C2B"))
    }

    @Test
    fun defaultAliasUsesLastFourHexCharacters() {
        assertEquals("Node-9C2B", NodeIdGenerator.defaultAliasFor("ANT-01AF9C2B"))
    }
}

