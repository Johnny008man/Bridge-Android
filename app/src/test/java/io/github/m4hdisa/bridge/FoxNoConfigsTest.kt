package io.github.m4hdisa.bridge

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Firefox VPN on a phone with no configs of its own: the box opens, and a location puts it in use. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class FoxNoConfigsTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val out = System.getenv("BRIDGE_SHOTS")

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    private fun shot(name: String) {
        if (out != null) compose.onRoot().captureRoboImage(File(out, "nocfg-$name.png").path)
    }

    @Test
    fun `Firefox VPN works without configs`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("bridge", Context.MODE_PRIVATE).edit().clear().commit()
        Store(context).apply { perApp = false; telegramAsked = true }
        val libs = File("build/shot-libs").absoluteFile.apply { mkdirs() }
        File(libs, "libaether.so").writeText("")
        File(libs, "libfox.so").writeText("")
        context.applicationInfo.nativeLibraryDir = libs.path
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var model: AppModel
            scenario.onActivity {
                model = App.model(it)
                model.closeUpdateSheet()
                it.show(Screen.Servers)
                model.pretendFox(
                    listOf(Fox.Account("1", "a@example.com", "ready", true, false, 50_000_000_000, 1_000_000_000, null)),
                    listOf(Fox.Location("DE", "DE", "Frankfurt", 96), Fox.Location("NL", "NL", "Amsterdam", 118)),
                )
            }
            idle()
            shot("servers")
            compose.onAllNodesWithText(context.getString(R.string.fox_name)).onFirst().performClick()
            idle()
            shot("fox-open")
            assertEquals(Fox.ID, model.selected)
            compose.onAllNodesWithText(context.getString(R.string.warp_name)).onFirst().performClick()
            idle()
            assertEquals(Warp.ID, model.selected)
            compose.onAllNodesWithText(context.getString(R.string.fox_name)).onFirst().performClick()
            idle()
            shot("fox-again")
            compose.onAllNodesWithText("Amsterdam", substring = true).onFirst().performScrollTo().performClick()
            idle()
            shot("fox-nl")
            assertEquals(Fox.ID, model.selected)
            assertEquals("NL", model.foxLocation)
            // Home offers to connect, not to add a config.
            scenario.onActivity { it.show(Screen.Home) }
            idle()
            shot("home")
            compose.onAllNodesWithText(context.getString(R.string.connect)).onFirst().assertExists()
        }
    }
}
