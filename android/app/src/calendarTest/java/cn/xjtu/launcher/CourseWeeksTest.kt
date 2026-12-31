package cn.xjtu.launcher

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.data.CourseChange
import cn.xjtu.launcher.data.CourseEdits
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.schedule.BatchCourseForm
import cn.xjtu.launcher.feature.schedule.CourseWeeks
import cn.xjtu.launcher.feature.schedule.CourseHistory
import cn.xjtu.launcher.feature.schedule.Week
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp-mdpi")
class CourseWeeksTest {
    @get:Rule val ui = createComposeRule()
    private val monday = LocalDate.of(2026, 3, 2)
    private val chosenDay = monday.plusWeeks(5).plusDays(2)
    private val saved = mutableListOf<List<Course>>()

    private fun form(term: LocalDate? = monday, days: List<LocalDate> = listOf(chosenDay)) {
        val edits = CourseEdits(read = { null }, write = { error("Unexpected disk write") })
        runBlocking { edits.load() }
        val slots = days.flatMap { day -> (3..6).map { day to it } }.toSet()
        ui.setContent {
            LauncherTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    BatchCourseForm(slots, term, edits, emptyList(), initialTitle = "测试课",
                        reselect = {}, save = { saved.add(it) })
                }
            }
        }
    }

    private fun click(label: String) {
        ui.onNodeWithText(label).performScrollTo().performClick()
    }

    @Test fun aLateCalendarCannotExpandAnOddWeekDraftToEveryWeek() {
        val edits = CourseEdits(read = { null }, write = { error("Unexpected disk write") })
        runBlocking { edits.load() }
        val bounds = mutableStateOf<Pair<LocalDate, LocalDate>?>(null)
        ui.setContent {
            LauncherTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    BatchCourseForm(setOf(chosenDay to 3), null, edits, emptyList(), initialTitle = "示例",
                        term = bounds.value, reselect = {}, save = { saved.add(it) })
                }
            }
        }
        click("按周重复")
        click("单周")
        ui.onNodeWithText("第 1–15 周 · 单周").assertExists()
        ui.runOnIdle { bounds.value = monday to monday.plusWeeks(20).minusDays(1) }
        ui.onNodeWithText("第 1–15 周 · 单周").assertExists()
        click("保存到本机 · 8 次")
        ui.runOnIdle {
            assertEquals((1..15 step 2).map { monday.plusWeeks(it - 1L).plusDays(2) },
                saved.single().map { it.date })
        }
    }

    @Test fun removingALocalOccurrenceRequiresConfirmationAndCancelKeepsIt() {
        val edits = CourseEdits(read = { null }, write = {})
        val course = Course("离线示例课", "示例楼", chosenDay, 3, 4)
        runBlocking { edits.load(); edits.save(listOf(CourseChange(null, course))) }
        var closed = false
        ui.setContent { LauncherTheme { CourseHistory(edits) { closed = true } } }
        fun press(label: String) = ui.onNodeWithText(label).performSemanticsAction(SemanticsActions.OnClick)
        press("删除这次")
        press("取消")
        ui.runOnIdle { assertEquals(course, edits.changes.single().replacement) }
        press("删除这次")
        press("确认删除")
        ui.waitUntil(5000) { closed }
        ui.runOnIdle { assertTrue(edits.changes.isEmpty()) }
    }

    @Test fun semesterByDefaultAndSingleOccurrenceUsesTheChosenDate() {
        form()
        ui.onNodeWithText("第 1–16 周 · 每周").assertExists()
        click("保存到本机 · 16 次")
        click("仅本次")
        click("保存到本机")
        click("按周重复")
        ui.onNodeWithText("第 1–16 周 · 每周").assertExists()
        ui.runOnIdle {
            assertEquals(16, saved.first().size)
            assertEquals(chosenDay, saved.last().single().date)
        }
    }

    @Test fun accessibleAdditionSelectsTheFirstFreeSlotIncludingEleven() {
        val edits = CourseEdits(read = { null }, write = { error("Unexpected disk write") })
        runBlocking { edits.load() }
        ui.setContent {
            LauncherTheme {
                Week(chosenDay, {}, listOf(Course("已有课", "", chosenDay, 1, 10)),
                    wallpaper = false, today = chosenDay, edits = edits,
                    termRanges = listOf(monday to monday.plusWeeks(20).minusDays(1)))
            }
        }
        val actions = ui.onNodeWithText("课表").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        ui.runOnIdle { assertTrue(actions.single { it.label == "添加课程" }.action()) }
        ui.mainClock.advanceTimeBy(600)
        ui.onNodeWithText("周三 · 第 11 节").assertExists()
        ui.onNodeWithText("第 1–20 周 · 每周").assertExists()
        // Continue the accessibility path inside the sheet's separate dialog window.
        fun activate(label: String) {
            ui.onNodeWithText(label).performScrollTo().assertIsDisplayed().assertIsEnabled()
                .performSemanticsAction(SemanticsActions.OnClick)
        }
        activate("按周重复")
        activate("1–16 周")
        ui.onNodeWithText("保存到本机 · 16 次").assertExists()
        activate("1–20 周")
        ui.onNodeWithText("保存到本机 · 20 次").assertExists()
    }

    @Test fun oddThenEvenPreservesWeekSixteenAcrossCollapse() {
        form()
        click("按周重复")
        ui.onNodeWithText("保存到本机 · 16 次").assertExists()
        click("单周")
        ui.onNodeWithText("第 1–15 周 · 单周").assertExists()
        click("按周重复")
        ui.onNodeWithText("双周").assertDoesNotExist()
        click("按周重复")
        click("双周")
        ui.onNodeWithText("第 2–16 周 · 双周").assertExists()
        click("保存到本机 · 8 次")
        ui.runOnIdle {
            assertEquals((2..16 step 2).map { monday.plusWeeks(it - 1L).plusDays(2) },
                saved.single().map { it.date })
        }
    }

    @Test fun fourWeekdaysOverSixteenWeeksSaveOneBatchOfSixtyFourContiguousLessons() {
        val offsets = listOf(0L, 2L, 4L, 6L)
        form(days = offsets.map { monday.plusWeeks(5).plusDays(it) })
        click("按周重复")
        click("单周")
        click("1–16 周")
        click("保存到本机 · 64 次")
        val expected = (0L..15L).flatMap { week ->
            offsets.map { day -> Course("测试课", "", monday.plusWeeks(week).plusDays(day), 3, 6) }
        }
        ui.runOnIdle { assertEquals(expected, saved.single()) }
    }

    @Test fun customWeekCanBeRemovedButNeverSilentlyTurnsIntoOnce() {
        var weeks by mutableStateOf(setOf(1))
        ui.setContent {
            LauncherTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    CourseWeeks(monday, weeks, onMonday = {}, onWeeks = { weeks = it })
                }
            }
        }
        click("自选")
        val first = ui.onNodeWithContentDescription("第 1 周")
        val last = ui.onNodeWithContentDescription("第 24 周")
        first.assertIsOn().assertIsNotEnabled()
        last.assertIsOff().performScrollTo().performClick()
        first.assertIsEnabled().performScrollTo().performClick()
        last.assertIsOn().assertIsNotEnabled()
        ui.runOnIdle { assertEquals(setOf(24), weeks) }
        click("仅本次")
        ui.runOnIdle { assertEquals(emptySet<Int>(), weeks) }
        click("1–16 周")
        ui.runOnIdle { assertEquals((1..16).toSet(), weeks) }
    }

    @Test fun missingCalendarNeedsConfirmationAndCalibrationShiftsOnlyRepeatingDates() {
        form(term = null)
        click("按周重复")
        click("保存到本机 · 16 次")
        ui.onNodeWithText("核对安排").assertExists()
        ui.runOnIdle { assertEquals(0, saved.size) }
        ui.onNodeWithText("返回修改").performClick()
        click("第 1 周周一")
        ui.onNodeWithContentDescription("提前四周").performScrollTo().performClick()
        ui.onNodeWithContentDescription("提前一周").performScrollTo().performClick()
        ui.onNodeWithText("2026年3月2日").assertExists()
        click("保存到本机 · 16 次")
        ui.runOnIdle {
            assertEquals((0L..15L).map { monday.plusWeeks(it).plusDays(2) }, saved.single().map { it.date })
        }
        click("仅本次")
        click("保存到本机")
        ui.runOnIdle { assertEquals(listOf(Course("测试课", "", chosenDay, 3, 6)), saved[1]) }
    }
}
