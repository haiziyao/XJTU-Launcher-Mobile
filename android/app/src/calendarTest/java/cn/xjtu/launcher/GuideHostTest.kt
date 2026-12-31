package cn.xjtu.launcher

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.guides.GuideHistory
import cn.xjtu.launcher.guides.GuideHost
import cn.xjtu.launcher.guides.PauseGuides
import cn.xjtu.launcher.guides.guideCatalog
import cn.xjtu.launcher.guides.guideTarget
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-mdpi")
class GuideHostTest {
    @get:Rule val ui = createComposeRule()

    private val week = "schedule.week.1"
    private val add = "schedule.add.1"
    private val emptyWeek = "schedule.empty.1"
    private val home = "home.calendar.1"
    private val ids = listOf(week, add, emptyWeek, home)
    private var targets by mutableStateOf(listOf(week, add))
    private var enabled by mutableStateOf(true)
    private var mounted by mutableStateOf(true)
    private lateinit var back: OnBackPressedDispatcher

    private fun history() = GuideHistory.open(RuntimeEnvironment.getApplication())
    @Before fun clearTestIds() = history().reset(ids)
    @After fun restoreTestIds() = history().reset(ids)

    // Keep the real host and anchor registration. No sessions, network or timetable data.
    private fun show(overlay: @Composable () -> Unit = {}) {
        ui.setContent {
            LauncherTheme {
                back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
                BackHandler(enabled = mounted) { mounted = false }
                if (!mounted) {
                    Text("已返回")
                } else {
                    GuideHost(enabled = enabled) {
                        Column(Modifier.fillMaxSize().padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(32.dp)) {
                            for (id in targets) key(id) {
                                Text(id, Modifier.fillMaxWidth().height(64.dp).guideTarget(id))
                            }
                        }
                        overlay()
                    }
                }
            }
        }
    }

    private fun settle() {
        ui.waitForIdle()
        ui.mainClock.advanceTimeBy(1_100)
        ui.waitForIdle()
    }

    private fun tip(id: String) =
        ui.onNodeWithText(guideCatalog.single { it.id == id }.title, substring = true)

    private fun assertSeen(vararg expected: String) {
        ui.runOnIdle {
            val persisted = history()
            assertEquals(expected.toSet(), ids.filter(persisted::seen).toSet())
        }
    }

    private fun noGuide() {
        ui.onNodeWithText("下一步").assertDoesNotExist()
        ui.onNodeWithText("知道了").assertDoesNotExist()
        ui.onNodeWithText("跳过").assertDoesNotExist()
        ids.forEach { tip(it).assertDoesNotExist() }
    }

    @Test fun confirmedStepStaysReadButANewIdOnTheSamePageStillAppears() {
        targets = listOf(week)
        show()
        settle()
        tip(week).assertIsDisplayed()
        ui.onNodeWithText("知道了").performClick()
        settle()
        assertSeen(week)
        ui.runOnIdle { back.onBackPressed() }
        ui.onNodeWithText("已返回").assertIsDisplayed()
        ui.runOnIdle {
            targets = listOf(week, add)
            mounted = true
        }
        settle()
        tip(week).assertDoesNotExist()
        tip(add).assertIsDisplayed()
        ui.onNodeWithText("知道了").performClick()
        settle()
        assertSeen(week, add)
        noGuide()
    }

    @Test fun nextThenFinishDoesNotReplayAfterBackAndReentry() {
        show()
        settle()
        tip(week).assertIsDisplayed()
        ui.onNodeWithText("下一步").performClick()
        settle()
        tip(add).assertIsDisplayed()
        ui.onNodeWithText("知道了").performClick()
        settle()
        assertSeen(week, add)
        ui.runOnIdle { back.onBackPressed() }
        ui.onNodeWithText("已返回").assertIsDisplayed()
        ui.runOnIdle { mounted = true }
        settle()
        ui.onNodeWithText(week).assertIsDisplayed()
        noGuide()
        assertSeen(week, add)
    }

    @Test fun skipCoversOnlyMountedStepsNotAnotherVariantOrPage() {
        show()
        settle()
        tip(week).assertIsDisplayed()
        ui.onNodeWithText("跳过").performClick()
        settle()
        noGuide()
        assertSeen(week, add)
        ui.runOnIdle { targets = listOf(week, emptyWeek) }
        settle()
        tip(emptyWeek).assertIsDisplayed()
        ui.onNodeWithText("知道了").performClick()
        settle()
        assertSeen(week, add, emptyWeek)
        ui.runOnIdle { targets = listOf(home) }
        settle()
        tip(home).assertIsDisplayed()
    }

    @Test fun disabledHostLeavesUnseenTargetsEligibleWhenEnabledAgain() {
        enabled = false
        show()
        settle()
        ui.onNodeWithText(week).assertIsDisplayed()
        noGuide()
        assertSeen()
        ui.runOnIdle { enabled = true }
        settle()
        tip(week).assertIsDisplayed()
        ui.runOnIdle { enabled = false }
        settle()
        noGuide()
        assertSeen()
        ui.runOnIdle { targets = listOf(home) }
        settle()
        noGuide()
        assertSeen()
    }

    @Test fun dialogPausesTheCurrentUnreadStepAndDismissalResumesIt() {
        var open by mutableStateOf(false)
        show {
            if (open) {
                PauseGuides()
                Dialog(onDismissRequest = { open = false }) {
                    TextButton(onClick = { open = false }) { Text("关闭弹层") }
                }
            }
        }
        settle()
        tip(week).assertIsDisplayed()
        ui.onNodeWithText("下一步").performClick()
        settle()
        tip(add).assertIsDisplayed()
        assertSeen(week)
        ui.runOnIdle { open = true }
        settle()
        ui.onNodeWithText("关闭弹层").assertIsDisplayed()
        noGuide()
        assertSeen(week)
        ui.onNodeWithText("关闭弹层").performClick()
        settle()
        ui.onNodeWithText("关闭弹层").assertDoesNotExist()
        tip(week).assertDoesNotExist()
        tip(add).assertIsDisplayed()
        assertSeen(week)
        ui.onNodeWithText("知道了").performClick()
        settle()
        noGuide()
        assertSeen(week, add)
    }

    @Test fun switchingPagesBeforeAcknowledgingDoesNotMarkTheOldPageSeen() {
        show()
        settle()
        tip(week).assertIsDisplayed()
        ui.runOnIdle { targets = listOf(home) }
        settle()
        tip(week).assertDoesNotExist()
        tip(home).assertIsDisplayed()
        ui.onNodeWithText("知道了").performClick()
        settle()
        assertSeen(home)
        ui.runOnIdle { targets = listOf(week, add) }
        settle()
        tip(week).assertIsDisplayed()
    }
}
