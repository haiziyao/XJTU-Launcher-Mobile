package cn.xjtu.launcher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import cn.xjtu.launcher.design.LauncherTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cn.xjtu.launcher.data.AgendaEvent
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.data.rememberCourseEdits
import cn.xjtu.launcher.feature.campus.Campus
import cn.xjtu.launcher.feature.home.Today
import cn.xjtu.launcher.feature.schedule.Week
import java.time.LocalDate
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp-mdpi")
class CalendarLayoutTest {
    @get:Rule val ui = createComposeRule()

    @Test fun monthBrowseDoesNotSelectOrFetchAndReturnResetsToday() {
        val today = LocalDate.of(2026, 2, 22)
        var day by mutableStateOf(today)
        var home by mutableStateOf(true)
        val taps = mutableListOf<LocalDate>()
        ui.setContent {
            cn.xjtu.launcher.app.OnHomeEntry(home) { day = today }
            if (home) LauncherTheme {
                Today(day, { day = it; taps += it }, emptyList(), wallpaper = false, today = today) {}
            }
        }
        ui.onNodeWithContentDescription("2月22日 星期日").assertIsSelected()
        ui.onNodeWithContentDescription("下个月").performClick()
        ui.onNodeWithContentDescription("3月22日 星期日").assertIsNotSelected()
        ui.onNodeWithText("当天暂无安排").assertDoesNotExist()
        assertTrue(taps.isEmpty())
        ui.onNodeWithContentDescription("3月23日 星期一").performClick()
        ui.onNodeWithContentDescription("3月23日 星期一").assertIsSelected()
        ui.onNodeWithText("当天暂无安排").assertExists()
        ui.runOnIdle { assertTrue(taps == listOf(today.plusDays(29))); home = false }
        ui.runOnIdle { assertTrue(day == today.plusDays(29)); home = true }
        ui.onNodeWithContentDescription("2月22日 星期日").assertIsSelected()
        ui.onNodeWithText("当天暂无安排").assertDoesNotExist()
    }

    @Test fun narrowLargeTextLeavesWeekAndSearchClear() {
        val today = LocalDate.of(2026, 12, 22)
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                LauncherTheme { Box(Modifier.width(320.dp)) {
                    Today(today, {}, emptyList(), wallpaper = false, today = today,
                        termStart = today.minusWeeks(14), refresh = {}, changeWallpaper = {}, shortcut = {}) {}
                } }
            }
        }
        val badge = ui.onNodeWithText("第 15 周").assertIsDisplayed().getUnclippedBoundsInRoot()
        val refresh = ui.onNodeWithContentDescription("刷新日程").getUnclippedBoundsInRoot()
        assertTrue(badge.right <= refresh.left && badge.bottom - badge.top < 40.dp)
        val search = ui.onNodeWithContentDescription("搜索").getUnclippedBoundsInRoot()
        val first = ui.onNodeWithText("图书馆").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(first.right < search.left)
        ui.onNodeWithText("课程").performScrollTo().assertIsDisplayed()
    }

    @Test fun headerAboveGridEvenAfterSixRowMonthAndFontChange() {
        var scale by mutableFloatStateOf(1f)
        val march = LocalDate.of(2026, 3, 1)
        ui.setContent {
            var date by remember { mutableStateOf(march) }
            CompositionLocalProvider(LocalDensity provides Density(1f, scale)) {
                LauncherTheme { Box(Modifier.width(320.dp)) {
                    Today(date, { date = it }, emptyList(), wallpaper = false, today = march) {}
                } }
            }
        }
        fun check(first: String, last: String) {
            ui.waitForIdle()
            val header = ui.onNodeWithText("一").getUnclippedBoundsInRoot()
            val start = ui.onNodeWithContentDescription(first).getUnclippedBoundsInRoot()
            val end = ui.onNodeWithContentDescription(last).getUnclippedBoundsInRoot()
            assertTrue(header.bottom <= start.top)
            assertTrue(start.left <= header.left && header.right <= start.right)
            assertTrue(end.top > start.bottom)
            assertTrue(end.bottom <= ui.onNodeWithText("课程").getUnclippedBoundsInRoot().top)
        }
        check("2月23日 星期一", "4月5日 星期日")
        ui.onNodeWithContentDescription("下个月").performClick()
        check("3月30日 星期一", "5月3日 星期日")
        ui.runOnIdle { scale = 1.5f }
        ui.onNodeWithContentDescription("上个月").performClick()
        check("2月23日 星期一", "4月5日 星期日")
    }

    @Test fun courseOpensEditableForm() {
        val d = LocalDate.of(2026, 3, 2)
        ui.setContent {
            val edits = rememberCourseEdits("synthetic")
            LauncherTheme {
                Week(d, {}, listOf(Course("测试课", "东二", d, 1, 2)),
                    wallpaper = false, today = d, edits = edits)
            }
        }
        ui.onNodeWithContentDescription("测试课，东二，第1至2节").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("编辑这次课").fetchSemanticsNodes().isNotEmpty() }
        ui.mainClock.advanceTimeBy(600)
        ui.onNodeWithText("编辑这次课").assertIsDisplayed().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        ui.mainClock.advanceTimeBy(600)
        ui.onNodeWithText("编辑课程").assertExists()
        ui.onNode(hasSetTextAction() and hasText("测试课")).performTextReplacement("新课名")
        ui.onNode(hasSetTextAction() and hasText("新课名")).assertExists()
    }

    @Test fun campusFetchesAndDisplaysGrades() {
        ui.setContent {
            LauncherTheme {
                Campus(false, remember { CampusData { kind, _, _ ->
                    check(kind == "grades")
                    org.json.JSONObject("""{"status":"ok","items":[{"course":"测试课程","term":"2026-1","score":"通过"}]}""")
                } }) {}
            }
        }
        ui.onNodeWithText("成绩").performClick()
        ui.onNodeWithText("测试课程").assertExists()
        ui.onNodeWithText("通过").assertExists()
    }

    @Test fun allCalendarKindsShareOneDay() {
        val day = LocalDate.of(2026, 3, 2)
        ui.setContent {
            LauncherTheme {
                Today(day, {}, listOf(Course("本日课程", "", day, 1, 2)), wallpaper = false,
                    today = day, events = listOf(
                        AgendaEvent(true, "物理考试", day, "14:00", "东一"),
                        AgendaEvent(false, "实验报告", day, "23:59", "物理")
                    )) {}
            }
        }
        ui.onNodeWithText("今日日程").assertDoesNotExist()
        ui.onNodeWithText("本日课程").assertDoesNotExist()
        ui.onNodeWithText("微点").performClick()
        ui.onNodeWithText("当天日程数").assertExists()
        ui.onNodeWithContentDescription("3月2日 星期一，3项日程").performClick()
        ui.onNodeWithText("物理考试").assertExists()
        ui.onNodeWithText("实验报告").assertExists()
        ui.onNodeWithText("本日课程").assertExists()
    }

    @Test fun emptySlotPrefillsDayAndPeriods() {
        val day = LocalDate.of(2026, 3, 2)
        ui.setContent {
            LauncherTheme {
                Week(day, {}, emptyList(), wallpaper = false, today = day,
                    edits = rememberCourseEdits("synthetic"))
            }
        }
        val cell = "3月3日第3节添加课程"
        ui.waitUntil(5000) { ui.onAllNodesWithContentDescription(cell).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription(cell).performClick()
        ui.mainClock.advanceTimeBy(600)
        for (value in listOf("2026-03-03", "3", "4")) {
            ui.onNode(hasSetTextAction() and hasText(value)).assertExists()
        }
    }
}
