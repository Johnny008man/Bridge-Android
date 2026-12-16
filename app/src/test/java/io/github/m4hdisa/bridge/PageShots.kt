package io.github.m4hdisa.bridge

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Draws every page on the build machine (Robolectric), in English and Persian, so the design can
 * be checked without a phone. Runs only when BRIDGE_SHOTS names a folder for the pictures.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class PageShots {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val out = System.getenv("BRIDGE_SHOTS")
    private val uuid = "b831381d-6324-4d53-ad4f-8cda48b30811"

    @Before
    fun seed() {
        assumeTrue("set BRIDGE_SHOTS to draw the pages", out != null)
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("bridge", Context.MODE_PRIVATE).edit().clear().commit()
        val store = Store(context)
        val now = System.currentTimeMillis()
        val sub = Subscription("sub", "https://panel.example.com/sub/abc123", "My provider", updatedAt = now - 3_600_000, usage = Usage(12_400_000_000, 50_000_000_000, now / 1000 + 18 * 86_400))
        // Free WARP shows as it does on a phone that has Aether.
        val libs = File("build/shot-libs").absoluteFile.apply { mkdirs() }
        File(libs, "libaether.so").writeText("")
        File(libs, "libfox.so").writeText("")
        context.applicationInfo.nativeLibraryDir = libs.path
        store.replaceSubscription(
            sub,
            listOf(
                "vless://$uuid@de1.example.com:443?type=tcp&security=reality&sni=www.google.com&pbk=KEY#🇩🇪 Germany Reality",
                "vless://$uuid@nl1.example.com:443?type=xhttp&security=tls&sni=nl1.example.com#Amsterdam xhttp",
                "trojan://pw@fi1.example.com:443?type=ws&security=tls#Helsinki",
                "wireguard://x@wg.example.com:51820#WireGuard",
            ),
        )
        store.addLinks(listOf("vmess://" + Base64Text.encode("""{"v":"2","ps":"Tokyo","add":"jp1.example.com","port":"443","id":"$uuid","net":"grpc","tls":"tls","path":"g"}""")))
        val ids = store.servers.associate { it.name to it.id }
        store.setDelays(mapOf(ids.getValue("🇩🇪 Germany Reality") to 84, ids.getValue("Amsterdam xhttp") to 412, ids.getValue("Helsinki") to -1, ids.getValue("Tokyo") to 162))
        store.selected = ids.getValue("🇩🇪 Germany Reality")
        store.perApp = false
        store.telegramAsked = true
    }

    private fun store() = Store(ApplicationProvider.getApplicationContext())

    private fun shoot(prefix: String) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            // The model outlives one test; the update sheet the last one opened would cover these.
            scenario.onActivity { App.model(it).closeUpdateSheet() }
            for (screen in Screen.entries) {
                scenario.onActivity { it.show(screen) }
                shadowOf(Looper.getMainLooper()).idle()
                compose.waitForIdle()
                compose.onRoot().captureRoboImage(File(out, "$prefix-${screen.name.lowercase()}.png").path)
            }
            VpnState.set(VpnState.Status.Running)
            scenario.onActivity { it.show(Screen.Home) }
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity {
                App.model(it).pretend(
                    Health(Health.State.Ok, 84, "203.0.113.24", "DE", "Frankfurt am Main", 50.1 to 8.7, 1L),
                    "IR",
                    Traffic(808_000, 22_500, 412_000_000, 18_300_000),
                )
            }
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            compose.onRoot().captureRoboImage(File(out, "$prefix-home-connected.png").path)
            VpnState.set(VpnState.Status.Stopped)
            shadowOf(Looper.getMainLooper()).idle()
            // Free WARP chosen, while it looks for a way through.
            scenario.onActivity { App.model(it).select(Warp.ID) }
            VpnState.set(VpnState.Status.Starting)
            VpnState.progress(R.string.progress_warp_search)
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            compose.onRoot().captureRoboImage(File(out, "$prefix-home-warp-connecting.png").path)
            VpnState.set(VpnState.Status.Stopped)
            scenario.onActivity { it.show(Screen.Servers) }
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            compose.onRoot().captureRoboImage(File(out, "$prefix-servers-warp.png").path)
            // Its box opened in place, with Germany picked.
            val context = ApplicationProvider.getApplicationContext<Context>()
            compose.onAllNodesWithText(context.getString(R.string.warp_name)).onFirst().performClick()
            scenario.onActivity { App.model(it).changeWarpLocation("DE") }
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            compose.onRoot().captureRoboImage(File(out, "$prefix-servers-warp-open.png").path)
            // Its server name page: names a scan found, one the user picked and one that was cut; then while scanning.
            val hour = 3_600_000L
            val names = Warp.Names("www.chess.com", true, listOf("www.chess.com", "nodejs.org", "www.riotgames.com"), mapOf("openai.com" to System.currentTimeMillis() - 2 * hour), mapOf("www.chess.com" to 1_400L, "nodejs.org" to 1_900L))
            scenario.onActivity { App.model(it).pretendNames(names, null, AppModel.ScanEnd.Done to 3) }
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            compose.onAllNodesWithText(context.getString(R.string.sni_title)).onFirst().performScrollTo()
            compose.waitForIdle()
            compose.onRoot().captureRoboImage(File(out, "$prefix-servers-warp-sni-row.png").path)
            compose.onAllNodesWithText(context.getString(R.string.sni_title)).onFirst().performClick()
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            compose.onAllNodes(isRoot()).onLast().captureRoboImage(File(out, "$prefix-sni.png").path)
            val batch = SniBatch.Run(
                names = listOf("torob.com", "www.chess.com", "api.myket.ir", "openai.com"),
                results = mapOf("torob.com" to WarpRunner.Tried.Works, "www.chess.com" to WarpRunner.Tried.Cut),
                testing = setOf("api.myket.ir"),
            )
            scenario.onActivity { App.model(it).pretendNames(names, null, null, batch) }
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            compose.onAllNodesWithText(context.getString(R.string.sni_batch_testing)).onFirst().performScrollTo()
            compose.waitForIdle()
            compose.onAllNodes(isRoot()).onLast().captureRoboImage(File(out, "$prefix-sni-batch.png").path)
            compose.onAllNodesWithText("api.myket.ir").onFirst().performScrollTo()
            compose.waitForIdle()
            compose.onAllNodes(isRoot()).onLast().captureRoboImage(File(out, "$prefix-sni-batch-results.png").path)
            val finished = SniBatch.Run(
                names = listOf("torob.com", "www.chess.com", "api.myket.ir", "openai.com"),
                results = mapOf(
                    "torob.com" to WarpRunner.Tried.Works,
                    "www.chess.com" to WarpRunner.Tried.Cut,
                    "api.myket.ir" to WarpRunner.Tried.NotServed,
                    "openai.com" to WarpRunner.Tried.Works,
                ),
                running = false,
            )
            scenario.onActivity { App.model(it).pretendNames(names, null, null, finished) }
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            compose.onAllNodesWithText(context.getString(R.string.sni_batch_done, 2, 4)).onFirst().performScrollTo()
            compose.waitForIdle()
            compose.onAllNodes(isRoot()).onLast().captureRoboImage(File(out, "$prefix-sni-batch-done.png").path)
            scenario.onActivity { App.model(it).pretendNames(names.pick(null), AppModel.Scan(47, 126, 2)) }
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            compose.onAllNodes(isRoot()).onLast().captureRoboImage(File(out, "$prefix-sni-scanning.png").path)
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            // Connected through it: the exit in Germany, then Psiphon not connecting and WARP alone leaving from Iran.
            VpnState.set(VpnState.Status.Running)
            scenario.onActivity { it.show(Screen.Home) }
            shadowOf(Looper.getMainLooper()).idle()
            for ((name, exit) in listOf("home-warp-connected" to Health(Health.State.Ok, 412, "198.51.100.24", "DE", null, 50.1 to 8.7, 1L), "home-warp-fell-back" to Health(Health.State.Ok, 186, "198.51.100.24", "IR", null, null, 1L))) {
                scenario.onActivity { App.model(it).pretend(exit, "IR", Traffic(808_000, 22_500, 412_000_000, 18_300_000), BoxConfig.WARP_TAG) }
                shadowOf(Looper.getMainLooper()).idle()
                compose.waitForIdle()
                compose.onRoot().captureRoboImage(File(out, "$prefix-$name.png").path)
            }
            VpnState.set(VpnState.Status.Stopped)
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity { it.show(Screen.Servers) }
            shadowOf(Looper.getMainLooper()).idle()
            // Firefox VPN with two Mozilla accounts, its box opened in place.
            val reset = java.time.Instant.ofEpochMilli(System.currentTimeMillis() + 18 * 86_400_000L).toString()
            val accounts = listOf(
                Fox.Account("1", "sara.k@example.com", "ready", true, false, 50_000_000_000, 34_100_000_000, reset),
                Fox.Account("2", "navid.r@example.com", "ready", false, false, 50_000_000_000, 6_200_000_000, reset),
            )
            val places = listOf("DE" to "Frankfurt", "NL" to "Amsterdam", "GB" to "London", "FR" to "Paris", "US" to "New York", "JP" to "Tokyo")
                .mapIndexed { i, (code, city) -> Fox.Location(code, code, city, listOf(96, 118, 141, 132, 238, -1)[i]) }
            scenario.onActivity {
                App.model(it).pretendFox(accounts, places)
                App.model(it).changeFoxLocation("DE")
            }
            shadowOf(Looper.getMainLooper()).idle()
            compose.onAllNodesWithText(context.getString(R.string.fox_name)).onFirst().performClick()
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            compose.onRoot().captureRoboImage(File(out, "$prefix-servers-fox.png").path)
            compose.onAllNodesWithText(context.getString(R.string.fox_add_account)).onFirst().performClick()
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            compose.onAllNodes(isRoot()).onLast().captureRoboImage(File(out, "$prefix-fox-sign-in.png").path)
            // Connected through Firefox VPN, in Germany.
            VpnState.set(VpnState.Status.Running)
            scenario.onActivity { it.show(Screen.Home) }
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity { App.model(it).pretend(Health(Health.State.Ok, 96, "198.51.100.40", "DE", "Frankfurt am Main", 50.1 to 8.7, 1L), "IR", Traffic(808_000, 22_500, 412_000_000, 18_300_000), BoxConfig.FOX_TAG) }
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            compose.onRoot().captureRoboImage(File(out, "$prefix-home-fox-connected.png").path)
            VpnState.set(VpnState.Status.Stopped)
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity { it.show(Screen.Servers) }
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity { App.model(it).select(store().servers.first().id) }
            shadowOf(Looper.getMainLooper()).idle()
            val notes = "- **Dashboard:** a new look.\n- Faster updates.\n\n---\n\n<div dir=\"rtl\">\n\n- **داشبورد:** ظاهر تازه.\n- به‌روزرسانی سریع‌تر.\n\n</div>"
            scenario.onActivity { App.model(it).pretendUpdate(UpdateInfo("0.4.5", "https://example.com/a.apk", 60_153_386, null, notes)) }
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            compose.onAllNodes(isRoot()).onLast().captureRoboImage(File(out, "$prefix-update.png").path)
            scenario.onActivity { App.model(it).postponeUpdate() }
            // The Telegram channel, offered once a little after Bridge opens.
            scenario.onActivity { it.show(Screen.Home); App.model(it).pretendTelegramInvite() }
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            compose.onAllNodes(isRoot()).onLast().captureRoboImage(File(out, "$prefix-telegram.png").path)
            scenario.onActivity { App.model(it).closeTelegramInvite() }
        }
    }

    @Test
    @Config(qualifiers = "en-w400dp-h840dp-xxhdpi")
    fun english() = shoot("en")

    @Test
    @Config(qualifiers = "fa-w400dp-h840dp-xxhdpi")
    fun persian() = shoot("fa")

    @Test
    @Config(qualifiers = "en-w320dp-h640dp-xxhdpi")
    fun aNarrowPhone() = shoot("narrow")
}
