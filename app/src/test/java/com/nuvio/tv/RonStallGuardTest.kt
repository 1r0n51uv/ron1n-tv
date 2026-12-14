package com.nuvio.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RonStallGuardTest {
    private fun RonStallGuard.Tracker.stall(start: Long, lengthMs: Long): Boolean {
        onBufferingStarted(start)
        return onBufferingEnded(start + lengthMs)
    }

    @Test
    fun `three long stalls within two minutes trigger a switch`() {
        val t = RonStallGuard.Tracker()
        assertFalse(t.stall(0L, 3_000L))
        assertFalse(t.stall(30_000L, 3_000L))
        assertTrue(t.stall(60_000L, 3_000L))
    }

    @Test
    fun `short hiccups do not count`() {
        val t = RonStallGuard.Tracker()
        repeat(5) { i -> assertFalse(t.stall(i * 10_000L, 500L)) }
    }

    @Test
    fun `stalls spread over more than two minutes do not trigger`() {
        val t = RonStallGuard.Tracker()
        assertFalse(t.stall(0L, 3_000L))
        assertFalse(t.stall(70_000L, 3_000L))
        assertFalse(t.stall(140_000L, 3_000L))
    }

    @Test
    fun `buffering right after a seek is ignored`() {
        val t = RonStallGuard.Tracker()
        assertFalse(t.stall(0L, 3_000L))
        assertFalse(t.stall(20_000L, 3_000L))
        t.onSeek(40_000L)
        assertFalse(t.stall(41_000L, 3_000L))
    }

    @Test
    fun `counting starts again after a switch`() {
        val t = RonStallGuard.Tracker()
        t.stall(0L, 3_000L); t.stall(10_000L, 3_000L)
        assertTrue(t.stall(20_000L, 3_000L))
        assertFalse(t.stall(30_000L, 3_000L))
    }
}
