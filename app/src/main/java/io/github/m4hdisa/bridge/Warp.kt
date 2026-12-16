package io.github.m4hdisa.bridge

import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

/**
 * The built-in free WARP server, run by the Aether core (AGPL-3.0, by CluvexStudio:
 * https://github.com/CluvexStudio/Aether), as on Windows (src/main/warp.ts there). Aether finds a
 * Cloudflare WARP gateway this network lets through and serves the tunnel as a local SOCKS5
 * proxy; sing-box reaches it as a SOCKS hop:
 *   app -> VPN -> sing-box -> socks 127.0.0.1 -> Aether -> Cloudflare WARP
 * This file has no Android in it, so unit tests can check it; WarpRunner runs Aether.
 */
object Warp {
    /** The id Free WARP is selected by; it is not in the server list. */
    const val ID = "warp"

    fun isWarp(id: String) = id == ID

    /** Aether's WARP account, kept beside --config. Kept for good: Cloudflare limits new sign-ups. */
    const val IDENTITY_FILE = "aether-masque.toml"

    /** Beside the account while it is a public starter one, until the user's own replaces it. */
    const val STARTER_MARK = "starter-account"

    const val SHARE_SCHEME = "bridge://warp"

    /** Starter accounts, made every day outside Iran by Bridge-configs: GitHub, then a CDN for networks where GitHub's file host is filtered. */
    val STARTER_LIST = listOf(
        "https://raw.githubusercontent.com/m4hdisa/Bridge-configs/main/warp.txt",
        "https://cdn.jsdelivr.net/gh/m4hdisa/Bridge-configs@main/warp.txt",
    )

    /** The countries offered for Psiphon's exit. Psiphon decides which it really has at any time. */
    val PSIPHON_REGIONS = listOf("DE", "NL", "GB", "FR", "SE", "FI", "CH", "AT", "CA", "US", "JP", "SG")

    // Free WARP's location, one setting: Fastest and Iran are WARP alone; "Any country" and the
    // countries are Psiphon carried inside WARP, leaving from there. The same values as Windows.
    const val FASTEST = ""
    const val IRAN = "IR"
    const val ANY = "auto"

    /**
     * An exit abroad at full speed (Aether's --handshake-via): only the HTTP/3 handshake goes
     * through Psiphon in that country, then the same tunnel moves to the user's own line, and
     * Cloudflare keeps the country it saw at the handshake. From Iran, which lands on Cloudflare's
     * Frankfurt node, only Germany works. Needs UDP. The same values as Windows (WARP_FULL_SPEED).
     */
    const val FULL_SPEED = "fast:"
    val FULL_SPEED_REGIONS = listOf("DE")

    /** The country of a full-speed exit, or null for any other location. */
    fun fullSpeedRegion(location: String): String? =
        location.takeIf { it.startsWith(FULL_SPEED) }?.removePrefix(FULL_SPEED)?.takeIf { it in FULL_SPEED_REGIONS }

    /** Every location in the order offered: the two that pick for you, then Iran, Germany at full speed, then Psiphon's countries. */
    val LOCATIONS = listOf(FASTEST, ANY, IRAN) + FULL_SPEED_REGIONS.map { FULL_SPEED + it } + PSIPHON_REGIONS

    /** Whether this location leaves through Psiphon carried inside WARP. */
    fun usesPsiphon(location: String): Boolean = location != FASTEST && location != IRAN && fullSpeedRegion(location) == null

    /** The country a location's flag shows: a full-speed exit's own, else the location. */
    fun flagCode(location: String): String = fullSpeedRegion(location) ?: location

    /** The country asked of Psiphon for a location, or null for any. */
    fun psiphonRegion(location: String): String? = location.takeIf { usesPsiphon(it) && it != ANY }

    /** A stored location, or Fastest for one this version doesn't offer. */
    fun location(stored: String?): String = stored?.takeIf { it in LOCATIONS } ?: FASTEST

    /** Aether's Android builds need Android 10. */
    const val MIN_SDK = 29

    enum class Method(val args: List<String>, val label: String) {
        H3(listOf("--masque", "--h3", "-4"), "MASQUE over HTTP/3"),
        H2(listOf("--masque", "--h2", "-4"), "MASQUE over HTTP/2"),
        H2_FRAGMENT(listOf("--masque", "--h2", "--fragment", "-4"), "HTTP/2 + fragment"),
        H2_IPV6(listOf("--masque", "--h2", "-6"), "HTTP/2 over IPv6"),
    }

    // Two hops (WARP in WARP) are gone: from Iran they still mostly got an Iranian exit, and a
    // country is now Psiphon's job. Every connect races all four ways above.

    class Psiphon(val bin: String, val port: Int, val region: String?)

    /** An exit abroad at full speed (see FULL_SPEED): Psiphon's program and the country for the handshake. */
    class Handoff(val bin: String, val region: String)

    /** One attempt's command line. Every question Aether could ask has a flag here, so it never waits for input. */
    fun args(method: Method, port: Int, configFile: String, psiphon: Psiphon? = null, peer: String? = null, sni: String = MASQUE_SNIS[0], handoff: Handoff? = null): List<String> = buildList {
        addAll(method.args)
        // The server name in MASQUE's ClientHello (see MASQUE_SNIS).
        addAll(listOf("--masque-sni", sni))
        // A gateway that worked last time: no scan.
        if (peer != null) addAll(listOf("--peer", peer))
        // Stop at the first gateway that passes real traffic.
        add("--scan")
        add("turbo")
        add("--quick-reconnect")
        add("--bind")
        add("127.0.0.1:$port")
        add("--config")
        add(configFile)
        if (psiphon != null) {
            addAll(listOf("--psiphon", "--psiphon-bin", psiphon.bin, "--psiphon-bind", "127.0.0.1:${psiphon.port}"))
            psiphon.region?.let { addAll(listOf("--psiphon-region", it)) }
        }
        // Full speed abroad: only the handshake goes through Psiphon in the region, and it moves to
        // this line by QUIC connection migration, so only HTTP/3 can. Aether then refuses an exit
        // anywhere else by itself.
        if (handoff != null && method == Method.H3 && psiphon == null) addAll(listOf("--handshake-via", handoff.region, "--psiphon-bin", handoff.bin))
    }

    /** Creates the account once, before parallel attempts would each try to make their own. `upstream` is a socks5:// URL. */
    fun registerArgs(configFile: String, extra: List<String> = emptyList(), upstream: String? = null): List<String> =
        listOf("--register", "masque") + extra + (upstream?.let { listOf("--upstream", it) } ?: emptyList()) + listOf("--config", configFile)

    private val LINE = Regex("^\\[\\S+\\s+(TRACE|DEBUG|INFO|WARN|ERROR)\\s+[^\\]]*\\]\\s*(.*)$")

    /** Aether prints "[time LEVEL target] message"; returns the message alone. */
    fun message(line: String): String = LINE.find(line)?.groupValues?.get(2) ?: line.trim()

    /** Aether binds its port at once but serves only when the tunnel works; this line says so. Gool prints it first for an inner port, so the port must match. */
    fun ready(text: String, port: Int): Boolean = text.contains("socks5 server listening on 127.0.0.1:$port")

    /** The exit country ("masque exit: 104.28.214.161, IR via FRA, ..."). */
    fun exitCountry(text: String): String? = Regex("\\bexit: \\S+, ([A-Z]{2}) via ").find(text)?.groupValues?.get(1)

    /** The Cloudflare gateway Aether connects to ("[+] using cloudflare edge 162.159.198.131:443"). */
    fun gateway(text: String): String? =
        Regex("using cloudflare edge (\\S+:\\d+)").find(text)?.groupValues?.get(1)

    /** Only Cloudflare's WARP ranges can be a gateway, so a saved one can't point anywhere else. */
    fun isGateway(peer: String): Boolean {
        val v4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3}):(\\d{1,5})$").find(peer)
        if (v4 != null) {
            val (a, b, c, d, port) = v4.destructured.toList().map { it.toInt() }
            if (c > 255 || d > 255 || port !in 1..65535) return false
            return (a == 162 && b == 159) || (a == 188 && b == 114 && c in 96..111)
        }
        return Regex("^\\[2606:4700:[0-9a-fA-F:]+\\]:(\\d{1,5})$").find(peer)?.groupValues?.get(1)?.toInt() in 1..65535
    }

    val NO_IPV6 = Regex("host has no IPv6 route")

    /**
     * Server names MASQUE can put in its ClientHello, in the order Bridge tries them, in place of
     * Aether's www.cloudflare.com. Since December 2026 Iran's firewall lets an HTTP/2 MASQUE tunnel
     * that names www.cloudflare.com connect, then drops its traffic within seconds. When it learns
     * the one in use, Bridge moves on to the next. First the five that Windows' finder found clean on
     * a home line in Iran on 2026-12-14, when chatgpt.com and openai.com no longer were; those
     * two had carried traffic on TCI a week before.
     */
    val MASQUE_SNIS = listOf("www.chess.com", "nodejs.org", "www.riotgames.com", "www.hubspot.com", "stackoverflow.com", "chatgpt.com", "openai.com")

    /**
     * Iranian sites that Cloudflare serves at the WARP addresses (checked 2026-12-14: 16 of about
     * 150 popular Iranian sites; the rest are on ArvanCloud or Iranian servers, so they can't carry
     * a tunnel). The firewall may let a home-grown name through where it cuts foreign ones. The
     * same list as Windows (IRANIAN_SNIS in src/main/warp.ts).
     */
    val IRANIAN_SNIS = listOf(
        "torob.com", "alibaba.ir", "sheypoor.com", "myket.ir", "technolife.ir", "jabama.com", "ninisite.com", "tgju.org",
        "footballi.net", "blogfa.com", "p30download.ir", "beytoote.com", "parspack.com", "hamyarwp.com", "dgkala.com", "exir.io",
    )

    /**
     * The SNI finder's list when there is no other, much as on Windows (SNI_FINDER_POOL in src/main/warp.ts): Bridge's
     * own names, then sites served by Cloudflare that Iran's firewall may keep open. A quick TLS
     * check at a WARP address drops the ones Cloudflare doesn't serve or the firewall resets; only
     * the rest get a real tunnel. Names that were cut on TCI are left out.
     */
    val SNI_FINDER_POOL = (MASQUE_SNIS + listOf(
        "claude.ai", "www.perplexity.ai", "medium.com", "www.coursera.org", "www.indeed.com", "hcaptcha.com", "www.zendesk.com",
        "www.fiverr.com", "unpkg.com",
    ) + IRANIAN_SNIS + listOf(
        "auth.openai.com", "cdn.openai.com", "platform.openai.com", "sora.com", "superuser.com",
        "serverfault.com", "askubuntu.com", "stackexchange.com", "math.stackexchange.com", "www.namecheap.com", "www.npmjs.com",
        "www.hubspot.com", "www.udemy.com", "www.patreon.com", "www.glassdoor.com", "www.wattpad.com", "www.grammarly.com",
        "character.ai", "poe.com", "www.mediafire.com", "www.crunchyroll.com", "www.khanacademy.org", "www.duolingo.com", "www.deepl.com",
    )).distinct()

    /** A WARP address the finder's TLS check goes to. */
    const val FINDER_ADDRESS = "162.159.198.1"

    /** The quick TLS check: how long a name gets, and how many at once (a handshake that works takes well under a second). */
    const val SCREEN_MS = 4_000
    const val SCREEN_PARALLEL = 16

    /** The finder's tunnels: how many at once, how long one may take to connect, and how many clean names are enough. */
    const val FINDER_PARALLEL = 6
    const val FINDER_NAME_MS = 30_000L
    const val FINDER_ENOUGH = 4

    /** The firewall cuts a tunnel with a name it has learned within about 20 s, so each is kept busy this long. */
    const val PROBE_MS = 30_000L
    const val PROBE_EVERY_MS = 5_000L

    /** The user's own names: how many real-tunnel checks run at once. */
    const val BATCH_PARALLEL = 4

    /** The finder stops here with what it has; the next run goes on with the names it didn't get to. */
    const val FINDER_MAX_MS = 8 * 60 * 1000L

    /** A name the firewall cut is passed over for this long, while others are left. */
    const val CUT_FORGET_MS = 6 * 60 * 60 * 1000L

    /** When this few clean names are left, Bridge looks for new ones in the background, at most this often. As on Windows. */
    const val SNI_RESERVE = 1
    const val SNI_SEARCH_EVERY_MS = 30 * 60 * 1000L

    /** A tunnel that stops carrying traffic this soon after connecting was cut for its name. */
    const val CUT_WITHIN_MS = 3 * 60 * 1000L

    /**
     * Whether a tunnel that stopped carrying traffic `livedMs` after connecting was cut for its name.
     * With Psiphon in it the fault may be Psiphon's, and a full-speed exit's handshake, made through
     * Psiphon, never shows the name on the user's own line: then only once Aether saw a stall too.
     * As on Windows.
     */
    fun blamesName(livedMs: Long, withPsiphon: Boolean, stalled: Boolean): Boolean = livedMs < CUT_WITHIN_MS && (!withPsiphon || stalled)

    /** After a failed connect, the finder doesn't run again sooner than this. */
    const val FINDER_AFTER_FAILURE_MS = 5 * 60 * 1000L

    /** Aether's log when a tunnel that was carrying traffic loses it; Aether then reconnects with the same name, forever. */
    val STALLED = Regex("edge accepts control but drops traffic|keepalive ping failed")

    /** This many stalls within STALL_WINDOW_MS make Bridge move to the next server name. */
    const val STALLS_TO_SWITCH = 2
    const val STALL_WINDOW_MS = 120_000L

    private val HOST_NAME = Regex("^(?=.{4,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}$", RegexOption.IGNORE_CASE)

    /** A plain host name such as chatgpt.com: what may go in the ClientHello. */
    fun isHostName(name: String): Boolean = HOST_NAME.matches(name)

    /**
     * Which server name MASQUE uses, kept in Free WARP's folder: the one Bridge moved to or the
     * user picked (`chosen`), names a network test found clean, tried first, when the firewall
     * last cut a name (`cut`), and how long a clean one took to connect (`took`, in ms).
     */
    data class Names(
        val sni: String? = null,
        val chosen: Boolean = false,
        val working: List<String> = emptyList(),
        val cut: Map<String, Long> = emptyMap(),
        val took: Map<String, Long> = emptyMap(),
    ) {
        /** The name to use now: the one picked or moved to, else the first clean one, else Bridge's first. */
        val current: String get() = sni?.takeIf { isHostName(it) } ?: working.firstOrNull { isHostName(it) } ?: MASQUE_SNIS[0]

        /** The names to move through, in order: the clean ones a test found, then Bridge's own. */
        val order: List<String> get() = (working.filter { isHostName(it) } + MASQUE_SNIS).distinct()

        fun recentlyCut(name: String, now: Long = System.currentTimeMillis()): Boolean = cut[name]?.let { now - it < CUT_FORGET_MS } == true

        /** The names to move through that the firewall hasn't cut lately. */
        fun clean(now: Long = System.currentTimeMillis()): List<String> = order.filter { !recentlyCut(it, now) }

        /** The next name after `from` that wasn't cut lately, one a test found clean if there is any; when every one was cut, simply the next. */
        fun next(from: String, now: Long = System.currentTimeMillis()): String {
            val all = order
            val start = all.indexOf(from)
            val round = (1..all.size).map { all[(start + it) % all.size] }
            val clean = round.filter { it != from && !recentlyCut(it, now) }
            return clean.firstOrNull { it in working } ?: clean.firstOrNull() ?: round.first()
        }

        /** The user's own choice, or null to leave it to Bridge: then the best clean name is used. */
        fun pick(name: String?, now: Long = System.currentTimeMillis()): Names =
            if (name != null) copy(sni = name, chosen = true) else copy(sni = clean(now).firstOrNull() ?: order.first(), chosen = false)

        /** What the SNI page lists: the names known here, the clean ones a test found first and those cut lately last. */
        fun listed(now: Long = System.currentTimeMillis()): List<Listed> = (order + current).distinct()
            .map { Listed(it, it in working, took[it], cut[it]?.takeIf { _ -> recentlyCut(it, now) }) }
            .sortedBy { if (it.cutAt != null) 2 else if (it.works) 0 else 1 }

        /** `names` marked as cut now, `works` cleared, and marks that are too old dropped. */
        private fun marks(names: List<String>, works: List<String>, now: Long): Map<String, Long> =
            cut.filter { (n, at) -> now - at < CUT_FORGET_MS && n !in works } + names.associateWith { now }

        /** The firewall cut a tunnel with `name`: if it is the one in use, the next clean one takes over, even from a name the user picked. */
        fun afterCut(name: String, now: Long = System.currentTimeMillis()): Names {
            val marked = copy(cut = marks(listOf(name), emptyList(), now))
            // Another tunnel, or the finder, already moved on.
            if (current != name) return marked
            return marked.copy(sni = marked.next(name, now), chosen = false)
        }

        /**
         * After the SNI finder: `working` (best first) are the names a real tunnel carried, out of
         * `tested`. They go first, then the clean names known before that this run didn't test. The
         * name in use stays if it still works, or wasn't tested and wasn't cut lately; otherwise the best that works takes
         * over. As on Windows (save() in diagnoseWarp).
         */
        fun found(working: List<String>, tested: List<String>, now: Long = System.currentTimeMillis(), took: Map<String, Long> = emptyMap()): Names {
            val marks = marks(tested.filter { it !in working }, working, now)
            if (working.isEmpty()) return copy(working = this.working.filter { it !in tested }, cut = marks)
            val cur = current
            val keep = cur in working || (cur !in tested && !recentlyCut(cur, now))
            val known = this.working.filter { it !in tested && it !in working }
            val all = working + known
            return Names(if (keep) cur else working.first(), keep && chosen, all, marks, (this.took + took).filterKeys { it in all })
        }

        fun toJson(): String = org.json.JSONObject().apply {
            put("v", VERSION)
            sni?.let { put("sni", it) }
            if (chosen) put("chosen", true)
            put("working", org.json.JSONArray(working))
            if (cut.isNotEmpty()) put("cut", org.json.JSONObject(cut))
            if (took.isNotEmpty()) put("took", org.json.JSONObject(took))
        }.toString()

        companion object {
            private const val VERSION = 2

            /**
             * Before version 2 the finder's own check never worked on a phone, so it marked clean names
             * as cut and moved on from them: only what the user picked and what worked is read from those.
             */
            fun fromJson(text: String): Names {
                val o = org.json.JSONObject(text)
                val working = o.optJSONArray("working")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
                fun numbers(key: String) = o.optJSONObject(key)?.let { c -> c.keys().asSequence().filter { isHostName(it) }.associateWith { c.optLong(it) } }.orEmpty()
                val chosen = o.optBoolean("chosen")
                val sound = o.optInt("v", 1) >= VERSION
                return Names(o.optString("sni").ifEmpty { null }.takeIf { sound || chosen }, chosen, working.filter { isHostName(it) }, if (sound) numbers("cut") else emptyMap(), numbers("took"))
            }
        }
    }

    /** One server name on the SNI page: whether a test on this network found it clean and how quickly it connected, or when the firewall cut it. */
    data class Listed(val name: String, val works: Boolean, val tookMs: Long?, val cutAt: Long?)

    /** What the user typed as a server name, as a plain host name, or null if it isn't one. A pasted address loses its https:// and path. */
    fun typedName(text: String): String? =
        text.trim().lowercase().substringAfter("://").substringBefore('/').removeSuffix(".").takeIf { isHostName(it) }

    private val IDENTITY_FIELDS = setOf(
        "device_id", "access_token", "cert_pem", "key_pem", "cert_issued_at", "ipv4", "ipv6", "wg_private_key",
        "wg_peer_public_key", "client_id", "organization", "gateway_proxy", "assigned_endpoint",
    )
    private const val MAX_IDENTITY_BYTES = 8192

    /** Throws unless `text` is a plain Aether account file: only its own fields, with its keys. */
    fun checkIdentity(text: String) {
        val keys = text.lines().mapNotNull { Regex("^([a-z0-9_]+)\\s*=").find(it)?.groupValues?.get(1) }
        keys.firstOrNull { it !in IDENTITY_FIELDS }?.let { throw IllegalArgumentException("This link's WARP account has an unknown field ($it)") }
        for (field in listOf("device_id", "access_token", "cert_pem", "key_pem")) {
            require(field in keys) { "This link's WARP account is missing $field" }
        }
    }

    /** The WARP account inside a Bridge WARP link (the starter list holds them), read without trusting it. */
    fun identityOf(link: String): String {
        val body = link.substringBefore('#')
        require(body.startsWith("$SHARE_SCHEME?")) { "Not a Bridge WARP link" }
        val account = body.removePrefix("$SHARE_SCHEME?").split('&')
            .firstOrNull { it.startsWith("a=") }?.removePrefix("a=")
            ?: throw IllegalArgumentException("This WARP link has no account")
        val identity = inflateRaw(Base64Text.decodeBytes(java.net.URLDecoder.decode(account, "UTF-8")))
        checkIdentity(identity)
        return identity
    }

    private fun inflateRaw(bytes: ByteArray): String {
        val inflater = Inflater(true)
        try {
            inflater.setInput(bytes)
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (!inflater.finished()) {
                val n = inflater.inflate(buffer)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                out.write(buffer, 0, n)
                require(out.size() <= MAX_IDENTITY_BYTES) { "This WARP link is damaged" }
            }
            return out.toString("UTF-8")
        } finally {
            inflater.end()
        }
    }
}
