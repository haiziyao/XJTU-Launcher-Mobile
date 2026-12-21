package cn.xjtu.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.design.components.BottomBar
import cn.xjtu.launcher.design.components.LauncherButton
import cn.xjtu.launcher.design.components.LauncherIconButton
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PressFeedbackTest {
    @get:Rule val ui = createComposeRule()

    private lateinit var view: View

    // Draw the Compose host directly so paused-clock frames need no PixelCopy.
    private fun pixels() = ui.runOnIdle {
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(image))
        image.asImageBitmap().toPixelMap()
    }

    @Test fun iconWaveStaysInsideCircleAndCancelRestoresSurface() {
        var clicks = 0
        ui.setContent {
            LauncherTheme {
                view = LocalView.current
                Box(Modifier.background(Color.White).testTag("surface")) {
                    LauncherIconButton({ clicks++ }, Modifier.testTag("icon")) {}
                }
            }
        }
        val icon = ui.onNodeWithTag("icon")
        val initial = pixels()
        val c = icon.fetchSemanticsNode().boundsInRoot.center.x.toInt()
        ui.mainClock.autoAdvance = false
        icon.performTouchInput { down(center) }
        ui.mainClock.advanceTimeBy(180)
        val pressed = pixels()
        assertEquals(initial[6, 6], pressed[6, 6])
        assertTrue(pressed[c, c].blue > pressed[c, c].red)
        assertTrue(pressed[c, c].red < pressed[c + 14, c].red)
        icon.performTouchInput { cancel() }
        ui.mainClock.advanceTimeBy(600)
        assertEquals(0, clicks)
        assertEquals(initial[c, c], pixels()[c, c])
        ui.mainClock.autoAdvance = true
        icon.performClick()
        assertEquals(1, clicks)
    }

    @Test fun bottomBarWaveNeverPaintsTheRectangularCorners() {
        ui.setContent {
            LauncherTheme {
                view = LocalView.current
                BottomBar(0) {}
            }
        }
        val tab = ui.onNodeWithText("社区")
        val bounds = tab.fetchSemanticsNode().boundsInRoot
        val x = bounds.left.toInt()
        val y = bounds.top.toInt()
        val initial = pixels()
        ui.mainClock.autoAdvance = false
        tab.performTouchInput { down(center) }
        ui.mainClock.advanceTimeBy(280)
        val pressed = pixels()
        assertEquals(initial[x + 3, y + 3], pressed[x + 3, y + 3])
        val middle = bounds.center.y.toInt()
        assertTrue(pressed[x + 10, middle].red < initial[x + 10, middle].red)
        assertTrue(pressed[x + 10, middle].blue > pressed[x + 10, middle].red)
        tab.performTouchInput { up() }
        ui.mainClock.advanceTimeBy(600)
        assertEquals(initial[x + 10, middle], pixels()[x + 10, middle])
        ui.mainClock.autoAdvance = true
    }

    @Test fun scrollCancelsRowPressWithoutBlockingTheGesture() {
        var clicks = 0
        ui.setContent {
            LauncherTheme {
                Column(Modifier.height(160.dp).verticalScroll(rememberScrollState())) {
                    repeat(8) { index ->
                        Box(Modifier.size(120.dp, 80.dp).testTag("row$index").clickable { clicks++ })
                    }
                }
            }
        }
        val row = ui.onNodeWithTag("row1")
        row.performTouchInput {
            down(center)
            advanceEventTime(160)
            moveBy(androidx.compose.ui.geometry.Offset(0f, -60f))
            moveBy(androidx.compose.ui.geometry.Offset(0f, -20f))
            up()
        }
        ui.waitForIdle()
        assertEquals(0, clicks)
        assertTrue(row.fetchSemanticsNode().boundsInRoot.top < 80f)
    }

    @Test fun tabsRetainSelectionSemanticsAndDisabledButtonCannotFire() {
        val events = mutableListOf<Int>()
        ui.setContent {
            LauncherTheme {
                Column {
                    BottomBar(0, events::add)
                    LauncherButton({ events.add(99) }, enabled = false) { Text("不可用") }
                }
            }
        }
        ui.onNodeWithText("首页").assertIsSelected()
        ui.onNodeWithText("社区").assertIsNotSelected().performClick()
        ui.onNodeWithText("课表").performClick()
        ui.onNodeWithText("不可用").assertIsNotEnabled().performTouchInput { click() }
        assertEquals(listOf(2, 1), events)
    }
}
