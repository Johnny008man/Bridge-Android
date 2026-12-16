package io.github.m4hdisa.bridge

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.URL
import java.util.UUID
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

/** A WARP failure with a message for the user, in their language. */
class WarpException(val res: Int, message: String) : IOException(message)

/**
 * Runs Aether (shipped as libaether.so, like Xray) for Free WARP, the way Bridge on Windows does:
 * the account is made once and kept, the fast ways through the network are tried at once and
 * the first that carries real traffic wins. Bridge is left out of the VPN, so Aether reaches
 * Cloudflare directly. Psiphon, when chosen, runs inside the WARP tunnel for an exit outside Iran.
 */
class WarpRunner(private val context: Context, private val log: File) {
    private val dir = File(context.filesDir, "warp")
    private val libs = context.applicationInfo.nativeLibraryDir
    private val aether = File(libs, "libaether.so")
    private val psiphonBin = File(libs, "libpsiphon.so")
    private val config get() = File(dir, "aether.toml").path
    private val processes = CopyOnWriteArraySet<Process>()
    private val ports = mutableSetOf<Int>()

    @Volatile
    private var cancelled = false

    @Volatile
    private var winner: Process? = null

    /** The exit country Aether or Psiphon reported, e.g. "DE". */
    @Volatile
    var exit: String? = null
        private set

    /** The server name this tunnel shows the network. */
    @Volatile
    var sni: String? = null
        private set

    /** Whether the tunnel in use lost its traffic at least once, by Aether's own log. */
    @Volatile
    private var stalled = false

    /** Whether Psiphon has a part in this tunnel: inside it, or making its handshake for a full-speed exit. */
    @Volatile
    private var withPsiphon = false

    val available get() = isAvailable(context)

    private class Won(val method: Warp.Method, val port: Int, val process: Process, val psiphonPort: Int?, val gateway: String?)

    private class Lost(val method: Warp.Method, val reason: String)

    /**
     * Connects and returns the local SOCKS port sing-box should use. `progress` gets a string
     * resource for the dashboard; `onDied` runs if the tunnel stops later on. `location` is
     * Free WARP's location (Warp.FASTEST and the rest): Psiphon rides inside WARP for a country.
     */
    fun start(location: String, progress: (Int) -> Unit, onDied: () -> Unit): Int {
        if (!available) throw WarpException(R.string.warp_unavailable, "Free WARP needs Android 10 or newer")
        dir.mkdirs()
        ensureAccount(progress)
        val psiphon = Warp.usesPsiphon(location) && psiphonBin.exists()
        val region = Warp.psiphonRegion(location)
        // The server name in MASQUE's ClientHello: one Iran's firewall hasn't learned (see Warp.MASQUE_SNIS).
        val sni = names().current
        this.sni = sni
        Warp.fullSpeedRegion(location)?.let { fast -> fullSpeed(fast, progress, sni)?.let { won -> return keep(won, onDied, sni, fullSpeed = true) } }
        val methods = Warp.Method.entries
        // The way and gateway that worked last time go first, alone and without a scan: that
        // takes seconds. Only if they don't work any more is every way tried.
        val last = lastWay()
        val won = last?.let { (method, gateway) ->
            note("Free WARP: trying ${method.label} on $gateway, which worked last time")
            try {
                race(listOf(method), psiphon, region, progress, sni, gateway, QUICK_MS)
            } catch (e: WarpException) {
                note("Free WARP: it doesn't work now; looking for another way")
                File(dir, LAST_WAY_FILE).delete()
                null
            }
        } ?: race(methods, psiphon, region, progress, sni)
        won.gateway?.let { gateway -> runCatching { File(dir, LAST_WAY_FILE).writeText("${won.method.name} $gateway") } }
        val port = keep(won, onDied, sni)
        if (won.psiphonPort == null) return port
        progress(R.string.progress_psiphon)
        note("Free WARP: connecting Psiphon through WARP${region?.let { ", asking for an exit in $it" } ?: ""}")
        val deadline = System.currentTimeMillis() + PSIPHON_READY_MS
        while (System.currentTimeMillis() < deadline) {
            checkCancelled()
            val country = runCatching { traceCountry(port) }.getOrNull()
            if (country != null) {
                exit = country
                note("Free WARP: Psiphon connected, exit $country (local SOCKS $port)")
                return port
            }
            Thread.sleep(2_000)
        }
        // WARP itself works, so the connection goes on without Psiphon rather than failing.
        note("Psiphon didn't connect through WARP within ${PSIPHON_READY_MS / 1000} s, so Bridge connects with Fastest (WARP alone) instead")
        exit = null
        return won.port
    }

    /**
     * An exit in `region` at full speed: HTTP/3 alone, whose handshake Aether makes through Psiphon
     * there before moving the tunnel to this line (see Warp.FULL_SPEED). Null where UDP is blocked
     * or Psiphon doesn't start: Bridge then connects with Fastest, as with Psiphon inside WARP.
     */
    private fun fullSpeed(region: String, progress: (Int) -> Unit, sni: String): Won? {
        if (!psiphonBin.exists()) return null
        note("Free WARP: exit in $region at full speed. Only the HTTP/3 handshake goes through Psiphon in $region; then the tunnel moves to your own line")
        return try {
            // A saved gateway may be another method's, so HTTP/3 scans for its own.
            race(listOf(Warp.Method.H3), false, null, progress, sni, timeoutMs = HANDOFF_MS, handoff = Warp.Handoff(psiphonBin.path, region), searching = R.string.progress_handoff)
        } catch (e: WarpException) {
            checkCancelled()
            note("Free WARP: no exit in $region at full speed on this network now (${e.message}), so Bridge connects with Fastest (WARP alone) instead")
            progress(R.string.progress_fastest_instead)
            null
        }
    }

    /** Keeps the winning tunnel, watches it, and returns the port sing-box should use (Psiphon's when it rides along). */
    private fun keep(won: Won, onDied: () -> Unit, sni: String, fullSpeed: Boolean = false): Int {
        winner = won.process
        liveName = sni
        onNames?.invoke()
        withPsiphon = won.psiphonPort != null || fullSpeed
        Thread {
            runCatching { won.process.waitFor() }
            if (!cancelled && winner === won.process) {
                note("WARP core stopped unexpectedly")
                onDied()
            }
        }.apply { isDaemon = true }.start()
        note("Free WARP connected with ${won.method.label}${exit?.let { ", exit $it" } ?: ""}, server name $sni (local SOCKS ${won.port})")
        return won.psiphonPort ?: won.port
    }

    /** Free WARP's server names (see Warp.Names), from its folder. */
    fun names(): Warp.Names = runCatching { Warp.Names.fromJson(File(dir, NAMES_FILE).readText()) }.getOrDefault(Warp.Names())

    private fun saveNames(names: Warp.Names) {
        runCatching {
            dir.mkdirs()
            File(dir, NAMES_FILE).writeText(names.toJson())
        }
        onNames?.invoke()
    }

    /** The server name picked on the SNI page, or null to leave it to Bridge. Returns the names as they are now. */
    fun pickName(name: String?): Warp.Names = synchronized(NAMES_LOCK) {
        names().pick(name).also {
            saveNames(it)
            note("SNI: ${if (name != null) "you picked $name" else "automatic, now ${it.current}"}")
        }
    }

    /**
     * The tunnel keeps losing its traffic right after connecting, which is how Iran's firewall
     * treats a server name it has learned: the next connect uses the next name, even over one the
     * user picked, since a connection that works matters more. The VPN service's check connects
     * again by itself (see WarpRecovery).
     */
    private fun switchName(sni: String): Unit = synchronized(NAMES_LOCK) {
        val names = names()
        val after = names.afterCut(sni)
        saveNames(after)
        if (after.current == names.current) return
        note("Free WARP: the network keeps dropping the tunnel's traffic, as Iran's firewall does with a server name it has learned; the next connect names ${after.current} instead of $sni")
    }

    /**
     * The VPN service is about to connect again because nothing comes through, `livedMs` after the
     * tunnel came up. That is often before Aether itself has noticed twice, so without this the next
     * tunnel would show the same name and be cut again.
     */
    fun lostTraffic(livedMs: Long) {
        if (blamesName(livedMs)) sni?.let { switchName(it) }
    }

    /** Whether there is a clean name to try in place of the one that was just cut. */
    fun hasOtherName(livedMs: Long): Boolean = blamesName(livedMs) && names().clean().any { it != sni }

    private fun blamesName(livedMs: Long): Boolean = Warp.blamesName(livedMs, withPsiphon, stalled)

    /** Gets the day's list of server names if the kept one is older (see SniList); `get` fetches a page. True when it is up to date. */
    fun refreshNames(quiet: Boolean = false, get: (String) -> Page): Boolean {
        if (SniList.isFresh(dir)) return true
        return try {
            val count = SniList.refresh(dir, get)
            if (!quiet) note("SNI list: $count server names from Bridge's list")
            true
        } catch (e: IOException) {
            if (!quiet) note("SNI list: it didn't come (${e.message}), so Bridge uses the one it has")
            false
        }
    }

    /** How far the finder is: `works` counts the clean names it found (with `more`, only new ones). */
    data class Progress(val done: Int, val total: Int, val works: Int)

    /** What testing a name of the user's own gave. */
    enum class Tried { Works, NotServed, Cut, Stopped }

    private sealed interface Verdict {
        class Works(val readyMs: Long) : Verdict
        object Fails : Verdict
        object Stopped : Verdict
    }

    /**
     * The SNI finder, as on Windows (diagnoseWarp with find): a quick TLS check of each name at a
     * WARP address, and a real WARP tunnel over HTTP/2 for each name that passes, as soon as it
     * passes, kept busy for half a minute: the firewall lets a tunnel with a name it has learned
     * connect and cuts it seconds later. Stops once Warp.FINDER_ENOUGH names carried traffic all
     * along. Those are kept for Free WARP (Warp.Names.found), also when stopped halfway. Runs on
     * the phone's own network; stop() ends it, and so does a finder started later, so only one runs.
     * With `more`, a scan the user asked for, only names that weren't known to be clean count
     * towards the end, so it always looks for new ones. True when at least one name was found.
     */
    fun findNames(more: Boolean = false, progress: (Progress) -> Unit = {}): Boolean {
        if (!available) return false
        synchronized(FINDER_LOCK) {
            finder?.takeIf { it !== this }?.stop()
            finder = this
        }
        try {
            return searchNames(more, progress)
        } finally {
            synchronized(FINDER_LOCK) { if (finder === this) finder = null }
        }
    }

    private fun searchNames(more: Boolean, progress: (Progress) -> Unit): Boolean {
        dir.mkdirs()
        ensureAccount {}
        refreshNames { Net.direct(it, LIST_MS) }
        if (cancelled) return false
        val known = if (more) names().working.toSet() else emptySet()
        val names = SniList.pool(names(), SniList.load(dir) { context.assets.open(SniList.ASSET).use { it.readBytes().toString(Charsets.UTF_8) } })
        note("SNI finder: ${names.size} server names, on your own network")
        val works = java.util.Collections.synchronizedList(mutableListOf<Pair<String, Long>>())
        val tested = java.util.Collections.synchronizedList(mutableListOf<String>())
        val passed = LinkedBlockingQueue<String>()
        val next = java.util.concurrent.atomic.AtomicInteger()
        val passedCount = java.util.concurrent.atomic.AtomicInteger()
        val until = System.currentTimeMillis() + Warp.FINDER_MAX_MS
        val fresh = { synchronized(works) { works.count { it.first !in known } } }
        val enough = { fresh() >= Warp.FINDER_ENOUGH || System.currentTimeMillis() > until }
        // A name is done once the TLS check dropped it or its tunnel had its answer.
        val done = java.util.concurrent.atomic.AtomicInteger()
        val told = { progress(Progress(done.get(), names.size, fresh())) }
        told()
        val screeners = List(Warp.SCREEN_PARALLEL) {
            Thread {
                while (!cancelled && !enough()) {
                    val i = next.getAndIncrement()
                    if (i >= names.size) break
                    if (tlsScreen(names[i])) {
                        passedCount.incrementAndGet()
                        passed.offer(names[i])
                    } else {
                        done.incrementAndGet()
                        told()
                    }
                }
            }.apply { isDaemon = true; start() }
        }
        val workers = List(Warp.FINDER_PARALLEL) {
            Thread {
                while (!cancelled && !enough()) {
                    val name = passed.poll(300, TimeUnit.MILLISECONDS)
                        ?: if (screeners.any { it.isAlive } || passed.isNotEmpty()) continue else break
                    when (val v = testName(name)) {
                        is Verdict.Works -> {
                            tested += name
                            works += name to v.readyMs
                        }
                        Verdict.Fails -> tested += name
                        Verdict.Stopped -> continue
                    }
                    done.incrementAndGet()
                    told()
                }
            }.apply { isDaemon = true; start() }
        }
        workers.forEach { it.join() }
        screeners.forEach { it.join() }
        val working = works.sortedBy { it.second }.map { it.first }
        val now = synchronized(NAMES_LOCK) {
            val updated = names().found(working, tested.toList(), took = works.toMap())
            saveNames(updated)
            updated.current
        }
        note(
            "SNI finder${if (cancelled) " (stopped)" else ""}: ${passedCount.get()} of ${names.size} passed the TLS check; " +
                "${working.size} carried a tunnel${if (working.isNotEmpty()) " (${working.joinToString()})" else ""}. Server name now: $now",
        )
        return working.isNotEmpty()
    }

    /**
     * A name of the user's own, checked as the finder checks one. One that works is kept and picked;
     * one the firewall cuts is marked. Runs on the phone's own network; stop() ends it.
     */
    fun tryName(name: String, pick: Boolean = true): Tried {
        if (!available) return Tried.Stopped
        dir.mkdirs()
        ensureAccount {}
        note("SNI: testing $name in a real tunnel, on your own network")
        if (!tlsScreen(name)) {
            note("SNI: $name didn't finish a TLS handshake at a WARP address, so it can't carry a tunnel here")
            return if (cancelled) Tried.Stopped else Tried.NotServed
        }
        return when (val v = testName(name)) {
            is Verdict.Works -> {
                synchronized(NAMES_LOCK) {
                    val updated = names().found(listOf(name), listOf(name), took = mapOf(name to v.readyMs))
                    saveNames(if (pick) updated.pick(name) else updated)
                }
                Tried.Works
            }
            Verdict.Fails -> {
                synchronized(NAMES_LOCK) { saveNames(names().found(emptyList(), listOf(name))) }
                Tried.Cut
            }
            Verdict.Stopped -> Tried.Stopped
        }
    }

    /**
     * Tests the user's own names, a few at once in real tunnels. The first working name in the
     * order given is picked once all checks finish; stop() ends the whole batch.
     */
    fun tryNames(
        names: List<String>,
        onStart: (String) -> Unit = {},
        onResult: (String, Tried) -> Unit = { _, _ -> },
    ): Map<String, Tried> {
        if (!available || names.isEmpty()) return emptyMap()
        dir.mkdirs()
        ensureAccount {}
        val results = runSniBatch(
            names = names,
            parallel = Warp.BATCH_PARALLEL,
            stopped = { cancelled },
            onStart = onStart,
            onResult = onResult,
            test = { tryName(it, pick = false) },
        )
        names.firstOrNull { results[it] == Tried.Works }?.let { pickName(it) }
        return results
    }

    /** Whether a WARP address finishes a TLS handshake for `name`, with a certificate for that name. */
    private fun tlsScreen(name: String): Boolean = try {
        java.net.Socket().use { raw ->
            raw.connect(InetSocketAddress(Warp.FINDER_ADDRESS, 443), Warp.SCREEN_MS)
            raw.soTimeout = Warp.SCREEN_MS
            val factory = javax.net.ssl.SSLSocketFactory.getDefault() as javax.net.ssl.SSLSocketFactory
            (factory.createSocket(raw, name, 443, true) as javax.net.ssl.SSLSocket).use { s ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    s.sslParameters = s.sslParameters.apply { serverNames = listOf(javax.net.ssl.SNIHostName(name)) }
                }
                // Android's TLS sockets keep a timeout of their own; without it a silenced name would hang the scan.
                s.soTimeout = Warp.SCREEN_MS
                s.startHandshake()
                HttpsURLConnection.getDefaultHostnameVerifier().verify(name, s.session)
            }
        }
    } catch (_: Exception) {
        false
    }

    /** One name in a real tunnel: connects, then a small request every few seconds for half a minute; every one must answer. */
    private fun testName(name: String): Verdict {
        val port = freePort()
        val ready = LinkedBlockingQueue<Boolean>()
        val started = System.currentTimeMillis()
        var process: Process? = null
        try {
            val p = launch(Warp.args(Warp.Method.H2, port, config, sni = name), "sni $name") { _, text -> if (Warp.ready(text, port)) ready.offer(true) }
            process = p
            val deadline = started + Warp.FINDER_NAME_MS
            var up = false
            while (!up && System.currentTimeMillis() < deadline && exitCode(p) == null) {
                if (cancelled) return Verdict.Stopped
                up = ready.poll(500, TimeUnit.MILLISECONDS) != null
            }
            if (!up) {
                note("SNI finder: $name gave no tunnel")
                return Verdict.Fails
            }
            val readyMs = System.currentTimeMillis() - started
            val t0 = System.currentTimeMillis()
            var lastOk = 0L
            while (System.currentTimeMillis() - t0 < Warp.PROBE_MS) {
                if (cancelled) return Verdict.Stopped
                val at = System.currentTimeMillis()
                if (!Net.pingThroughSocks(port)) {
                    note("SNI finder: $name ${if (lastOk > 0) "connected, then was cut after ${lastOk / 1000} s" else "connected, but nothing came through"}")
                    return Verdict.Fails
                }
                lastOk = System.currentTimeMillis() - t0
                Thread.sleep((Warp.PROBE_EVERY_MS - (System.currentTimeMillis() - at)).coerceAtLeast(0))
            }
            note("SNI finder: $name works (tunnel in ${readyMs / 100 / 10.0} s)")
            return Verdict.Works(readyMs)
        } catch (_: IOException) {
            return Verdict.Stopped
        } finally {
            process?.let {
                it.destroy()
                processes -= it
            }
            releasePort(port)
        }
    }

    /** Stops every Aether this runner started (each stops its own Psiphon). */
    fun stop() {
        cancelled = true
        stopProcesses()
    }

    /** Ends the Aethers without cancelling: a lost race does this and the next one still runs. */
    private fun stopProcesses() {
        if (winner != null) {
            liveName = null
            onNames?.invoke()
        }
        winner = null
        for (p in processes) p.destroy()
        processes.clear()
    }

    /**
     * Swaps a public starter account for the user's own, made through the VPN that is up now
     * (where Cloudflare's sign-up can be reached). It is used from the next connection.
     */
    fun replaceStarterAccount(proxy: LocalAccess) {
        if (!File(dir, Warp.STARTER_MARK).exists()) return
        val own = File(dir, "own-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            note("Free WARP: making your own WARP account through the tunnel")
            runToEnd(Warp.registerArgs(File(own, "aether.toml").path, upstream = "socks5://${proxy.user}:${proxy.secret}@127.0.0.1:${proxy.port}"), 60_000)
            val made = File(own, Warp.IDENTITY_FILE)
            if (!made.exists()) return note("Free WARP: your own account could not be made yet; Bridge tries again next time")
            made.copyTo(File(dir, Warp.IDENTITY_FILE), overwrite = true)
            File(dir, Warp.STARTER_MARK).delete()
            note("Free WARP: your own WARP account is ready and is used from the next connection")
        } finally {
            own.deleteRecursively()
        }
    }

    /** The method and gateway that worked last time, if they are still a WARP method and gateway. */
    private fun lastWay(): Pair<Warp.Method, String>? {
        val parts = runCatching { File(dir, LAST_WAY_FILE).readText().trim().split(' ') }.getOrNull() ?: return null
        val method = Warp.Method.entries.firstOrNull { it.name == parts.getOrNull(0) } ?: return null
        val gateway = parts.getOrNull(1)?.takeIf { Warp.isGateway(it) } ?: return null
        return method to gateway
    }

    /** Makes the WARP account ahead of time, when Free WARP is chosen, so connecting needn't wait for it. */
    fun prepareAccount() {
        if (!available) return
        dir.mkdirs()
        runCatching { ensureAccount {} }
    }

    /**
     * Makes the WARP account once. Iran's firewall often resets the TLS handshake to Cloudflare's
     * sign-up service; a fragmented handshake gets through on many networks. If nothing does, a
     * starter account from Bridge's daily list connects, and replaceStarterAccount then makes the
     * user's own through that tunnel.
     */
    private fun ensureAccount(progress: (Int) -> Unit) {
        val identity = File(dir, Warp.IDENTITY_FILE)
        if (identity.exists()) return
        progress(R.string.progress_warp_account)
        // One at a time: an account made ahead of time and a connect must not both sign up.
        synchronized(ACCOUNT_LOCK) { makeAccount(identity) }
    }

    private fun makeAccount(identity: File) {
        if (identity.exists()) return
        note("Free WARP: creating a WARP account (first use only)")
        note("Free WARP: creating the account directly, with TLS fragment")
        runToEnd(Warp.registerArgs(config, listOf("--fragment")), REGISTER_MS)
        if (identity.exists()) return note("Free WARP: account created")
        checkCancelled()
        if (useStarterAccount()) return
        note("Free WARP: creating the account directly")
        runToEnd(Warp.registerArgs(config), REGISTER_MS)
        if (identity.exists()) return note("Free WARP: account created")
        checkCancelled()
        throw WarpException(R.string.warp_no_account, "Free WARP could not create a WARP account: Cloudflare's WARP service is blocked on this network right now")
    }

    private fun useStarterAccount(): Boolean {
        for (url in Warp.STARTER_LIST) {
            try {
                val page = Net.direct(url)
                if (!page.ok) throw IOException("HTTP ${page.code}")
                val links = page.body.lines().map { it.trim() }.filter { it.startsWith(Warp.SHARE_SCHEME) }
                if (links.isEmpty()) throw IOException("the list is empty")
                File(dir, Warp.IDENTITY_FILE).writeText(Warp.identityOf(links.random()))
                File(dir, Warp.STARTER_MARK).writeText(url)
                note("Free WARP: Cloudflare's sign-up is blocked here, so Bridge connects with a starter account from its daily list and then makes your own account through it")
                return true
            } catch (e: Exception) {
                note("Free WARP: the starter accounts from ${URL(url).host} didn't come (${e.message})")
            }
        }
        return false
    }

    /** Runs the methods at once, each on its own port. The first that works wins. */
    private fun race(
        methods: List<Warp.Method>,
        psiphon: Boolean,
        region: String?,
        progress: (Int) -> Unit,
        sni: String,
        peer: String? = null,
        timeoutMs: Long = ATTEMPT_MS,
        handoff: Warp.Handoff? = null,
        searching: Int = R.string.progress_warp_search,
    ): Won {
        val results = LinkedBlockingQueue<Any>()
        if (peer == null) note("Free WARP: looking for a way through (${methods.joinToString { it.label }})")
        progress(if (peer != null) R.string.progress_starting else searching)
        for (method in methods) {
            val port = freePort()
            val psiphonPort = if (psiphon) freePort() else null
            val args = Warp.args(method, port, config, psiphonPort?.let { Warp.Psiphon(psiphonBin.path, it, region) }, peer, sni, handoff)
            var won = false
            var gateway: String? = null
            val stalls = ArrayDeque<Long>()
            val process = launch(args, "warp ${method.name.lowercase()}") { process, text ->
                if (won) {
                    if (exit == null) exit = Warp.exitCountry(text)
                    // The tunnel keeps losing its traffic: what Iran's firewall does to a name it has learned.
                    if (Warp.STALLED.containsMatchIn(text)) {
                        stalled = true
                        val now = System.currentTimeMillis()
                        while (stalls.isNotEmpty() && now - stalls.first() >= Warp.STALL_WINDOW_MS) stalls.removeFirst()
                        stalls.addLast(now)
                        if (stalls.size >= Warp.STALLS_TO_SWITCH) {
                            stalls.clear()
                            switchName(sni)
                        }
                    }
                    return@launch
                }
                Warp.exitCountry(text)?.let { exit = it }
                // The gateway, to try first next time.
                if (gateway == null) gateway = Warp.gateway(text)
                if (Warp.NO_IPV6.containsMatchIn(text)) {
                    process.destroy()
                    results.offer(Lost(method, "this network has no IPv6"))
                } else if (Warp.ready(text, port)) {
                    won = true
                    results.offer(Won(method, port, process, psiphonPort, gateway ?: peer))
                }
            }
            Thread {
                runCatching { process.waitFor() }
                if (!won) results.offer(Lost(method, "stopped"))
            }.apply { isDaemon = true }.start()
        }
        var pending = methods.size
        val deadline = System.currentTimeMillis() + timeoutMs
        val reasons = mutableListOf<String>()
        while (System.currentTimeMillis() < deadline) {
            checkCancelled()
            when (val r = results.poll(500, TimeUnit.MILLISECONDS)) {
                is Won -> {
                    for (p in processes) if (p !== r.process) p.destroy()
                    processes.retainAll(setOf(r.process))
                    return r
                }
                is Lost -> {
                    pending--
                    reasons += "${r.method.label}: ${r.reason}"
                    note("Free WARP: ${r.method.label} ${r.reason}")
                    if (pending == 0) break
                }
            }
        }
        // Only this race's Aethers end: clearing a cancel here once let a cancelled connect start the next race.
        stopProcesses()
        throw WarpException(R.string.warp_no_way, "Free WARP could not connect on this network. ${reasons.joinToString("; ")}")
    }

    /** Starts Aether with its output in the log; `onLine` sees each message. */
    private fun launch(args: List<String>, tag: String, onLine: (Process, String) -> Unit = { _, _ -> }): Process {
        val builder = ProcessBuilder(listOf(aether.path) + args).directory(dir).redirectErrorStream(true)
        builder.environment()["SSL_CERT_DIR"] = "/system/etc/security/cacerts"
        // No new Aether after a cancel, even one that was starting just as it came.
        checkCancelled()
        val process = builder.start()
        processes += process
        if (cancelled) {
            process.destroy()
            processes -= process
            checkCancelled()
        }
        runCatching { process.outputStream.close() }
        Thread {
            runCatching {
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        if (line.isBlank()) return@forEach
                        val text = Warp.message(line)
                        append("[$tag] $text")
                        onLine(process, text)
                    }
                }
            }
            processes -= process
        }.apply { isDaemon = true }.start()
        return process
    }

    /** Runs one Aether to the end, or stops it after `timeoutMs`. */
    private fun runToEnd(args: List<String>, timeoutMs: Long) {
        val process = launch(args, "warp")
        val deadline = System.currentTimeMillis() + timeoutMs
        while (exitCode(process) == null) {
            if (cancelled || System.currentTimeMillis() > deadline) {
                process.destroy()
                break
            }
            Thread.sleep(250)
        }
        processes -= process
    }

    private fun exitCode(p: Process): Int? = try {
        p.exitValue()
    } catch (_: IllegalThreadStateException) {
        null
    }

    private fun checkCancelled() {
        if (cancelled) throw IOException("cancelled")
    }

    /** Cloudflare's view of a request through `port`: its country, or null if nothing came through. */
    private fun traceCountry(port: Int): String? {
        val connection = URL(TRACE_URL).openConnection(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port))) as HttpsURLConnection
        try {
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            if (connection.responseCode != 200) return null
            val body = connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            return body.lines().firstOrNull { it.startsWith("loc=") }?.removePrefix("loc=")?.takeIf { it.isNotBlank() }
        } finally {
            connection.disconnect()
        }
    }

    private fun note(text: String) = append(text)

    @Synchronized
    private fun append(text: String) {
        runCatching { log.appendText("$text\n") }
        Log.i(TAG, text)
    }

    private fun freePort(): Int = synchronized(ports) {
        var port: Int
        do {
            port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        } while (!ports.add(port))
        port
    }

    private fun releasePort(port: Int) {
        synchronized(ports) { ports.remove(port) }
    }

    companion object {
        private const val TAG = "Bridge"
        private const val LAST_WAY_FILE = "bridge-warp-last"
        private const val NAMES_FILE = "bridge-warp-names.json"
        private val NAMES_LOCK = Any()
        private val FINDER_LOCK = Any()

        /** The SNI finder that runs now; the service's and the user's share this, so there is never more than one. */
        private var finder: WarpRunner? = null

        val isFinding get() = synchronized(FINDER_LOCK) { finder != null }

        /** The server name the tunnel in use shows the network, or null without one. */
        @Volatile
        var liveName: String? = null
            private set

        /** Runs, on any thread, when the server names or the one in use change: the SNI page shows them. */
        @Volatile
        var onNames: (() -> Unit)? = null

        /** How long each address of the SNI list gets; many networks in Iran never answer for GitHub. */
        private const val LIST_MS = 8_000
        private const val QUICK_MS = 20_000L
        private val ACCOUNT_LOCK = Any()
        private const val TRACE_URL = "https://www.cloudflare.com/cdn-cgi/trace"
        private const val ATTEMPT_MS = 75_000L
        private const val REGISTER_MS = 90_000L
        private const val PSIPHON_READY_MS = 90_000L

        /** With a full-speed exit abroad, Psiphon has to start in that country before the handshake. */
        private const val HANDOFF_MS = 180_000L

        fun isAvailable(context: Context) =
            Build.VERSION.SDK_INT >= Warp.MIN_SDK && File(context.applicationInfo.nativeLibraryDir, "libaether.so").exists()
    }
}
