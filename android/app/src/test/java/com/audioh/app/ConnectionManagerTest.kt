package com.audioh.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionManagerTest {

    @Test
    fun `should detect duplicate sequence number`() {
        val manager = ConnectionManager()

        assertFalse(manager.isDuplicate(100L)) // First time: not a duplicate
        assertTrue(manager.isDuplicate(100L))  // Second time: duplicate
        assertFalse(manager.isDuplicate(101L)) // New sequence: not a duplicate
    }

    @Test
    fun `reset forgets the last sequence`() {
        val manager = ConnectionManager()

        assertFalse(manager.isDuplicate(7L))
        manager.reset()
        assertFalse(manager.isDuplicate(7L))
    }
}
