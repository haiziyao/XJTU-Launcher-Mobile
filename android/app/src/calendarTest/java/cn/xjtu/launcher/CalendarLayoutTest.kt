package cn.xjtu.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import cn.xjtu.launcher.design.LauncherTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.xjtu.launcher.data.AgendaEvent
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.data.rememberCourseEdits
import cn.xjtu.launcher.feature.campus.Campus
import cn.xjtu.launcher.feature.home.Today
import cn.xjtu.launcher.feature.home.widgetRotation
import cn.xjtu.launcher.feature.schedule.Week
import java.time.LocalDate
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp-mdpi")
class CalendarLayoutTest {
    @get:Rule val ui = createComposeRule()

    @Test fun emptyDayAutoClosesAfterThreeSecondsEvenAcrossRecomposition() {
        val today = LocalDate.of(2026, 12, 30)
        var events by mutableStateOf(emptyList<AgendaEvent>())
        val empty = ui.onNodeWithText("当天暂无安排")
        ui.mainClock.autoAdvance = false
        try {
            ui.setContent {
                LauncherTheme {
                    Today(today, {}, emptyList(), wallpaper = false, today = today, events = events) {}
                }
            }
            ui.mainClock.advanceTimeBy(200)
            empty.assertIsDisplayed()
            ui.mainClock.advanceTimeBy(1_800)
            ui.runOnIdle {
                events = listOf(AgendaEvent(false, "明天的作业", today.plusDays(1), "18:00", "示例"))
            }
            ui.mainClock.advanceTimeBy(900)
            ui.onNodeWithContentDescription("12月31日 星期四，1项日程").assertExists()
            ui.onNodeWithText("明天的作业").assertDoesNotExist()
            empty.assertIsDisplayed()
            ui.mainClock.advanceTimeBy(300)
            empty.assertDoesNotExist()
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun returningFromBackgroundReopensTodayAfterAnExpiredPreview() {
        val today = LocalDate.of(2026, 12, 30)
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        ui.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        ui.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                LauncherTheme {
                    Today(today, {}, emptyList(), wallpaper = false, today = today) {}
                }
            }
        }
        val empty = ui.onNodeWithText("当天暂无安排")
        empty.assertIsDisplayed()
        ui.mainClock.advanceTimeBy(3_200)
        empty.assertDoesNotExist()
        // A pause for a dialog must not count as leaving the app.
        ui.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        ui.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        empty.assertDoesNotExist()
        ui.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        ui.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        empty.assertIsDisplayed()
        ui.mainClock.advanceTimeBy(3_200)
        empty.assertDoesNotExist()
    }

    @Test fun rotationDiscardsTheOldTimerForAFastTapAndWhileBackgrounded() {
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        val focused = object : WindowInfo { override val isWindowFocused = true }
        val advances = mutableListOf<Int>()
        ui.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        ui.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalWindowInfo provides focused) {
                Box(Modifier.size(120.dp).testTag("widgets")
                    .widgetRotation(0, listOf(0, 2, 3), paused = false) { advances += it })
            }
        }
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
            ui.mainClock.advanceTimeBy(5_999, ignoreFrameDuration = true)
            ui.onNodeWithTag("widgets").performTouchInput { down(center); up() }
            ui.mainClock.advanceTimeBy(100)
            ui.runOnIdle {
                assertTrue(advances.isEmpty())
                owner.lifecycle.currentState = Lifecycle.State.CREATED
            }
            ui.mainClock.advanceTimeBy(7_000)
            ui.runOnIdle {
                assertTrue(advances.isEmpty())
                owner.lifecycle.currentState = Lifecycle.State.RESUMED
            }
            ui.mainClock.advanceTimeBy(5_800)
            ui.runOnIdle { assertTrue(advances.isEmpty()) }
            ui.mainClock.advanceTimeBy(400)
            ui.runOnIdle { assertTrue(advances == listOf(2)) }
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun campusDateChangeOpensTheNewDayWithoutReusingYesterdaysTimer() {
        val lastDay = LocalDate.of(2026, 12, 31)
        val nextDay = lastDay.plusDays(1)
        var today by mutableStateOf(lastDay)
        var day by mutableStateOf(lastDay)
        val course = Course("新年第一课", "东二", nextDay, 1, 2)
        ui.setContent {
            val visit = cn.xjtu.launcher.app.rememberHomeVisit(true, today, null) { day = it }
            key(visit) {
                LauncherTheme {
                    Today(day, { day = it }, listOf(course), wallpaper = false, today = today) {}
                }
            }
        }
        ui.onNodeWithText("当天暂无安排").assertIsDisplayed()
        ui.mainClock.advanceTimeBy(2_000)
        ui.runOnIdle { today = nextDay }
        ui.onNodeWithContentDescription("1月1日 星期五，1项日程").assertIsSelected()
        ui.onNodeWithText("当天暂无安排").assertDoesNotExist()
        ui.mainClock.advanceTimeBy(1_500)
        ui.onNodeWithText("新年第一课").assertIsDisplayed()
        ui.mainClock.advanceTimeBy(1_700)
        ui.onNodeWithText("新年第一课").assertDoesNotExist()
    }

    @Test fun syncAndErrorStatesAreNotAnEmptyDay() {
        val today = LocalDate.of(2026, 12, 30)
        val loading = "正在同步考试和作业…"
        val unavailable = "考试未同步，请在「校园」中查看"
        var status by mutableStateOf<String?>(loading)
        ui.setContent {
            LauncherTheme {
                Today(today, {}, emptyList(), wallpaper = false, today = today, agendaStatus = status) {}
            }
        }
        ui.onNodeWithText(loading).assertIsDisplayed()
        ui.onNodeWithText("当天暂无安排").assertDoesNotExist()
        ui.runOnIdle { status = unavailable }
        ui.onNodeWithText(unavailable).assertIsDisplayed()
        ui.onNodeWithText("当天暂无安排").assertDoesNotExist()
        ui.runOnIdle { status = null }
        ui.onNodeWithText("当天暂无安排").assertIsDisplayed()
    }

    @Test fun selectingAnotherDateReplacesAndPinsTheAutomaticPreview() {
        val today = LocalDate.of(2026, 12, 30)
        var day by mutableStateOf(today)
        ui.setContent {
            LauncherTheme {
                Today(day, { day = it }, listOf(Course("明天的课", "东二", today.plusDays(1), 3, 4)),
                    wallpaper = false, today = today) {}
            }
        }
        ui.onNodeWithText("当天暂无安排").assertIsDisplayed()
        ui.mainClock.advanceTimeBy(2_000)
        ui.onNodeWithContentDescription("12月31日 星期四，1项日程").performClick()
        ui.onNodeWithText("当天暂无安排").assertDoesNotExist()
        ui.onNodeWithText("明天的课").assertIsDisplayed()
        ui.mainClock.advanceTimeBy(5_100)
        ui.onNodeWithText("明天的课").assertIsDisplayed()
    }

    @Test fun monthBrowseDoesNotSelectOrFetchAndReturnResetsToday() {
        val today = LocalDate.of(2026, 2, 22)
        var day by mutableStateOf(today)
        var home by mutableStateOf(true)
        val taps = mutableListOf<LocalDate>()
        ui.setContent {
            cn.xjtu.launcher.app.rememberHomeVisit(home, today, null) { day = it }
            if (home) LauncherTheme {
                Today(day, { day = it; taps += it }, emptyList(), wallpaper = false, today = today) {}
            }
        }
        ui.onNodeWithContentDescription("2月22日 星期日").assertIsSelected()
        ui.onNodeWithText("当天暂无安排").assertIsDisplayed()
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
        ui.onNodeWithText("当天暂无安排").assertIsDisplayed()
        ui.mainClock.advanceTimeBy(3_200)
        ui.onNodeWithText("当天暂无安排").assertDoesNotExist()
    }

    @Test fun homeUsesOneCompositionPerReturnFromAShortcut() {
        val today = LocalDate.of(2026, 12, 27)
        var visible by mutableStateOf(true)
        var mounts = 0
        ui.setContent {
            val visit = cn.xjtu.launcher.app.rememberHomeVisit(visible, today, null) {}
            if (visible) key(visit) {
                DisposableEffect(Unit) { mounts++; onDispose {} }
            }
        }
        ui.runOnIdle { assertTrue(mounts == 1); visible = false }
        ui.runOnIdle { visible = true }
        ui.runOnIdle { assertTrue(mounts == 2) }
    }

    @Test fun scheduleDateIsOpenedOnceAndOrdinaryReturnStillGoesToToday() {
        val today = LocalDate.of(2026, 12, 27)
        val target = LocalDate.of(2027, 1, 5)
        var day by mutableStateOf(today)
        var home by mutableStateOf(false)
        var request by mutableStateOf<LocalDate?>(null)
        val course = Course("跨年课", "示例教室", target, 1, 2)
        val visits = mutableListOf<LocalDate>()
        ui.setContent {
            val visit = cn.xjtu.launcher.app.rememberHomeVisit(home, today, request) {
                visits += it
                request = null
                day = it
            }
            // Keep the outgoing tree alive as it would be during a quick return.
            key(visit) {
                LauncherTheme {
                    Today(day, { day = it }, listOf(course), wallpaper = false,
                        today = today, initialAgenda = visit.agenda) { home = false }
                }
            }
        }
        ui.runOnIdle { request = target; home = true }
        ui.onNodeWithContentDescription("1月5日 星期二，1项日程").assertIsSelected()
        ui.mainClock.advanceTimeBy(5_100)
        ui.onNodeWithText("跨年课").assertIsDisplayed().performClick()
        ui.runOnIdle { assertTrue(!home && day == target); home = true }
        ui.onNodeWithContentDescription("12月27日 星期日").assertIsSelected()
        ui.onNodeWithText("跨年课").assertDoesNotExist()
        ui.onNodeWithText("当天暂无安排").assertIsDisplayed()
        ui.runOnIdle { assertTrue(visits == listOf(target, today)) }
    }

    @Test fun explicitDayStillWorksWithoutReenablingTheCalendarWidget() {
        val home = org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("home", 0)
        home.edit().putStringSet("widgetTabs", setOf("3")).commit()
        val today = LocalDate.of(2026, 12, 27)
        val day = today.plusDays(1)
        ui.setContent {
            LauncherTheme {
                Today(day, {}, listOf(Course("隐藏日历时的课程", "", day, 3, 4)),
                    wallpaper = false, today = today, initialAgenda = day) {}
            }
        }
        ui.onNodeWithText("隐藏日历时的课程").assertIsDisplayed().performClick()
        ui.onNodeWithText("隐藏日历时的课程").assertDoesNotExist()
        ui.onNodeWithContentDescription("下个月").assertDoesNotExist()
        assertTrue(home.getStringSet("widgetTabs", null) == setOf("3"))
    }

    @Test fun todayAndInspectedDateHaveDifferentMarkersAcrossNewYear() {
        val today = LocalDate.of(2026, 12, 26)
        var day by mutableStateOf(today)
        val work = AgendaEvent(false, "当天任务", today, "18:00", "示例")
        ui.setContent {
            LauncherTheme {
                Today(day, { day = it }, emptyList(), wallpaper = false, today = today, events = listOf(work)) {}
            }
        }
        val current = ui.onNodeWithContentDescription("12月26日 星期六，1项日程")
        current.assert(hasStateDescription("今天"))
        ui.onNodeWithContentDescription("下个月").performClick()
        ui.onNodeWithContentDescription("1月26日 星期二").assertIsNotSelected()
        ui.onAllNodes(hasStateDescription("今天")).assertCountEquals(0)
        ui.runOnIdle { assertTrue(day == today) }
        ui.onNodeWithContentDescription("上个月").performClick()
        ui.onNodeWithContentDescription("12月15日 星期二").performClick()
        current.assert(hasStateDescription("今天")).assertIsNotSelected()
        ui.onNodeWithContentDescription("12月15日 星期二").assert(hasStateDescription("正在查看")).assertIsSelected()
        ui.onNodeWithText("当天暂无安排").assertExists()
        ui.onNodeWithText("当天任务").assertDoesNotExist()
    }

    // Checking the semantics tree before the first draw missed the popup dismissing itself.
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun todayCardStaysVisibleAfterDrawingTheArrow() = checkAgendaAfterDraw(fromHeading = true)

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun dateCardStaysVisibleAfterDrawingTheArrow() = checkAgendaAfterDraw(fromHeading = false)

    private fun checkAgendaAfterDraw(fromHeading: Boolean) {
        val today = LocalDate.of(2026, 12, 26)
        var day by mutableStateOf(today)
        ui.setContent {
            LauncherTheme {
                Today(day, { day = it }, emptyList(), wallpaper = false, today = today,
                    events = listOf(AgendaEvent(false, "当天任务", today, "18:00", "示例"))) {}
            }
        }
        ui.onNodeWithText("当天任务").assertIsDisplayed()
        ui.mainClock.advanceTimeBy(2_000)
        val trigger = if (fromHeading) ui.onNodeWithText("今天")
            else ui.onNodeWithContentDescription("12月26日 星期六，1项日程")
        trigger.performTouchInput { click() }
        val content = ui.onNodeWithText("当天任务")
        val host = (content.fetchSemanticsNode().root as ViewRootForTest).view
        ui.runOnIdle {
            val frame = Bitmap.createBitmap(host.width, host.height, Bitmap.Config.ARGB_8888)
            host.draw(Canvas(frame))
            frame.recycle()
        }
        ui.mainClock.advanceTimeBy(600)
        content.assertIsDisplayed()
        ui.mainClock.advanceTimeBy(4_500)
        content.assertIsDisplayed()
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
        ui.onNodeWithText("成绩与考试").performScrollTo().performClick()
        // CampusData parses even the synthetic response on Dispatchers.Default.
        ui.waitUntil(5_000) { ui.onAllNodesWithText("测试课程").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("测试课程").assertExists()
        ui.onNodeWithText("通过").assertExists()
    }

    @Test fun allCalendarKindsShareOneDay() {
        val day = LocalDate.of(2026, 3, 2)
        ui.setContent {
            LauncherTheme {
                Today(day, {}, listOf(Course("本日课程", "", day, 1, 2)), wallpaper = false,
                    today = day, events = listOf(
                        AgendaEvent(true, "物理考试", day, "14:00", "主楼 C204", seat = "012"),
                        AgendaEvent(false, "实验报告", day, "23:59", "物理")
                    )) {}
            }
        }
        ui.onNodeWithText("今日日程").assertDoesNotExist()
        ui.onNodeWithText("本日课程").assertIsDisplayed()
        ui.onNodeWithText("实验报告").assertIsDisplayed()
        ui.onNodeWithText("物理考试").assertIsDisplayed()
        ui.onNodeWithText("考场 主楼 C204").assertIsDisplayed()
        ui.onNodeWithText("座位号 012").assertIsDisplayed()
        ui.mainClock.advanceTimeBy(3_200)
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
                    termRanges = listOf(day to day.plusWeeks(18).minusDays(1)),
                    edits = rememberCourseEdits("synthetic"))
            }
        }
        val cell = "3月3日第3节添加课程"
        ui.waitUntil(5000) { ui.onAllNodesWithContentDescription(cell).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription(cell).performClick()
        ui.mainClock.advanceTimeBy(600)
        ui.onNodeWithText("周二 · 第 3–4 节").assertExists()
        ui.onNodeWithText("第 1–18 周 · 每周").assertExists()
        ui.onNodeWithText("保存到本机 · 18 次").assertIsNotEnabled()
        // LauncherSheet owns a separate dialog window. Invoke its actual button action
        // without dispatching a second coordinate tap to the underlying timetable.
        fun sheetAction(label: String) {
            ui.onNodeWithText(label).performScrollTo().assertIsDisplayed().assertIsEnabled()
                .performSemanticsAction(SemanticsActions.OnClick)
        }
        sheetAction("仅本次")
        ui.onNodeWithText("3月3日 周二 · 第 3–4 节").assertExists()
        sheetAction("调整日期和节次")
        ui.onNodeWithText("2026-03-03", substring = true).assertExists()
        for (value in listOf("3", "4")) {
            ui.onNode(hasSetTextAction() and hasText(value)).assertExists()
        }
    }
}
