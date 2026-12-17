package com.audioh.app.latency

import org.junit.Assert.assertEquals
import org.junit.Test

class LatencyManagerTest {

    @Test
    fun `low latency preset keeps the buffer shallow`() {
        val config = LatencyManager().getConfigForMode(LatencyMode.LOW_LATENCY)
        assertEquals(2, config.bufferSize)
        assertEquals(96000, config.bitrate)
        assertEquals(5, config.complexity)
    }

    @Test
    fun `balance preset uses the adaptive default`() {
        val config = LatencyManager().getConfigForMode(LatencyMode.BALANCE)
        assertEquals(4, config.bufferSize)
        assertEquals(196000, config.bitrate)
        assertEquals(8, config.complexity)
    }

    @Test
    fun `best quality preset spends latency on stability`() {
        val config = LatencyManager().getConfigForMode(LatencyMode.BEST_QUALITY)
        assertEquals(8, config.bufferSize)
        assertEquals(320000, config.bitrate)
        assertEquals(10, config.complexity)
    }

    @Test
    fun `custom mode exposes overridable defaults`() {
        val config = LatencyManager().getConfigForMode(LatencyMode.CUSTOM_SETTING)
        assertEquals(4, config.bufferSize)
        assertEquals(160000, config.bitrate)
        assertEquals(8, config.complexity)
    }
}
