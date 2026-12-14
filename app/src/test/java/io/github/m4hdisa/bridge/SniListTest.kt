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
        // The five that were clean on a home line in Iran on 2026-12-14.
        assertEquals(Warp.MASQUE_SNIS.take(5), bundled.take(5))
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
        val own = Warp.MASQUE_SNIS
        val first = Warp.Names().afterCut(own[0], now)
        assertEquals(own[1], first.current)
        val second = own.dropLast(1).fold(Warp.Names()) { names, name -> names.afterCut(name, now) }
        assertEquals(own.last(), second.current)
        assertEquals(listOf(own.last()), second.clean(now))
        // A tunnel still showing an older name only adds a mark.
        assertEquals(own.last(), second.afterCut(own[0], now).current)
        // All cut: it goes round rather than stopping.
        val third = second.afterCut(own.last(), now)
        assertTrue(third.clean(now).isEmpty())
        assertEquals(own[0], third.current)
        assertEquals(own.size, third.clean(now + 7 * hour).size)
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
        val cut = Warp.MASQUE_SNIS.fold(Warp.Names()) { names, name -> names.afterCut(name, now) }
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
        assertEquals(listOf("torob.com") + Warp.MASQUE_SNIS + listOf("my.example.com", "claude.ai"), listed.map { it.name })
        assertEquals(Warp.Listed("torob.com", true, 1_400L, null), listed.first())
        assertEquals(Warp.Listed("claude.ai", true, null, now - hour), listed.last())
    }

    @Test
    fun `a typed name loses its address parts, and anything else is refused`() {
        assertEquals("torob.com", Warp.typedName(" https://Torob.com/search?q=1 "))
        assertEquals("api.myket.ir", Warp.typedName("api.myket.ir."))
        for (bad in listOf("", "torob", "torob com", "--config", "1.1.1.1", "سایت.com")) assertEquals(bad, null, Warp.typedName(bad))
    }

    @Test
    fun `marks from the versions whose finder failed every name on a phone are dropped`() {
        val old = """{"sni":"openai.com","working":["torob.com"],"cut":{"www.chess.com":$now,"chatgpt.com":$now}}"""
        assertEquals(Warp.Names(working = listOf("torob.com")), Warp.Names.fromJson(old))
        // A name the user picked stays.
        assertEquals(Warp.Names("openai.com", true), Warp.Names.fromJson("""{"sni":"openai.com","chosen":true,"working":[],"cut":{"openai.com":$now}}"""))
    }

    /** Android refuses plain http to anything but the phone itself (network_security_config.xml), and no test on this machine would notice. */
    @Test
    fun `nothing in Bridge asks the internet over plain http`() {
        val plain = File("src/main/java").walk().filter { it.extension == "kt" }.flatMap { f -> f.readLines().map { f.name to it } }
            .filter { (_, line) -> Regex("\"http://(?!127\\.0\\.0\\.1|localhost)[a-z0-9]").containsMatchIn(line) }.toList()
        assertEquals(emptyList<Pair<String, String>>(), plain)
    }

    @Test
    fun `a SOCKS port that doesn't let the request through is no answer`() {
        java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            val asked = java.util.concurrent.LinkedBlockingQueue<String>()
            Thread {
                runCatching {
                    server.accept().use { s ->
                        val input = java.io.DataInputStream(s.inputStream)
                        input.readFully(ByteArray(3))
                        s.outputStream.write(byteArrayOf(5, 0))
                        val head = ByteArray(5).also { input.readFully(it) }
                        asked += String(ByteArray(head[4].toInt()).also { input.readFully(it) }) + ":" + input.readUnsignedShort()
                        s.outputStream.write(byteArrayOf(5, 5, 0, 1, 0, 0, 0, 0, 0, 0))
                    }
                }
            }.start()
            assertFalse(Net.pingThroughSocks(server.localPort))
            // Asked by name, so this network's DNS has no say.
            assertEquals("www.google.com:443", asked.poll(5, java.util.concurrent.TimeUnit.SECONDS))
        }
    }

    /** With BRIDGE_SOCKS, the port of a real Aether tunnel on this machine: the finder's check gets through it. */
    @Test
    fun `a real tunnel answers`() {
        val port = System.getenv("BRIDGE_SOCKS")?.toInt()
        org.junit.Assume.assumeTrue("set BRIDGE_SOCKS to a tunnel's port", port != null)
        assertTrue(Net.pingThroughSocks(port!!))
    }
}
