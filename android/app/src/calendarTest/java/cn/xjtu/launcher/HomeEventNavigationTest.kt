package cn.xjtu.launcher

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.AgendaEvent
import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.home.Today
import cn.xjtu.launcher.feature.home.label
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp-mdpi")
class HomeEventNavigationTest {
    @get:Rule val ui = createComposeRule()
    private val today = LocalDate.of(2026, 12, 30)

    @Test fun miniHeaderSelectsTheTappedDateOnceBeforeOpeningTheWeek() {
        RuntimeEnvironment.getApplication().getSharedPreferences("home", 0)
            .edit().putStringSet("widgetTabs", setOf("1")).commit()
        var day by mutableStateOf(today)
        val selections = mutableListOf<LocalDate>()
        val opened = mutableListOf<LocalDate>()
        ui.setContent {
            LauncherTheme {
                Today(day, { day = it; selections += it }, emptyList(), wallpaper = false, today = today) {
                    opened += day
                }
            }
        }
        val thursday = today.plusDays(1)
        val heading = ui.onNode(hasText("四 31") or hasText("四\n31"))
        heading.performClick()
        ui.runOnIdle {
            assertEquals(listOf(thursday), selections)
            assertEquals(listOf(thursday), opened)
        }
        heading.performClick()
        ui.onNodeWithText("完整课表 ›").performClick()
        ui.runOnIdle {
            assertEquals(listOf(thursday), selections)
            assertEquals(listOf(thursday, thursday, thursday), opened)
        }
    }

    @Test fun miniPreviewOnlySelectsTheWeekendDateWhenOpeningTheCourse() {
        RuntimeEnvironment.getApplication().getSharedPreferences("home", 0)
            .edit().putStringSet("widgetTabs", setOf("1")).commit()
        val sunday = today.plusDays(4)
        val courses = listOf(Course("周末课", "西一 201", sunday, 1, 2))
        var day by mutableStateOf(today)
        val selections = mutableListOf<LocalDate>()
        val opened = mutableListOf<LocalDate>()
        ui.setContent {
            LauncherTheme {
                Today(day, { day = it; selections += it }, courses, wallpaper = false, today = today) {
                    opened += day
                }
            }
        }
        ui.onNodeWithText("周末课").performClick()
        ui.onNodeWithText(sunday.label()).assertIsDisplayed()
        ui.runOnIdle {
            assertEquals(today, day)
            assertEquals(0, selections.size)
            assertEquals(0, opened.size)
        }
        ui.onNodeWithText("西一 201").performClick()
        ui.onNodeWithText(sunday.label()).assertDoesNotExist()
        ui.runOnIdle {
            assertEquals(listOf(sunday), selections)
            assertEquals(listOf(sunday), opened)
        }
    }

    @Test fun homeworkOpensItsDayOverTheCurrentWidget() = checkHiddenCalendar(exam = false)

    @Test fun examOpensItsDayOverTheCurrentWidget() = checkHiddenCalendar(exam = true)

    private fun checkHiddenCalendar(exam: Boolean) {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("home", 0)
        val tabs = setOf("1", "2", "3")
        prefs.edit().putStringSet("widgetTabs", tabs).putBoolean("rotateWidgets", false).commit()
        val tab = if (exam) "考试" else "待办"
        val target = today.plusDays(6)
        val event = if (exam) AgendaEvent(true, "英语期末", target, "09:00", "东二", seat = "018")
            else AgendaEvent(false, "实验报告", target, "18:00", "大学物理")
        var selected by mutableStateOf(today)
        val opened = mutableListOf<LocalDate>()
        ui.setContent {
            LauncherTheme {
                Today(selected, { selected = it }, listOf(Course("同日课程", "西二", target, 3, 4)),
                    wallpaper = false, today = today, events = listOf(event)) { opened += selected }
            }
        }
        ui.onNodeWithText(tab).performClick()
        ui.onNodeWithText(event.title).performClick()
        ui.mainClock.advanceTimeBy(3_500)
        ui.onNodeWithText(target.label()).assertIsDisplayed()
        ui.onNodeWithContentDescription("下个月").assertDoesNotExist()
        ui.runOnIdle {
            assertEquals(target, selected)
            assertEquals(0, opened.size)
        }
        // A deliberate course tap can still open the selected week.
        ui.onNodeWithText("同日课程").assertIsDisplayed().performClick()
        ui.onNodeWithText(target.label()).assertDoesNotExist()
        ui.onNodeWithText(tab).assertIsSelected()
        assertEquals(listOf(target), opened)
        assertEquals(tabs, prefs.getStringSet("widgetTabs", null))
    }

    @Test fun unavailableEventsAreNotAnEmptyList() {
        RuntimeEnvironment.getApplication().getSharedPreferences("home", 0)
            .edit().putStringSet("widgetTabs", setOf("2", "3")).commit()
        val offline = "考试和作业尚未同步，登录后可查看"
        var status by mutableStateOf<String?>(offline)
        ui.setContent {
            LauncherTheme {
                Today(today, {}, emptyList(), wallpaper = false, today = today, agendaStatus = status) {}
            }
        }
        ui.onNodeWithText(offline).assertIsDisplayed()
        ui.onNodeWithText("暂无近期作业").assertDoesNotExist()
        ui.onNodeWithText("考试").performClick()
        ui.onNodeWithText(offline).assertIsDisplayed()
        ui.onNodeWithText("暂无近期考试").assertDoesNotExist()
        ui.runOnIdle { status = null }
        ui.onNodeWithText("暂无近期考试").assertIsDisplayed()
    }
}
