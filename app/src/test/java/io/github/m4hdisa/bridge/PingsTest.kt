package io.github.m4hdisa.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules Windows 0.8.2 brought: pings tried twice, lists by ping, Firefox pings kept, the SNI finder's result. */
class PingsTest {
    @Test
    fun `the lower of two tries counts, and only two misses fail`() {
        assertEquals(84, Pings.best(listOf(312, 84)))
        assertEquals(97, Pings.best(listOf(DELAY_FAILED, 97)))
        assertEquals(DELAY_FAILED, Pings.best(listOf(DELAY_FAILED, DELAY_FAILED)))
    }

    @Test
    fun `lists go by ping, then untested, then failed, otherwise as they came`() {
        val list = listOf("a" to null, "b" to 412, "c" to -1, "d" to 84, "e" to null, "f" to 84, "g" to -1)
        assertEquals(listOf("d", "f", "b", "a", "e", "c", "g"), Pings.byPing(list) { it.second }.map { it.first })
    }

    @Test
    fun `Firefox locations keep the last ping the core forgot`() {
        val locations = listOf(Fox.Location("DE", "Germany", null, null), Fox.Location("NL", "Netherlands", null, 118), Fox.Location("FR", "France", null, null))
        val (shown, keep) = Fox.withSavedPings(locations, mapOf("DE" to 96, "NL" to 140))
        assertEquals(listOf(96, 118, null), shown.map { it.pingMs })
        assertEquals(mapOf("DE" to 96, "NL" to 118), keep)
    }

    @Test
    fun `the SNI finder's names go first and take over from one that failed`() {
        val before = Warp.Names(sni = "chatgpt.com", working = listOf("openai.com", "claude.ai"))
        val after = before.found(listOf("medium.com", "poe.com"), tested = listOf("chatgpt.com", "openai.com", "medium.com", "poe.com"))
        assertEquals("medium.com", after.current)
        // claude.ai wasn't tested this time, so it stays known; openai.com was and failed.
        assertEquals(listOf("medium.com", "poe.com", "claude.ai"), after.working)
        assertFalse(after.chosen)
    }

    @Test
    fun `a name the user picked that still works stays`() {
        val before = Warp.Names(sni = "openai.com", chosen = true)
        val after = before.found(listOf("medium.com", "openai.com"), tested = listOf("medium.com", "openai.com"))
        assertEquals("openai.com", after.current)
        assertTrue(after.chosen)
    }

    @Test
    fun `nothing found only drops the names that failed`() {
        val before = Warp.Names(working = listOf("openai.com", "claude.ai"))
        val after = before.found(emptyList(), tested = listOf("openai.com"))
        assertEquals(listOf("claude.ai"), after.working)
    }

    @Test
    fun `the finder uses the Windows settings`() {
        assertEquals(16, Warp.SCREEN_PARALLEL)
        assertEquals(4_000, Warp.SCREEN_MS)
        assertEquals(6, Warp.FINDER_PARALLEL)
        assertEquals(30_000L, Warp.FINDER_NAME_MS)
        assertEquals(4, Warp.FINDER_ENOUGH)
        assertTrue(Warp.SNI_FINDER_POOL.all { Warp.isHostName(it) })
        assertEquals(Warp.MASQUE_SNIS, Warp.SNI_FINDER_POOL.take(Warp.MASQUE_SNIS.size))
    }

    @Test
    fun `the finder also tries the Iranian sites Cloudflare serves, once each`() {
        assertEquals(16, Warp.IRANIAN_SNIS.size)
        assertTrue(Warp.SNI_FINDER_POOL.containsAll(Warp.IRANIAN_SNIS))
        assertEquals(Warp.SNI_FINDER_POOL.distinct(), Warp.SNI_FINDER_POOL)
        assertTrue(Warp.SNI_FINDER_POOL.indexOf("torob.com") > Warp.SNI_FINDER_POOL.indexOf("unpkg.com"))
    }
}
