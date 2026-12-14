package io.github.m4hdisa.bridge

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.util.Base64
import java.util.zip.Deflater

/** FakeIP, Free WARP's place in the config, Aether's command lines and subscription usage. */
class WarpTest {
    private val uuid = "b831381d-6324-4d53-ad4f-8cda48b30811"
    private fun server(i: Int) = "id$i" to ShareLink.parse("vless://$uuid@203.0.113.${i + 1}:443?security=tls&sni=s$i.example.com#S$i")

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

    private fun input(servers: List<Pair<String, ParsedLink>>, selected: String, warpPort: Int? = null, fakeIp: Boolean = true) = BoxInput(
        servers, selected, servers.map { it.first }, true, File("build/rules").absolutePath.replace('\\', '/'),
        null, LocalAccess(9090, "", "secret"), LocalAccess(2080, "user", "pass"),
        warpPort = warpPort, fakeIp = fakeIp, cachePath = File("build/cache.db").absolutePath.replace('\\', '/'),
    )

    @Test
    fun namesGetMadeUpAnswersAtOnce() {
        val built = BoxConfig.build(input(listOf(server(0)), "id0"))
        Configs.write("fakeip", built)
        val c = JSONObject(built.json)
        val dns = c.getJSONObject("dns")
        val fake = dns.getJSONArray("servers").objects().first { it.getString("type") == "fakeip" }
        assertEquals(BoxConfig.FAKE_RANGE, fake.getString("inet4_range"))
        val rules = dns.getJSONArray("rules").objects()
        // Iranian names come first, so they still get real answers from the phone's DNS.
        val fakeAt = rules.indexOfFirst { it.optString("server") == "fake" }
        assertEquals(rules.size - 1, fakeAt)
        assertTrue(rules.take(fakeAt).all { it.optString("server") == "local" })
        // IPv6 comes into the VPN too, as on Windows.
        val tun = c.getJSONArray("inbounds").objects().first { it.getString("type") == "tun" }
        assertEquals(listOf("172.19.0.1/30", "fdfe:dcba:9876::1/126"), (0 until tun.getJSONArray("address").length()).map { tun.getJSONArray("address").getString(it) })
        val cache = c.getJSONObject("experimental").getJSONObject("cache_file")
        assertTrue(cache.getBoolean("store_fakeip"))
        // Iran's address for blocked sites is refused before private addresses go direct.
        val route = c.getJSONObject("route").getJSONArray("rules").objects()
        val reject = route.indexOfFirst { it.optString("action") == "reject" && it.optJSONArray("ip_cidr")?.getString(0) == BoxConfig.IRAN_FAKE_RANGE }
        val private = route.indexOfFirst { it.optBoolean("ip_is_private") }
        assertTrue(reject in 0 until private)
    }

    @Test
    fun withoutFakeIpNamesGetRealAnswers() {
        val c = JSONObject(BoxConfig.build(input(listOf(server(0)), "id0", fakeIp = false)).json)
        assertTrue(c.getJSONObject("dns").getJSONArray("servers").objects().none { it.getString("type") == "fakeip" })
        assertFalse(c.getJSONObject("experimental").getJSONObject("cache_file").getBoolean("store_fakeip"))
    }

    @Test
    fun warpIsASocksHopOutsideAuto() {
        val built = BoxConfig.build(input((0 until 2).map { server(it) }, Warp.ID, warpPort = 41000))
        Configs.write("warp", built)
        val outbounds = JSONObject(built.json).getJSONArray("outbounds").objects().associateBy { it.getString("tag") }
        val warp = outbounds.getValue(BoxConfig.WARP_TAG)
        assertEquals("socks", warp.getString("type"))
        assertEquals(41000, warp.getInt("server_port"))
        assertEquals(BoxConfig.WARP_TAG, built.tags[Warp.ID])
        assertEquals(BoxConfig.WARP_TAG, outbounds.getValue("proxy").getString("default"))
        val auto = outbounds.getValue(AUTO).getJSONArray("outbounds")
        assertFalse((0 until auto.length()).any { auto.getString(it) == BoxConfig.WARP_TAG })
    }

    @Test
    fun warpNeedsNoServerOfYourOwn() {
        val built = BoxConfig.build(input(emptyList(), Warp.ID, warpPort = 41000))
        Configs.write("warp-alone", built)
        val outbounds = JSONObject(built.json).getJSONArray("outbounds").objects().associateBy { it.getString("tag") }
        assertNull(outbounds[AUTO])
        assertEquals(BoxConfig.WARP_TAG, outbounds.getValue("proxy").getString("default"))
    }

    @Test
    fun aetherNeverWaitsForInput() {
        val args = Warp.args(Warp.Method.H2_FRAGMENT, 40000, "/data/warp/aether.toml")
        assertEquals(listOf("--masque", "--h2", "--fragment", "-4", "--masque-sni", "chatgpt.com", "--scan", "turbo", "--quick-reconnect", "--bind", "127.0.0.1:40000", "--config", "/data/warp/aether.toml"), args)
        val psiphon = Warp.args(Warp.Method.H2, 40001, "c", Warp.Psiphon("/lib/libpsiphon.so", 40002, "DE"))
        assertTrue(psiphon.containsAll(listOf("--psiphon", "--psiphon-bin", "/lib/libpsiphon.so", "--psiphon-bind", "127.0.0.1:40002", "--psiphon-region", "DE")))
        assertFalse(psiphon.contains("--exit-loc"))
        assertEquals(listOf("--peer", "162.159.198.1:443"), Warp.args(Warp.Method.H3, 1, "c", peer = "162.159.198.1:443").let { it.subList(it.indexOf("--peer"), it.indexOf("--peer") + 2) })
        assertEquals(listOf("--register", "masque", "--fragment", "--config", "c"), Warp.registerArgs("c", listOf("--fragment")))
        assertEquals(listOf("--register", "masque", "--upstream", "socks5://u:p@127.0.0.1:1", "--config", "c"), Warp.registerArgs("c", upstream = "socks5://u:p@127.0.0.1:1"))
    }

    @Test
    fun aetherLinesAreRead() {
        val line = "[2026-11-07T10:00:00Z INFO  aether::socks] socks5 server listening on 127.0.0.1:40000"
        val text = Warp.message(line)
        assertTrue(Warp.ready(text, 40000))
        assertFalse(Warp.ready(text, 40001))
        assertEquals("IR", Warp.exitCountry("masque exit: 104.28.214.161, IR via FRA, rtt 80ms"))
    }

    @Test
    fun masqueNamesAServerTheFirewallHasntLearned() {
        assertTrue(Warp.args(Warp.Method.H2, 1, "c", sni = "openai.com").containsAll(listOf("--masque-sni", "openai.com")))
        // Bridge's own order, then round again.
        val names = Warp.Names()
        assertEquals("chatgpt.com", names.current)
        assertEquals("openai.com", names.next("chatgpt.com"))
        assertEquals("chatgpt.com", names.next("stackoverflow.com"))
        // Clean names a network test found go first; a bad one is never used.
        val found = Warp.Names(working = listOf("medium.com"))
        assertEquals("medium.com", found.current)
        assertEquals(listOf("medium.com", "chatgpt.com", "openai.com", "stackoverflow.com"), found.order)
        assertEquals("chatgpt.com", Warp.Names(sni = "not a name; rm -rf").current)
        // Kept in Free WARP's folder as JSON.
        val moved = Warp.Names(sni = "openai.com", chosen = true, working = listOf("medium.com"))
        assertEquals(moved, Warp.Names.fromJson(moved.toJson()))
        assertEquals(Warp.Names(), Warp.Names.fromJson("{}"))
        // What Aether says when the firewall cuts a learned name's traffic.
        assertTrue(Warp.STALLED.containsMatchIn("masque: edge accepts control but drops traffic, reconnecting"))
        assertTrue(Warp.STALLED.containsMatchIn("h2 keepalive ping failed: broken pipe"))
        assertFalse(Warp.STALLED.containsMatchIn("socks5 server listening on 127.0.0.1:40000"))
    }

    @Test
    fun locationsAreWarpAloneOrPsiphonInsideIt() {
        // Fastest and Iran are WARP alone; Any country and the countries are Psiphon, as on Windows.
        assertFalse(Warp.usesPsiphon(Warp.FASTEST))
        assertFalse(Warp.usesPsiphon(Warp.IRAN))
        assertTrue(Warp.usesPsiphon(Warp.ANY))
        assertTrue(Warp.usesPsiphon("DE"))
        assertNull(Warp.psiphonRegion(Warp.ANY))
        assertNull(Warp.psiphonRegion(Warp.IRAN))
        assertEquals("JP", Warp.psiphonRegion("JP"))
        assertEquals(listOf("", "auto", "IR", "fast:DE") + Warp.PSIPHON_REGIONS, Warp.LOCATIONS)
        // Something this version doesn't offer is Fastest.
        assertEquals(Warp.FASTEST, Warp.location(null))
        assertEquals(Warp.FASTEST, Warp.location("XX"))
        assertEquals("SG", Warp.location("SG"))
    }

    @Test
    fun germanyAtFullSpeedIsWarpAloneWithItsHandshakeThroughPsiphon() {
        // As on Windows: "fast:DE" is WARP alone, only Germany, and keeps its flag.
        assertEquals("DE", Warp.fullSpeedRegion("fast:DE"))
        assertNull(Warp.fullSpeedRegion("fast:NL"))
        assertNull(Warp.fullSpeedRegion("DE"))
        assertFalse(Warp.usesPsiphon("fast:DE"))
        assertNull(Warp.psiphonRegion("fast:DE"))
        assertEquals("DE", Warp.flagCode("fast:DE"))
        assertEquals("fast:DE", Warp.location("fast:DE"))
        val handoff = Warp.Handoff("/lib/libpsiphon.so", "DE")
        val h3 = Warp.args(Warp.Method.H3, 40000, "c.toml", handoff = handoff)
        val at = h3.indexOf("--handshake-via")
        assertEquals(listOf("--handshake-via", "DE", "--psiphon-bin", "/lib/libpsiphon.so"), h3.subList(at, at + 4))
        // Only HTTP/3 can move its handshake, and never beside Psiphon inside WARP.
        assertFalse("--handshake-via" in Warp.args(Warp.Method.H2, 40000, "c.toml", handoff = handoff))
        assertFalse("--handshake-via" in Warp.args(Warp.Method.H3, 40000, "c.toml", Warp.Psiphon("/p", 40001, "DE"), handoff = handoff))
    }

    private fun shareLink(identity: String): String {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        deflater.setInput(identity.toByteArray())
        deflater.finish()
        val buffer = ByteArray(8192)
        val n = deflater.deflate(buffer)
        deflater.end()
        return "${Warp.SHARE_SCHEME}?m=auto&a=" + Base64.getUrlEncoder().withoutPadding().encodeToString(buffer.copyOf(n)) + "#Starter"
    }

    @Test
    fun starterAccountsAreReadWithoutTrustingThem() {
        val identity = "device_id = \"d\"\naccess_token = \"t\"\ncert_pem = \"\"\"x\"\"\"\nkey_pem = \"\"\"y\"\"\"\n"
        assertEquals(identity, Warp.identityOf(shareLink(identity)))
        for (bad in listOf(identity + "evil = 1\n", "device_id = \"d\"\n")) {
            try {
                Warp.identityOf(shareLink(bad))
                fail("accepted: $bad")
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    @Test
    fun configsFindTheirCountry() {
        assertEquals("DE", Regions.guess("🇩🇪 Germany Reality"))
        assertEquals("NL", Regions.guess("Amsterdam xhttp"))
        assertEquals("FI", Regions.guess("سرور فنلاند ۲"))
        assertEquals("GB", Regions.guess("UK-3 | ws"))
        assertEquals("TR", Regions.guess("TR-1"))
        assertNull(Regions.guess("Public 7"))
        assertNull(Regions.guess("ME server"))
        assertEquals("DE", Server("i", "Public 1", "x", exit = "DE").country)
    }

    @Test
    fun withoutFakeIpOldMadeUpAddressesAreRefused() {
        val c = JSONObject(BoxConfig.build(input(listOf(server(0)), "id0", fakeIp = false)).json)
        val route = c.getJSONObject("route").getJSONArray("rules").objects()
        assertTrue(route.any { it.optString("action") == "reject" && it.optJSONArray("ip_cidr")?.getString(0) == BoxConfig.FAKE_RANGE })
        val on = JSONObject(BoxConfig.build(input(listOf(server(0)), "id0", fakeIp = true)).json)
        assertTrue(on.getJSONObject("route").getJSONArray("rules").objects().none { it.optJSONArray("ip_cidr")?.getString(0) == BoxConfig.FAKE_RANGE })
    }

    @Test
    fun theGatewayThatWorkedLastTimeIsUsedAgain() {
        assertTrue(Warp.isGateway("162.159.198.1:443"))
        assertFalse(Warp.isGateway("1.2.3.4:443"))
        assertEquals("162.159.198.131:443", Warp.gateway("[+] using cloudflare edge 162.159.198.131:443"))
        assertTrue(Warp.args(Warp.Method.H2, 1, "c", peer = "188.114.97.3:443").containsAll(listOf("--peer", "188.114.97.3:443", "--quick-reconnect")))
    }

    @Test
    fun panelInfoConfigsBecomeTheSubscriptionsUsage() {
        assertTrue(SubInfo.isInfo("16423-📊139.70GB Left-🕐expiredAt 26Days"))
        assertTrue(SubInfo.isInfo("۲۶ روز باقیمانده"))
        assertTrue(SubInfo.isInfo("حجم: ۵۰ گیگ باقی‌مانده"))
        assertFalse(SubInfo.isInfo("Germany Reality"))
        assertFalse(SubInfo.isInfo("🇩🇪 DE-2 | ws"))
        val real = "vless://$uuid@203.0.113.1:443?security=tls#Germany"
        val info = "vless://$uuid@0.0.0.0:1?security=tls#" + java.net.URLEncoder.encode("📊139.70GB Left-🕐expiredAt 26Days", "UTF-8").replace("+", "%20")
        val (kept, usage) = SubInfo.split(listOf(info, real))
        assertEquals(listOf(real), kept)
        assertEquals((139.70 * 1024 * 1024 * 1024).toLong(), usage!!.remaining)
        assertTrue(usage.expire > System.currentTimeMillis() / 1000 + 25 * 86_400)
        // A list of nothing but such names keeps them: they may be real servers.
        assertEquals(listOf(info), SubInfo.split(listOf(info)).first)
    }

    @Test
    fun subscriptionUsage() {
        val u = Usage.parse("upload=1000; download=2000; total=10737418240; expire=1893456000")!!
        assertEquals(3000L, u.used)
        assertEquals(10737418240L, u.total)
        assertEquals(1893456000L, u.expire)
        assertNull(Usage.parse(""))
        assertNull(Usage.parse("upload=0; download=0; total=0; expire=0"))
        val kept = Subscription("s", "https://x", "X", usage = u)
        assertEquals(kept, Subscription.fromJson(kept.toJson()))
    }
}
