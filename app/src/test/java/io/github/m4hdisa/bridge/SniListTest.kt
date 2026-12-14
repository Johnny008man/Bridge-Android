package io.github.m4hdisa.bridge

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The server names from Bridge's public list, and passing over the ones the firewall cut. */
class SniListTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L
    private val list = (1..20).joinToString("\n") { "site$it.example.com" }

    private fun page(body: String, code: Int = 200) = Page(code, emptyMap(), body)

    @Test
    fun `only host names are read from a list`() {
        assertEquals(listOf("torob.com", "alibaba.ir"), SniList.parse("# names\r\nTorob.com\r\n\n--config /etc/x\nalibaba.ir\ntorob.com\nnot a name\n"))
        assertEquals(SniList.MAX, SniList.parse((1..900).joinToString("\n") { "s$it.example.com" }).size)
    }

    @Test
    fun `the copy in the app is a short, mixed list that starts with the names that worked in Iran`() {
        val bundled = SniList.parse(File("src/main/assets/${SniList.ASSET}").readText())
        assertTrue("${bundled.size}", bundled.size in 80..160)
        assertEquals(Warp.MASQUE_SNIS, bundled.take(3))
        // Each kind is near the top, so a batch or two already tries them all.
        val first = bundled.take(18)
        assertTrue(first.any { it.endsWith(".ir") && it.count { c -> c == '.' } == 1 })
        assertTrue(first.containsAll(listOf("torob.com", "api.myket.ir", "cdn.jabama.com", "www.coursera.org")))
    }

    @Test
    fun `the CDN is asked when GitHub is filtered, and a filter's page isn't taken for the list`() {
        val dir = folder.newFolder()
        val asked = mutableListOf<String>()
        assertEquals(20, SniList.refresh(dir) { url -> asked += url; if ("github" in url) page("<html>peyvandha.ir</html>") else page(list) })
        assertEquals(SniList.URLS, asked)
        assertEquals("site1.example.com", SniList.load(dir) { "bundled.example.com" }.first())
        assertTrue(SniList.isFresh(dir))
        assertFalse(SniList.isFresh(dir, System.currentTimeMillis() + SniList.FRESH_MS + 1))
        // A day it can't be fetched keeps the old one.
        assertThrows(IOException::class.java) { SniList.refresh(dir) { throw IOException("reset") } }
        assertEquals(20, SniList.load(dir) { "" }.size)
    }

    @Test
    fun `without a fetched list the app's own copy is used`() {
        assertEquals(listOf("bundled.example.com"), SniList.load(folder.newFolder()) { "bundled.example.com" })
    }

    @Test
    fun `the finder leaves out names cut lately and so goes further down the list`() {
        val names = Warp.Names(working = listOf("site5.example.com"), cut = mapOf("site1.example.com" to now - hour, "site2.example.com" to now - 7 * hour))
        val pool = SniList.pool(names, SniList.parse(list), now)
        assertEquals("site5.example.com", pool.first())
        assertFalse("site1.example.com" in pool)
        assertTrue("site2.example.com" in pool)
        assertEquals(pool.distinct(), pool)
        // Everything cut: all of them get another go.
        val all = SniList.pool(Warp.Names(), SniList.parse(list), now)
        assertEquals(all, SniList.pool(Warp.Names(cut = all.associateWith { now }), SniList.parse(list), now))
    }

    @Test
    fun `a name that was cut is passed over for six hours`() {
        val first = Warp.Names().afterCut("chatgpt.com", now)
        assertEquals("openai.com", first.current)
        val second = first.afterCut("openai.com", now)
        assertEquals("stackoverflow.com", second.current)
        assertEquals(listOf("stackoverflow.com"), second.clean(now))
        // A tunnel still showing an older name only adds a mark.
        assertEquals("stackoverflow.com", second.afterCut("chatgpt.com", now).current)
        // All cut: it goes round rather than stopping.
        val third = second.afterCut("stackoverflow.com", now)
        assertTrue(third.clean(now).isEmpty())
        assertEquals("chatgpt.com", third.current)
        assertEquals(3, third.clean(now + 7 * hour).size)
        assertEquals(third, Warp.Names.fromJson(third.toJson()))
    }

    @Test
    fun `a name is blamed only for a tunnel that died soon, and with Psiphon only after a stall`() {
        assertTrue(Warp.blamesName(20_000, withPsiphon = false, stalled = false))
        assertFalse(Warp.blamesName(Warp.CUT_WITHIN_MS, withPsiphon = false, stalled = true))
        assertFalse(Warp.blamesName(20_000, withPsiphon = true, stalled = false))
        assertTrue(Warp.blamesName(20_000, withPsiphon = true, stalled = true))
    }

    @Test
    fun `names the finder found take over from one that was cut`() {
        val cut = Warp.Names().afterCut("chatgpt.com", now).afterCut("openai.com", now).afterCut("stackoverflow.com", now)
        val after = cut.found(listOf("torob.com"), tested = listOf("torob.com", "alibaba.ir"), now = now)
        assertEquals("torob.com", after.current)
        assertTrue(after.recentlyCut("alibaba.ir", now))
        assertFalse(after.recentlyCut("torob.com", now))
    }

    @Test
    fun `a picked name is used until the user goes back to automatic`() {
        val found = Warp.Names().found(listOf("torob.com", "alibaba.ir"), tested = listOf("torob.com", "alibaba.ir"), now = now, took = mapOf("torob.com" to 1_400L, "alibaba.ir" to 2_100L))
        val picked = found.pick("alibaba.ir", now)
        assertEquals("alibaba.ir", picked.current)
        assertTrue(picked.chosen)
        // Automatic takes the best clean name, not one that was cut.
        assertEquals("torob.com", picked.pick(null, now).current)
        assertFalse(picked.pick(null, now).chosen)
        assertEquals("alibaba.ir", found.afterCut("torob.com", now).pick(null, now).current)
        // A picked name the firewall cuts gives way to a clean one.
        assertEquals("torob.com", picked.afterCut("alibaba.ir", now).current)
        assertFalse(picked.afterCut("alibaba.ir", now).chosen)
        assertEquals(picked, Warp.Names.fromJson(picked.toJson()))
    }

    @Test
    fun `the SNI page lists clean names first and cut ones last`() {
        val names = Warp.Names(working = listOf("torob.com", "claude.ai"), cut = mapOf("claude.ai" to now - hour, "never.example.com" to now - hour), took = mapOf("torob.com" to 1_400L)).pick("my.example.com", now)
        val listed = names.listed(now)
        assertEquals(listOf("torob.com", "chatgpt.com", "openai.com", "stackoverflow.com", "my.example.com", "claude.ai"), listed.map { it.name })
        assertEquals(Warp.Listed("torob.com", true, 1_400L, null), listed.first())
        assertEquals(Warp.Listed("claude.ai", true, null, now - hour), listed.last())
    }

    @Test
    fun `a typed name loses its address parts, and anything else is refused`() {
        assertEquals("torob.com", Warp.typedName(" https://Torob.com/search?q=1 "))
        assertEquals("api.myket.ir", Warp.typedName("api.myket.ir."))
        for (bad in listOf("", "torob", "torob com", "--config", "1.1.1.1", "سایت.com")) assertEquals(bad, null, Warp.typedName(bad))
    }
}
