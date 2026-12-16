package io.github.m4hdisa.bridge

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.net.Uri
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** A short message for the bar at the bottom; `res` is formatted with `args` where it is shown. */
data class Message(@param:StringRes val res: Int, val args: List<Any> = emptyList(), val action: Action? = null, val id: Long = System.nanoTime()) {
    enum class Action { Reconnect }
}

/** An app that can be put on the VPN. */
data class InstalledApp(val label: String, val packageName: String, val icon: Drawable?)

/** Where traffic leaves the VPN. */
data class Exit(val ip: String, val country: String, val city: String?, val at: Pair<Double, Double>?)

/** Traffic through the VPN: bytes a second now, and in all since connecting. */
data class Traffic(val down: Long = 0, val up: Long = 0, val totalDown: Long = 0, val totalUp: Long = 0)

/** The last real request through the VPN, repeated while connected (the dashboard's connection check). */
data class Health(
    val state: State = State.Idle,
    val delay: Int = 0,
    val ip: String? = null,
    val country: String? = null,
    val city: String? = null,
    /** Where the exit is on the map, when the lookup said; otherwise the country's middle is used. */
    val at: Pair<Double, Double>? = null,
    /** When this answer came, for the "Live" mark. */
    val checkedAt: Long = 0,
) {
    enum class State { Idle, Checking, Ok, Failed }
}

/** How often Bridge looks for an update by itself, and how long "Later" lasts. */
private const val UPDATE_CHECK_EVERY = 6 * 60 * 60 * 1000L
private const val UPDATE_ASK_AGAIN = 3 * 24 * 60 * 60 * 1000L

/** The connection check: every second on screen, every 30 seconds off it, and how many misses in a row mean no answer. */
const val HEALTH_EVERY_MS = 1_000L
private const val HEALTH_HIDDEN_EVERY_MS = 30_000L
private const val HEALTH_MISSES = 3

/** How many tries a config's ping gets: the lower counts, and only this many misses fail it. */
private const val PING_TRIES = 2

/** How long after connecting through Firefox VPN its locations are measured, so connecting gets the line first. */
private const val FOX_PING_AFTER_MS = 5_000L

/** Opening Firefox VPN's box measures its locations by itself at most this often. */
private const val FOX_PING_EVERY_MS = 10 * 60 * 1000L

/** How long after Bridge opens the Telegram channel is offered, as on Windows. */
private const val TELEGRAM_AFTER_MS = 8_000L

/**
 * Everything the screens show and do. Kept by the activity; the VPN itself runs in
 * BridgeVpnService and reports through VpnState.
 */
class AppModel(context: Context) {
    private val app = context.applicationContext
    val store = Store(app)
    private val work = Executors.newCachedThreadPool()
    private val main = Handler(Looper.getMainLooper())
    private val parsed = ConcurrentHashMap<String, Result<ParsedLink>>()

    var status by mutableStateOf(VpnState.status)
        private set
    var vpnError by mutableStateOf(VpnState.error)
        private set
    var localError by mutableStateOf<Int?>(null)
        private set
    var servers by mutableStateOf(store.servers)
        private set
    var subscriptions by mutableStateOf(store.subscriptions)
        private set
    var selected by mutableStateOf(store.selected)
        private set
    var perApp by mutableStateOf(store.perApp)
        private set
    var chosenApps by mutableStateOf(store.apps)
        private set
    var bypassIran by mutableStateOf(store.bypassIran)
        private set
    var fakeIp by mutableStateOf(store.fakeIp)
        private set
    var detailedLog by mutableStateOf(store.detailedLog)
        private set
    var warpLocation by mutableStateOf(store.warpLocation)
        private set

    /** Firefox VPN can run here: this build has Arman VPN's core. */
    val foxAvailable = FoxCore.isAvailable(app)

    /** Firefox VPN's country, or empty for the one Mozilla recommends. */
    var foxLocation by mutableStateOf(store.foxLocation)
        private set

    /** The Mozilla accounts signed in, or null until the core has answered. */
    var foxAccounts by mutableStateOf<List<Fox.Account>?>(null)
        private set
    var foxLocations by mutableStateOf<List<Fox.Location>>(emptyList())
        private set

    /** Why the core couldn't be asked, in the user's words. */
    var foxError by mutableStateOf<String?>(null)
        private set
    var foxPinging by mutableStateOf(false)
        private set

    /** Free WARP can run on this phone (Android 10 and up, and a build that has Aether). */
    val warpAvailable = WarpRunner.isAvailable(app)

    /** While connecting: what Bridge is doing now. */
    var progress by mutableStateOf(VpnState.progress)
        private set
    var traffic by mutableStateOf(Traffic())
        private set

    /** The phone's own country, outside the VPN (Cloudflare's answer), for the map. */
    var homeCountry by mutableStateOf<String?>(null)
        private set

    /** When the VPN came up, for "Connected for …". */
    var connectedAt by mutableStateOf<Long?>(null)
        private set

    /** What Auto is using now, from the Clash API. */
    var currentTag by mutableStateOf<String?>(null)
        private set

    /** What's being done in the background, shown as a bar with this text. */
    var busy by mutableStateOf<Int?>(null)
        private set

    /** Servers being measured now, by id; their delays show a moving placeholder. */
    var measuring by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Subscriptions being updated now, by id; their lists show moving placeholders. */
    var updating by mutableStateOf<Set<String>>(emptySet())
        private set
    private var busyCount = 0

    var message by mutableStateOf<Message?>(null)
        private set
    var health by mutableStateOf(Health())
        private set
    var installedApps by mutableStateOf<List<InstalledApp>?>(null)
        private set

    /** Set by "Reconnect": start again as soon as the VPN has stopped. */
    private var pendingStart = false
    private var healthRound = 0

    // Its own count: checking again at once must not stop the speed readings.
    private var trafficRound = 0

    var update by mutableStateOf<UpdateState>(UpdateState.None)
        private set
    var updateSheet by mutableStateOf(false)
        private set
    var checkingUpdate by mutableStateOf(false)
        private set
    var updateNeedsPermission by mutableStateOf(false)
        private set
    private val updater = Updater(app)
    private var updateRun: Any? = null

    private val stateListener: () -> Unit = { onVpnState() }

    init {
        VpnState.addListener(stateListener)
        WarpRunner.onNames = { loadNames() }
        loadNames()
        onVpnState()
        findHome()
    }

    fun close() {
        VpnState.removeListener(stateListener)
        WarpRunner.onNames = null
        work.shutdownNow()
    }

    private fun ui(block: () -> Unit) = main.post(block)

    private fun reload() {
        servers = store.servers
        subscriptions = store.subscriptions
        selected = store.selected
    }

    fun say(@StringRes res: Int, vararg args: Any, action: Message.Action? = null) {
        message = Message(res, args.toList(), action)
    }

    fun messageShown(m: Message) {
        if (message?.id == m.id) message = null
    }

    // ---------- updates ----------

    /** Looks on GitHub for a newer version. On its own it does so at most every few hours and only offers it; `asked` is the Settings button. */
    fun checkForUpdate(asked: Boolean = false) {
        if (checkingUpdate || update is UpdateState.Downloading) return
        val now = System.currentTimeMillis()
        if (!asked && now - store.lastUpdateCheck < UPDATE_CHECK_EVERY) return
        val session = VpnState.session?.takeIf { running }
        checkingUpdate = true
        work.execute {
            val found = runCatching { updater.latest(session?.proxy) }
            ui {
                checkingUpdate = false
                found.onSuccess { info ->
                    store.lastUpdateCheck = now
                    if (info == null) {
                        update = UpdateState.None
                        if (asked) say(R.string.update_latest)
                    } else if ((update as? UpdateState.Ready)?.info?.version != info.version) {
                        update = UpdateState.Available(info)
                        val postponed = store.postponedUpdate == info.version && now - store.postponedAt < UPDATE_ASK_AGAIN
                        if (asked || !postponed) updateSheet = true
                    } else if (asked) {
                        updateSheet = true
                    }
                }.onFailure { if (asked) say(R.string.update_check_failed) }
            }
        }
    }

    /** The Settings row: shows what's waiting, or looks for it. */
    fun openUpdate() {
        if (update.info != null) updateSheet = true else checkForUpdate(asked = true)
    }

    fun closeUpdateSheet() {
        // Swiping it away while there's only an offer means the same as "Later".
        if (update is UpdateState.Available) postponeUpdate() else updateSheet = false
    }

    fun postponeUpdate() {
        update.info?.let {
            store.postponedUpdate = it.version
            store.postponedAt = System.currentTimeMillis()
        }
        updateSheet = false
    }

    fun downloadUpdate() {
        val info = update.info ?: return
        if (update is UpdateState.Downloading) return
        val run = Any()
        updateRun = run
        updateNeedsPermission = false
        update = UpdateState.Downloading(info, 0f)
        val proxy = VpnState.session?.takeIf { running }?.proxy
        work.execute {
            var shown = -1
            val result = runCatching {
                updater.download(info, proxy, { updateRun === run }) { done, total ->
                    val percent = if (total > 0) (done * 100 / total).toInt() else 0
                    if (percent != shown) {
                        shown = percent
                        ui { if (updateRun === run) update = UpdateState.Downloading(info, percent / 100f) }
                    }
                }
            }
            ui {
                if (updateRun === run) {
                    result.onSuccess { file ->
                        update = UpdateState.Ready(info, file)
                        updateSheet = true
                        installUpdate()
                    }.onFailure { update = UpdateState.Failed(info, it is UpdateRejected) }
                }
            }
        }
    }

    fun cancelUpdate() {
        val info = update.info ?: return
        updateRun = null
        update = UpdateState.Available(info)
    }

    fun installUpdate() {
        val ready = update as? UpdateState.Ready ?: return
        updateNeedsPermission = !runCatching { updater.install(ready.file) }.getOrDefault(false)
    }

    /** Takes the failed connection's message off the dashboard. */
    fun clearError() {
        vpnError = null
        localError = null
    }

    private fun markBusy(@StringRes text: Int?) {
        if (text != null) {
            busyCount++
            busy = text
        } else {
            busyCount = (busyCount - 1).coerceAtLeast(0)
            if (busyCount == 0) busy = null
        }
    }

    // ---------- connecting ----------

    val running get() = status == VpnState.Status.Running

    private fun onVpnState() {
        val wasRunning = status == VpnState.Status.Running
        status = VpnState.status
        vpnError = VpnState.error
        progress = VpnState.progress
        if (wasRunning && status == VpnState.Status.Running) return
        // Connecting again: the SNI finder that was looking makes way for it.
        if (status != VpnState.Status.Stopped) stopFindingNames()
        if (status == VpnState.Status.Stopped && vpnError == app.getString(R.string.warp_no_way)) findWarpNamesAfterFailure()
        if (status == VpnState.Status.Stopped && pendingStart) {
            pendingStart = false
            connect(pendingPermission ?: noPrompt)
        }
        if (status == VpnState.Status.Running) {
            connectedAt = System.currentTimeMillis()
            findHome()
            // GitHub may only be reachable now, through the VPN.
            checkForUpdate()
            startHealthChecks()
            startTraffic()
            // Firefox VPN's locations can only be measured through its tunnel: a few seconds after
            // connecting through it, all of them are measured again. As on Windows (pingFirefoxSoon).
            val connection = connectedAt
            if (foxSelected) main.postDelayed({ if (running && connectedAt == connection) pingFox() }, FOX_PING_AFTER_MS)
        } else {
            connectedAt = null
            currentTag = null
            healthRound++
            trafficRound++
            health = Health()
            traffic = Traffic()
        }
    }

    private var pendingPermission: ((Intent) -> Unit)? = null

    /** Connecting again a connection the quick settings tile started: Android's VPN prompt was answered before. */
    private val noPrompt: (Intent) -> Unit = { localError = R.string.vpn_permission_denied }

    /** The SNI finder runs in the background after Free WARP found no way through (see findWarpNamesAfterFailure). */
    var findingNames by mutableStateOf(false)
        private set
    private var finder: WarpRunner? = null
    private var finderAt = 0L

    /**
     * Free WARP found no way through: Bridge looks for server names that get through on this
     * network (not again within a few minutes), and once it has one connects again, unless the
     * user has done something else meanwhile. As on Windows (warpFailed in src/main/index.ts).
     */
    private fun findWarpNamesAfterFailure() {
        if (finder != null || batch?.running == true || !warpAvailable) return
        val started = System.currentTimeMillis()
        if (started - finderAt < Warp.FINDER_AFTER_FAILURE_MS) return
        finderAt = started
        val tried = store.selected
        val location = store.warpLocation
        val log = File(app.filesDir, BridgeVpnService.WARP_LOG_FILE)
        val runner = WarpRunner(app, log)
        finder = runner
        findingNames = true
        scan = Scan()
        scanEnd = null
        work.execute {
            runCatching { log.appendText("Free WARP could not connect, so Bridge looks for server names that get through on your network\n") }
            val found = runCatching { runner.findNames { showScan(runner, it) } }.getOrDefault(false)
            ui {
                if (finder !== runner) return@ui
                endScan(failed = false)
                if (!found || status != VpnState.Status.Stopped || store.selected != tried || store.warpLocation != location || !Warp.isWarp(tried)) return@ui
                runCatching { log.appendText("Free WARP: the SNI finder found server names that get through, so Bridge connects again\n") }
                // Allowed before, or it couldn't have tried; without that, it waits for the user.
                // Android may refuse to start it while Bridge is in the background; then the user connects.
                if (VpnService.prepare(app) == null) runCatching { start(keepLogs = true) }
            }
        }
    }

    /** Ends the finder that looks for names after a failed connect; a scan the user started goes on. */
    private fun stopFindingNames() {
        // The finder first: the model asks this while it is still being made, before findingNames is there.
        val runner = finder ?: return
        if (!findingNames) return
        finder = null
        findingNames = false
        scan = null
        work.execute { runner.stop() }
    }

    // ---------- Free WARP's server name (SNI) ----------

    /** A run of the SNI finder; `total` is 0 while it gets ready. */
    data class Scan(val done: Int = 0, val total: Int = 0, val works: Int = 0, val stopping: Boolean = false)

    enum class ScanEnd { Done, Stopped, Failed }

    /** Free WARP's server names, and the one its tunnel shows now (null without a tunnel). */
    var names by mutableStateOf(Warp.Names())
        private set
    var liveName by mutableStateOf<String?>(null)
        private set

    /** The finder while it runs, whether the user started it or a failed connect did. */
    var scan by mutableStateOf<Scan?>(null)
        private set

    /** How the last scan ended and how many clean names it found, until the next one. */
    var scanEnd by mutableStateOf<Pair<ScanEnd, Int>?>(null)
        private set

    /** The user's own names, tested together; kept after the run so the results stay on the page. */
    var batch by mutableStateOf<SniBatch.Run?>(null)
        private set
    private var batchRunner: WarpRunner? = null

    private var namesPretend = false

    private fun nameRunner() = WarpRunner(app, File(app.filesDir, BridgeVpnService.WARP_LOG_FILE))

    private fun loadNames() {
        if (!warpAvailable) return
        runCatching {
            work.execute {
                val now = nameRunner().names()
                ui {
                    if (namesPretend) return@ui
                    names = now
                    liveName = WarpRunner.liveName
                }
            }
        }
    }

    /** Uses `name` for Free WARP, or leaves it to Bridge (null). A connection through Free WARP connects again when that changes its name. */
    fun pickName(name: String?) {
        work.execute {
            val before = nameRunner().names().current
            val after = nameRunner().pickName(name)
            ui { useName(before, after) }
        }
    }

    private fun useName(before: String, after: Warp.Names) {
        names = after
        if (warpSelected && status != VpnState.Status.Stopped && (WarpRunner.liveName ?: before) != after.current) reconnect()
    }

    /** Looks for clean names the user doesn't have yet, connected or not. */
    fun scanNames() {
        if (scan != null || batch?.running == true || !warpAvailable) return
        val runner = nameRunner()
        finder = runner
        scan = Scan()
        scanEnd = null
        batch = null
        work.execute {
            val result = runCatching { runner.findNames(more = true) { showScan(runner, it) } }
            ui { if (finder === runner) endScan(failed = result.isFailure) }
        }
    }

    private fun showScan(runner: WarpRunner, p: WarpRunner.Progress) {
        ui { if (finder === runner) scan = scan?.copy(done = p.done, total = p.total, works = p.works) }
    }

    private fun endScan(failed: Boolean) {
        val last = scan
        finder = null
        findingNames = false
        scan = null
        scanEnd = (if (last?.stopping == true) ScanEnd.Stopped else if (failed) ScanEnd.Failed else ScanEnd.Done) to (last?.works ?: 0)
    }

    /** Stops the scan; the clean names it found so far are kept. */
    fun stopScan() {
        val runner = finder ?: return
        scan = scan?.copy(stopping = true)
        work.execute { runner.stop() }
    }

    /** Tests the user's own names together in real tunnels; the first working name is picked. */
    fun tryNames(names: List<String>) {
        if (names.isEmpty() || scan != null || batch?.running == true || !warpAvailable) return
        val runner = nameRunner()
        batchRunner = runner
        scanEnd = null
        batch = SniBatch.Run(names = names)
        work.execute {
            val before = nameRunner().names().current
            val result = runCatching {
                runner.tryNames(
                    names = names,
                    onStart = { name ->
                        ui {
                            if (batchRunner === runner) batch = batch?.let { it.copy(testing = it.testing + name) }
                        }
                    },
                    onResult = { name, outcome ->
                        ui {
                            if (batchRunner === runner) {
                                batch = batch?.let {
                                    it.copy(
                                        results = it.results + (name to outcome),
                                        testing = it.testing - name,
                                    )
                                }
                            }
                        }
                    },
                )
            }
            val after = nameRunner().names()
            ui {
                if (batchRunner !== runner) return@ui
                batchRunner = null
                val current = batch ?: return@ui
                batch = current.copy(
                    testing = emptySet(),
                    running = false,
                    stopping = false,
                    stopped = current.stopping,
                    failed = result.isFailure,
                )
                useName(before, after)
            }
        }
    }

    /** Stops the custom-name batch; checks already finished stay in the results. */
    fun stopBatch() {
        val runner = batchRunner ?: return
        batch = batch?.copy(stopping = true)
        work.execute { runner.stop() }
    }

    fun clearBatch() {
        if (batch?.running == true) return
        batch = null
    }

    /** For PageShots only: server names, a scan and custom results, without Aether. */
    internal fun pretendNames(
        names: Warp.Names,
        scan: Scan?,
        end: Pair<ScanEnd, Int>? = null,
        batch: SniBatch.Run? = null,
    ) {
        namesPretend = true
        this.names = names
        this.scan = scan
        scanEnd = end
        this.batch = batch
    }

    /** Connects, or disconnects when connected. `askPermission` shows Android's VPN prompt. */
    fun toggle(askPermission: (Intent) -> Unit) {
        if (status != VpnState.Status.Stopped) {
            stop()
            return
        }
        connect(askPermission)
    }

    private fun connect(askPermission: (Intent) -> Unit) {
        pendingPermission = askPermission
        if (store.servers.isEmpty() && !Warp.isWarp(store.selected) && !Fox.isFox(store.selected)) {
            localError = R.string.no_servers
            return
        }
        if (store.perApp && store.apps.isEmpty()) {
            localError = R.string.choose_apps
            return
        }
        val request = VpnService.prepare(app)
        if (request != null) askPermission(request) else start()
    }

    /** After Android's VPN prompt. */
    fun permissionResult(granted: Boolean) {
        if (granted) start() else localError = R.string.vpn_permission_denied
    }

    private fun start(keepLogs: Boolean = false) {
        localError = null
        currentTag = null
        ContextCompat.startForegroundService(app, Intent(app, BridgeVpnService::class.java).putExtra(BridgeVpnService.EXTRA_KEEP_LOGS, keepLogs))
    }

    private fun stop() {
        app.startService(Intent(app, BridgeVpnService::class.java).setAction(BridgeVpnService.ACTION_STOP))
    }

    fun reconnect() {
        if (status == VpnState.Status.Stopped) {
            connect(pendingPermission ?: noPrompt)
            return
        }
        pendingStart = true
        stop()
    }

    private fun noteReconnect() {
        if (running) say(R.string.applies_next, action = Message.Action.Reconnect)
    }

    // ---------- the connection check ----------

    // ---------- the Telegram channel ----------

    /** The invite to the Telegram channel is on screen (see TelegramInvite). */
    var telegramInvite by mutableStateOf(false)
        private set

    /** Offers the channel once, a little after Bridge opens, so it doesn't get in the way of what the user opened it for. */
    fun offerTelegramSoon() {
        if (store.telegramAsked) return
        main.postDelayed({ if (!store.telegramAsked) telegramInvite = true }, TELEGRAM_AFTER_MS)
    }

    /** It is asked only once, whatever the answer. */
    fun closeTelegramInvite() {
        store.telegramAsked = true
        telegramInvite = false
    }

    /** For PageShots only. */
    internal fun pretendTelegramInvite() {
        telegramInvite = true
    }

    /** Whether Bridge is on screen: the connection is checked every second only then, to spare the battery. */
    var visible = true
        set(value) {
            field = value
            if (value && running) checkNow()
        }

    /**
     * A real request through the VPN every second while connected and on screen (every 30 seconds
     * when not); a check still running is never started again. The exit address once per server.
     * Only HEALTH_MISSES failed checks in a row say the server isn't answering, since one lost
     * answer is not yet a dead server. As on Windows (checkHealth in src/main/core.ts).
     */
    private fun startHealthChecks() {
        val round = ++healthRound
        health = Health(Health.State.Checking)
        work.execute {
            var exitFor: String? = null
            var misses = 0
            while (round == healthRound) {
                val session = VpnState.session ?: break
                val started = System.currentTimeMillis()
                val delay = Clash.delay(session.clash, "proxy", 8_000)
                val now = Clash.current(session.clash)
                misses = if (delay > 0) 0 else misses + 1
                var ip = health.ip
                var country = health.country
                var city = health.city
                var at = health.at
                var moved = false
                if (delay > 0 && (exitFor != now || ip == null)) {
                    val exit = exitLocation(session.proxy)
                    ip = exit?.ip
                    country = exit?.country
                    city = exit?.city
                    at = exit?.at
                    exitFor = now
                    // Remembered for the config's flag; Free WARP isn't in the list.
                    val id = now?.let { session.idOf(it) }
                    if (country != null && id != null && id != AUTO && id != Warp.ID && id != Fox.ID) {
                        store.update(id) { it.copy(exit = country) }
                        moved = true
                    }
                }
                val failed = misses >= HEALTH_MISSES
                ui {
                    if (round == healthRound) {
                        currentTag = now
                        health = when {
                            delay > 0 -> Health(Health.State.Ok, delay, ip, country, city, at, System.currentTimeMillis())
                            failed -> Health(Health.State.Failed)
                            else -> health
                        }
                        if (moved) servers = store.servers
                    }
                }
                val every = if (visible) HEALTH_EVERY_MS else HEALTH_HIDDEN_EVERY_MS
                while (round == healthRound && System.currentTimeMillis() - started < every) Thread.sleep(200)
            }
        }
    }

    /** Reads the speed every second while connected, from the Clash API. */
    private fun startTraffic() {
        val round = ++trafficRound
        work.execute {
            var totalDown = 0L
            var totalUp = 0L
            while (round == trafficRound) {
                val session = VpnState.session ?: break
                runCatching {
                    Clash.traffic(session.clash, { round == trafficRound }) { up, down ->
                        totalDown += down
                        totalUp += up
                        val t = Traffic(down, up, totalDown, totalUp)
                        ui { if (round == trafficRound) traffic = t }
                    }
                }
                if (round == trafficRound) Thread.sleep(1_000)
            }
        }
    }

    /** For PageShots only: the sheet for a new version. */
    internal fun pretendUpdate(info: UpdateInfo) {
        update = UpdateState.Available(info)
        updateSheet = true
    }

    /** For PageShots only: how a working connection looks, without a VPN. `through` is the outbound in use. */
    internal fun pretend(health: Health, home: String, traffic: Traffic, through: String? = null) {
        this.health = health
        currentTag = through
        homeCountry = home
        this.traffic = traffic
    }

    /**
     * Where traffic leaves the VPN: IP, country code and city, from ipwho.is through the VPN, or
     * Cloudflare's own answer (no city) when that is blocked or slow.
     */
    private fun exitLocation(proxy: LocalAccess): Exit? {
        runCatching {
            val o = org.json.JSONObject(Net.through(proxy, "https://ipwho.is/", 8_000).body)
            val code = o.optString("country_code")
            if (o.optBoolean("success") && code.length == 2) {
                val at = if (o.has("latitude") && o.has("longitude")) o.getDouble("latitude") to o.getDouble("longitude") else null
                return Exit(o.optString("ip"), code.uppercase(), o.optString("city").ifEmpty { null }, at)
            }
        }
        return trace { Net.through(proxy, TRACE_URL, 10_000) }
    }

    private fun trace(get: () -> Page): Exit? {
        val body = runCatching { get().body }.getOrNull() ?: return null
        val fields = body.lines().associate { it.substringBefore('=') to it.substringAfter('=', "") }
        val ip = fields["ip"] ?: return null
        val code = fields["loc"]?.takeIf { it.length == 2 && it != "XX" } ?: return null
        return Exit(ip, code.uppercase(), null, null)
    }

    /**
     * The phone's own country, for the map. Bridge stays outside the VPN, so this asks Cloudflare
     * directly, as Bridge's other requests do; only the country is kept, never the address.
     */
    private fun findHome() {
        if (homeCountry != null) return
        work.execute {
            val country = trace { Net.direct(TRACE_URL, 8_000) }?.country
            if (country != null) ui { homeCountry = country }
        }
    }

    /** Runs the check again at once. */
    fun checkNow() {
        if (running) startHealthChecks()
    }

    // ---------- servers ----------

    fun parse(server: Server): Result<ParsedLink> = parsed.getOrPut(server.link) { runCatching { ShareLink.parse(server.link) } }

    fun select(id: String) {
        val before = store.selected
        store.selected = id
        selected = id
        // The WARP account is made now, so connecting needn't wait for it.
        if (Warp.isWarp(id) && warpAvailable) work.execute { WarpRunner(app, File(app.filesDir, BridgeVpnService.WARP_LOG_FILE)).prepareAccount() }
        // Picked while still connecting: start again with the new one instead of finishing the old.
        if (status == VpnState.Status.Starting) {
            if (id != before) reconnect()
            return
        }
        val session = VpnState.session
        if (session != null && running) {
            val tag = if (id == AUTO) AUTO.takeIf { session.tags.size > 1 } else session.tags[id]
            if (tag == null) {
                say(R.string.reconnect_needed, action = Message.Action.Reconnect)
            } else {
                work.execute {
                    Clash.select(session.clash, tag)
                    // A server kept ready may not work right now (its address changed, or it went
                    // down): then connecting to it from the start is the honest answer, instead of a
                    // VPN that silently carries nothing. As on Windows (switchServer in core.ts).
                    val works = (1..2).any { Clash.delay(session.clash, tag, 6_000) > 0 }
                    ui {
                        if (VpnState.session !== session || store.selected != id) return@ui
                        if (works) {
                            checkNow()
                        } else {
                            say(R.string.switch_reconnecting)
                            reconnect()
                        }
                    }
                }
            }
        }
    }

    /** The server traffic goes through now: the chosen one, or the one Auto is on. */
    fun activeServer(): Server? {
        val list = servers
        list.firstOrNull { it.id == selected }?.let { return it }
        if (list.size == 1) return list.first()
        val id = currentTag?.let { VpnState.session?.idOf(it) } ?: return null
        return list.firstOrNull { it.id == id }
    }

    val autoSelected get() = servers.size > 1 && selected != Warp.ID && selected != Fox.ID && servers.none { it.id == selected }

    val warpSelected get() = Warp.isWarp(selected)
    val foxSelected get() = Fox.isFox(selected)

    /** Whether the running connection goes through Firefox VPN (see throughWarp). */
    val throughFox get() = running && (currentTag?.let { it == BoxConfig.FOX_TAG } ?: (foxSelected && VpnState.session?.tags?.containsKey(Fox.ID) == true))

    /**
     * Whether the running connection goes through Free WARP: what sing-box uses now (its current
     * outbound), not what is picked, so the dashboard says WARP only while traffic goes there.
     * Before the first check knows, Free WARP picked and in the running config counts.
     */
    val throughWarp get() = running && (currentTag?.let { it == BoxConfig.WARP_TAG } ?: (warpSelected && VpnState.session?.tags?.containsKey(Warp.ID) == true))

    /** A subscription address, or text with share links in it (or a JSON config). */
    fun addText(text: String) {
        val trimmed = text.trim()
        if (Regex("^https?://\\S+$", RegexOption.IGNORE_CASE).matches(trimmed)) {
            addSubscription(trimmed)
            return
        }
        val added = store.addLinks(ShareLink.extract(trimmed))
        reload()
        if (added > 0) say(R.string.added_servers, added) else say(R.string.added_none)
    }

    fun addSubscription(url: String) {
        val existing = store.subscriptions.firstOrNull { it.url == url }
        val subscription = existing ?: Subscription(UUID.randomUUID().toString(), url, Uri.parse(url).host ?: url)
        if (subscription.id in updating) return
        updating = updating + subscription.id
        markBusy(R.string.updating)
        work.execute {
            val result = runCatching { Subscriptions.fetch(url) }
            result.onSuccess { fetched ->
                store.replaceSubscription(subscription.copy(name = fetched.title ?: subscription.name, updatedAt = System.currentTimeMillis(), usage = fetched.usage ?: subscription.usage), fetched.links)
            }
            ui {
                markBusy(null)
                updating = updating - subscription.id
                reload()
                result.onSuccess { say(R.string.sub_added, it.links.size) }
                    .onFailure { say(R.string.sub_failed, subscription.name, it.message ?: it.toString()) }
            }
        }
    }

    /** Every subscription, or (when the app opens) those older than a day. The public list is found again too. */
    fun updateSubscriptions(onlyStale: Boolean, then: (() -> Unit)? = null) {
        val now = System.currentTimeMillis()
        val due = store.subscriptions.filter { !onlyStale || now - it.updatedAt > DateUtils.DAY_IN_MILLIS }
        if (due.isEmpty()) {
            if (!onlyStale && then == null) say(R.string.subs_updated)
            then?.invoke()
            return
        }
        if (due.any { it.public }) findPublic()
        val own = due.filter { !it.public && it.id !in updating }
        if (own.isEmpty()) return run { then?.invoke() }
        markBusy(R.string.updating)
        updating = updating + own.map { it.id }
        // All at once, each on its own thread: one slow panel doesn't hold up the rest.
        val left = java.util.concurrent.atomic.AtomicInteger(own.size)
        val failures = java.util.Collections.synchronizedList(mutableListOf<Pair<String, String>>())
        for (subscription in own) {
            work.execute {
                runCatching { Subscriptions.fetch(subscription.url) }
                    .onSuccess { store.replaceSubscription(subscription.copy(name = it.title ?: subscription.name, updatedAt = System.currentTimeMillis(), usage = it.usage ?: subscription.usage), it.links) }
                    .onFailure { failures += subscription.name to (it.message ?: it.toString()) }
                val last = left.decrementAndGet() == 0
                ui {
                    updating = updating - subscription.id
                    reload()
                    if (last) {
                        markBusy(null)
                        val first = failures.firstOrNull()
                        if (first != null) say(R.string.sub_failed, first.first, first.second) else if (!onlyStale) say(R.string.subs_updated)
                        then?.invoke()
                    }
                }
            }
        }
    }

    fun updateSubscription(subscription: Subscription) {
        if (subscription.public) findPublic() else addSubscription(subscription.url)
    }

    fun findPublic() {
        if (PublicConfigs.SUBSCRIPTION_ID in updating) return
        updating = updating + PublicConfigs.SUBSCRIPTION_ID
        markBusy(R.string.public_downloading)
        work.execute {
            val result = runCatching {
                PublicConfigs.find { step -> ui { busy = if (step == "test") R.string.public_testing else R.string.public_downloading } }
            }
            result.onSuccess { found ->
                if (found.isNotEmpty()) {
                    val subscription = Subscription(PublicConfigs.SUBSCRIPTION_ID, "", app.getString(R.string.public_sub_name), true, System.currentTimeMillis())
                    store.replaceSubscription(subscription, found.map { it.first }) { i, _ -> "Public ${i + 1}" }
                    val delays = found.toMap()
                    store.setDelays(store.servers.filter { it.subscription == subscription.id }.mapNotNull { s -> delays[s.link]?.let { s.id to it } }.toMap())
                }
            }
            ui {
                markBusy(null)
                updating = updating - PublicConfigs.SUBSCRIPTION_ID
                reload()
                result.onSuccess { found -> if (found.isEmpty()) say(R.string.public_none) else say(R.string.public_done, found.size) }
                    .onFailure { say(R.string.public_failed, it.message ?: it.toString()) }
            }
        }
    }

    /** Through the server when connected (a real request), otherwise how fast each address answers. `only` limits it to some servers. */
    fun measure(only: List<Server>? = null) {
        val list = only ?: store.servers
        if (list.isEmpty()) return
        val session = VpnState.session?.takeIf { running }
        val ids = list.map { it.id }.toSet()
        measuring = measuring + ids
        work.execute {
            val results = ConcurrentHashMap<String, Int>()
            val pool = Executors.newFixedThreadPool(if (session != null) 8 else 32)
            try {
                pool.invokeAll(
                    list.map { s ->
                        Callable {
                            val tag = session?.tags?.get(s.id)
                            val p = parse(s).getOrNull()
                            val delay = when {
                                session != null && tag != null -> bestOf { Clash.delay(session.clash, tag) }
                                p == null -> DELAY_FAILED
                                // Hysteria2 and TUIC run over UDP, so a TCP connection says nothing about them.
                                p.outbound.optString("type") in setOf("hysteria2", "tuic") -> null
                                else -> bestOf { Net.tcpDelay(p.host, p.port) }
                            }
                            if (delay != null) results[s.id] = delay
                            Unit
                        }
                    },
                )
            } finally {
                pool.shutdownNow()
            }
            store.setDelays(results)
            ui {
                measuring = measuring - ids
                reload()
            }
        }
    }

    /**
     * A config's delay from PING_TRIES tries, as on Windows (testLatency in core.ts): the first also
     * pays for the handshake and DNS, so it reads high, and one lost packet made a working server
     * look dead. The lowest counts; only misses on every try fail it. The search for public
     * configs keeps one try.
     */
    private fun bestOf(once: () -> Int): Int = Pings.best(List(PING_TRIES) { once() })

    fun removeServer(server: Server) {
        store.removeServer(server.id)
        reload()
    }

    fun removeSubscription(subscription: Subscription) {
        store.removeSubscription(subscription.id)
        reload()
    }

    // ---------- apps ----------

    fun changePerApp(on: Boolean) {
        store.perApp = on
        perApp = on
        if (on || store.apps.isNotEmpty()) localError = null
        noteReconnect()
    }

    fun toggleApp(packageName: String) {
        val chosen = store.apps
        store.apps = if (packageName in chosen) chosen - packageName else chosen + packageName
        chosenApps = store.apps
        localError = null
        noteReconnect()
    }

    fun loadApps() {
        if (installedApps != null) return
        work.execute {
            val pm = app.packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val found = pm.queryIntentActivities(launcher, 0)
                .distinctBy { it.activityInfo.packageName }
                .filter { it.activityInfo.packageName != app.packageName }
                .map { InstalledApp(it.loadLabel(pm).toString(), it.activityInfo.packageName, runCatching { it.loadIcon(pm) }.getOrNull()) }
                .sortedBy { it.label.lowercase() }
            ui { installedApps = found }
        }
    }

    // ---------- settings ----------

    /** Updates every subscription and then tests every server: the dashboard's refresh. */
    fun refreshAll() {
        updateSubscriptions(onlyStale = false) { measure() }
    }

    fun changeDetailedLog(on: Boolean) {
        store.detailedLog = on
        detailedLog = on
        noteReconnect()
    }

    fun changeFakeIp(on: Boolean) {
        store.fakeIp = on
        fakeIp = on
        noteReconnect()
    }

    /**
     * Picks Free WARP's location. That also puts Free WARP in use, and a connection already up
     * connects again with it, as on Windows.
     */
    fun changeWarpLocation(location: String) {
        val changed = location != warpLocation || !warpSelected
        store.warpLocation = location
        warpLocation = location
        if (!warpSelected) {
            store.selected = Warp.ID
            selected = Warp.ID
            if (warpAvailable) work.execute { WarpRunner(app, File(app.filesDir, BridgeVpnService.WARP_LOG_FILE)).prepareAccount() }
        }
        if (changed && status != VpnState.Status.Stopped) reconnect()
    }

    // ---------- Firefox VPN ----------

    fun foxCore() = FoxCore.get(app)

    private var foxPretend = false

    private fun foxProblem(e: Throwable): String = (e as? FoxException)?.let { app.getString(it.res) } ?: e.message ?: e.toString()

    /** Asks the core for the accounts and locations; starts it the first time. */
    fun loadFox() {
        if (!foxAvailable || foxPretend) return
        work.execute {
            runCatching { foxCore().accounts() to foxCore().locations() }
                .onSuccess { (accounts, locations) ->
                    ui {
                        foxAccounts = accounts
                        // Opening the box measures the locations by itself, connected or not, at most every 10 minutes, as on Windows.
                        if (accounts.any { it.ready } && System.currentTimeMillis() - foxMeasuredAt >= FOX_PING_EVERY_MS) pingFox(fresh = false)
                        if (locations.isNotEmpty()) foxLocations = locations
                        foxError = null
                    }
                }
                .onFailure { e -> ui { foxError = foxProblem(e) } }
        }
    }

    /** Puts Firefox VPN in use, connecting again if a connection is up. */
    fun selectFox() {
        if (foxSelected) return
        store.selected = Fox.ID
        selected = Fox.ID
        if (status != VpnState.Status.Stopped) reconnect()
    }

    /** Picks Firefox VPN's location; it also puts Firefox VPN in use, and a connection up connects again. */
    fun changeFoxLocation(code: String) {
        val changed = code != foxLocation || !foxSelected
        store.foxLocation = code
        foxLocation = code
        if (!foxSelected) {
            store.selected = Fox.ID
            selected = Fox.ID
        }
        if (changed && status != VpnState.Status.Stopped) reconnect()
    }

    /** Puts this Mozilla account in use; a connection through Firefox VPN moves to it. */
    fun activateFoxAccount(id: String) {
        work.execute {
            runCatching { foxCore().activateAccount(id) }.onFailure { e -> ui { foxError = foxProblem(e) } }
            loadFox()
        }
    }

    fun removeFoxAccount(id: String) {
        work.execute {
            runCatching { foxCore().removeAccount(id) }.onFailure { e -> ui { foxError = foxProblem(e) } }
            loadFox()
        }
    }

    /** Measures every location, connected or not (signed in), up to two minutes. */
    private var foxMeasuredAt = 0L

    fun pingFox(fresh: Boolean = true) {
        if (foxPinging || foxPretend || foxAccounts?.any { it.ready } != true) return
        foxMeasuredAt = System.currentTimeMillis()
        foxPinging = true
        work.execute {
            runCatching { foxCore().pingLocations(fresh) }
                .onSuccess { ui { foxLocations = it } }
                // A measurement Bridge started by itself fails quietly; the saved pings stay.
                .onFailure { e -> if (fresh) ui { foxError = foxProblem(e) } }
            ui { foxPinging = false }
        }
    }

    /** For PageShots only: Firefox VPN with accounts and locations, without its core. */
    internal fun pretendFox(accounts: List<Fox.Account>, locations: List<Fox.Location>) {
        foxPretend = true
        foxAccounts = accounts
        foxLocations = locations
        foxError = null
    }

    fun changeBypassIran(on: Boolean) {
        store.bypassIran = on
        bypassIran = on
        noteReconnect()
    }

    // ---------- the log ----------

    /** What sing-box and Xray wrote during the last connection. */
    fun readLog(): String {
        val box = readTail(File(app.filesDir, BridgeVpnService.LOG_FILE))
        val xray = readTail(File(app.filesDir, BridgeVpnService.XRAY_LOG_FILE), 32 * 1024)
        val warp = readTail(File(app.filesDir, BridgeVpnService.WARP_LOG_FILE), 32 * 1024)
        val fox = readTail(File(app.filesDir, FoxCore.LOG_FILE), 32 * 1024)
        return listOf(warp, fox, box, xray).filter { it.isNotBlank() }.joinToString("\n")
    }

    private fun readTail(file: File, max: Long = 64 * 1024): String {
        if (!file.exists()) return ""
        return runCatching {
            RandomAccessFile(file, "r").use { f ->
                val start = (f.length() - max).coerceAtLeast(0)
                f.seek(start)
                val bytes = ByteArray((f.length() - start).toInt())
                f.readFully(bytes)
                String(bytes, Charsets.UTF_8).let { if (start > 0) it.substringAfter('\n') else it }
            }
        }.getOrDefault("")
    }

    companion object {
        const val TRACE_URL = "https://www.cloudflare.com/cdn-cgi/trace"
    }
}
