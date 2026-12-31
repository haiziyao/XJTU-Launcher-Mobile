package cn.xjtu.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.AgendaEvent
import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.design.Appearance
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.feature.home.Today
import java.time.LocalDate
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeGlassTest {
    @get:Rule val ui = createComposeRule()

    @Test fun homeShowsWallpaperThroughLightGlass() = verifyGlass(false)
    @Test fun homeShowsWallpaperThroughDarkGlass() = verifyGlass(true)

    private fun verifyGlass(dark: Boolean) {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("home", 0).edit().putBoolean("rotateWidgets", false).commit()
        val look = Appearance(app).apply {
            chooseColorMode(if (dark) 2 else 1)
            glass = true
            hasImage = true
            opacity = 100
        }
        val wall = mutableStateOf(Color.Black)
        val day = LocalDate.of(2026, 12, 30)
        val events = listOf(
            AgendaEvent(false, "实验报告", day, "20:00", "大学物理"),
            AgendaEvent(true, "线性代数", day, "14:00", "主楼 C204", seat = "046")
        )
        lateinit var host: View
        ui.setContent {
            LauncherTheme {
                CompositionLocalProvider(LocalLook provides look) {
                    host = LocalView.current
                    Box(Modifier.fillMaxSize().background(wall.value)) {
                        Today(day, {}, listOf(Course("微课检查", "教二", day, 1, 2)), today = day,
                            events = events, pins = emptyList(), shortcut = {}) {}
                    }
                }
            }
        }
        ui.mainClock.advanceTimeBy(3_300)
        fun frame(background: Color): Bitmap {
            ui.runOnIdle { wall.value = background }
            return ui.runOnIdle {
                Bitmap.createBitmap(host.width, host.height, Bitmap.Config.ARGB_8888).also { host.draw(Canvas(it)) }
            }
        }
        // Compare actual nested backgrounds. A white overlay can mask a transparent outer pane.
        fun transmission(node: SemanticsNodeInteraction): Float {
            val bounds = node.fetchSemanticsNode().boundsInRoot
            val black = frame(Color.Black)
            val white = frame(Color.White)
            val a = black.asImageBitmap().toPixelMap()
            val b = white.asImageBitmap().toPixelMap()
            var total = 0f
            var count = 0
            for (y in bounds.top.toInt() + 6 until bounds.bottom.toInt() - 6) {
                for (x in bounds.left.toInt() + 6 until bounds.right.toInt() - 6) {
                    total += b[x, y].red - a[x, y].red
                    count++
                }
            }
            black.recycle()
            white.recycle()
            return total / count
        }
        assertTrue(transmission(ui.onNodeWithContentDescription("搜索")) > .08f)
        listOf("日历" to "日历", "微课表" to "微课检查", "待办" to "实验报告", "考试" to "线性代数")
            .forEach { (label, sample) ->
                ui.onNodeWithText(label).performClick()
                ui.mainClock.advanceTimeBy(600)
                ui.onNodeWithText(label).assertIsSelected()
                assertTrue(label, transmission(ui.onNodeWithText(sample)) > .08f)
            }
        ui.onNodeWithText("座位号 046").assertIsDisplayed()
        ui.runOnIdle { look.glass = false }
        assertTrue(transmission(ui.onNodeWithText("线性代数")) < .01f)
    }
}
