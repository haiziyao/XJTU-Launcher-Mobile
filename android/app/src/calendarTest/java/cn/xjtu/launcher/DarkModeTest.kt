package cn.xjtu.launcher

import android.app.Application
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.feature.profile.WallpaperPage
import cn.xjtu.launcher.platform.wallpaper.Wallpaper
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DarkModeTest {
    @get:Rule val ui = createComposeRule()
    private val app: Application get() = RuntimeEnvironment.getApplication()

    private fun configuration(night: Boolean) = Configuration(app.resources.configuration).apply {
        val flag = if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or flag
    }

    @Test fun followsSystemUntilManualOverrideAndRestoresSelection() {
        val system = mutableStateOf(configuration(false))
        lateinit var look: Appearance
        ui.setContent {
            CompositionLocalProvider(LocalConfiguration provides system.value) {
                LauncherTheme {
                    look = LocalLook.current
                    Box(Modifier.verticalScroll(rememberScrollState())) {
                        WallpaperPage(Wallpaper(null, {}, {}))
                    }
                }
            }
        }
        fun expect(label: String, dark: Boolean) {
            ui.onNodeWithText(label).assertIsSelected()
            ui.runOnIdle {
                assertEquals(dark, look.dark)
                val context = app.createConfigurationContext(system.value)
                assertEquals(dark, isDarkAppearance(context))
                assertEquals(dark, Appearance(context).dark)
            }
        }
        expect("跟随系统", false)
        ui.runOnIdle { system.value = configuration(true) }
        expect("跟随系统", true)
        ui.onNodeWithText("浅色").performClick()
        expect("浅色", false)
        ui.onNodeWithText("深色").performClick()
        ui.runOnIdle { system.value = configuration(false) }
        expect("深色", true)
        ui.onNodeWithText("跟随系统").performClick()
        expect("跟随系统", false)
    }

    @Test fun darkGlassDrawsNeutralRoundedPanelOnPureBlack() {
        Appearance(app).apply {
            mode = 2
            glass = true
            saveWall()
            chooseColorMode(2)
        }
        lateinit var host: View
        ui.setContent {
            LauncherTheme {
                host = LocalView.current
                assertEquals(Color.Black, MaterialTheme.colorScheme.background)
                assertNull(LocalEtching.current)
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    ThemeBackground()
                    Box(Modifier.size(120.dp).skinPanel())
                }
            }
        }
        ui.runOnIdle {
            val image = Bitmap.createBitmap(host.width, host.height, Bitmap.Config.ARGB_8888)
            host.draw(Canvas(image))
            val pixels = image.asImageBitmap().toPixelMap()
            val x = host.width / 2
            val y = host.height / 2
            assertEquals(Color.Black, pixels[8, 8])
            assertEquals(Color.Black, pixels[x - 59, y - 59])
            for (offset in listOf(-36, 0, 36)) {
                val panel = pixels[x + offset, y + offset]
                assertTrue(panel.luminance() in 0.002f..0.05f)
                assertEquals(panel.red, panel.green, .005f)
                assertEquals(panel.red, panel.blue, .005f)
            }
        }
    }

    @Test fun lightModeRecoversOriginalSeasonPhotoAndAccentPreferences() {
        val swatch = 0xff2c8653.toInt()
        val original = Appearance(app) { false }.apply {
            mode = 2
            glass = true
            shade = 24
            opacity = 45
            blur = 2.5f
            chooseAccent(swatch)
            saveWall()
        }
        val before = listOf(original.sky, original.mist, original.accent, original.panel)
        original.chooseColorMode(2)
        val night = Appearance(app) { false }
        assertTrue(night.dark)
        assertEquals(NO_SEASON, night.season)
        assertTrue(night.accent.luminance() > night.surface.luminance())
        assertTrue(night.panel.alpha < 1f)
        night.hasImage = true
        assertTrue(night.wallShade > .24f)
        assertTrue(night.panel.alpha > .45f)
        night.chooseColorMode(1)
        val light = Appearance(app) { true }
        assertFalse(light.dark)
        assertTrue(light.glass)
        assertEquals(2, light.season)
        assertEquals(swatch, light.accentChoice)
        assertEquals(before, listOf(light.sky, light.mist, light.accent, light.panel))
        light.hasImage = true
        assertEquals(NO_SEASON, light.season)
        assertEquals(.24f, light.wallShade, .001f)
        assertEquals(.45f, light.panel.alpha, .005f)
        assertEquals(2.5f, light.blur, 0f)
    }
}
