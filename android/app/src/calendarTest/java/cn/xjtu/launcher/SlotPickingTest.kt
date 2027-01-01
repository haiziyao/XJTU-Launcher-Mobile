package cn.xjtu.launcher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.schedule.ScheduleGrid
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w420dp-h840dp-mdpi")
class SlotPickingTest {
    @get:Rule val ui = createComposeRule()
    private val monday = LocalDate.of(2026, 3, 2)

    @Test fun emptyWeekKeepsTenFullRowsAndScrollsToEleven() {
        val taps = mutableListOf<Pair<LocalDate, Int>>()
        ui.setContent {
            LauncherTheme {
                Box(Modifier.size(400.dp, 606.dp)) {
                    ScheduleGrid(monday, monday, emptyList(), false, null, {},
                        add = { day, slot -> taps += day to slot }, open = {})
                }
            }
        }
        fun slot(n: Int) = ui.onNodeWithContentDescription("3月2日第${n}节添加课程")
        // Ten 54 dp rows below the 66 dp header. The extra row must not shrink the others.
        val first = slot(1).getUnclippedBoundsInRoot()
        val tenth = slot(10).getUnclippedBoundsInRoot()
        assertEquals(540.dp, tenth.bottom - first.top)
        slot(3).performTouchInput { click() }
        slot(11).performScrollTo().assertIsDisplayed().performTouchInput { click() }
        ui.runOnIdle { assertEquals(listOf(monday to 3, monday to 11), taps) }
    }

    @Test fun longPressStartsSelectionAndTapsToggleWithoutOpeningTheForm() {
        var chosen by mutableStateOf(emptySet<Pair<LocalDate, Int>>())
        var selecting by mutableStateOf(false)
        val taps = mutableListOf<Pair<LocalDate, Int>>()
        val course = Course("测试课", "东二", monday, 1, 2)
        var opened = emptyList<Course>()
        ui.setContent {
            LauncherTheme {
                ScheduleGrid(monday, monday, listOf(course), true, null, {},
                    add = { day, slot -> taps += day to slot },
                    chosen = chosen,
                    onHold = { day, slot -> chosen = setOf(day to slot); selecting = true },
                    onToggle = if (!selecting) null else { day, slot ->
                        val item = day to slot
                        chosen = if (item in chosen) chosen - item else chosen + item
                    },
                    open = { opened = it })
            }
        }
        ui.onNodeWithContentDescription("3月2日第3节添加课程").performTouchInput { longClick() }
        val first = ui.onNodeWithContentDescription("3月2日第3节选择时段")
        val sunday = ui.onNodeWithContentDescription("3月8日第5节选择时段")
        first.assertIsSelected()
        sunday.assertIsNotSelected().performTouchInput { click() }
        sunday.assertIsSelected()
        first.performTouchInput { click() }
        first.assertIsNotSelected()
        ui.onNodeWithContentDescription("3月2日第1节选择时段").assertDoesNotExist()
        ui.onNodeWithContentDescription("测试课，东二，第1至2节").performClick()
        ui.runOnIdle {
            assertEquals(setOf(monday.plusDays(6) to 5), chosen)
            assertTrue(taps.isEmpty())
            assertEquals(listOf(course), opened)
        }
    }
}
