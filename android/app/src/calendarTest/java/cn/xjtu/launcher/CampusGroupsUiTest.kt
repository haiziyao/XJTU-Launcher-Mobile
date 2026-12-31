package cn.xjtu.launcher

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.feature.campus.AcademicShortcuts
import cn.xjtu.launcher.feature.campus.CampusGroups
import cn.xjtu.launcher.feature.campus.Operation
import cn.xjtu.launcher.feature.campus.Service
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h640dp-mdpi")
class CampusGroupsUiTest {
    @get:Rule val ui = createComposeRule()
    private val opened = mutableListOf<Operation>()

    private fun operation(group: String, kind: String, title: String, write: Boolean = false) =
        Operation(JSONObject().put("group", group).put("section", group).put("kind", kind)
            .put("title", title).put("fields", JSONArray()).put("write", write))

    private fun show(category: String, vararg operations: Operation) {
        val menu = operations.toList()
        ui.setContent {
            LauncherTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    CampusGroups(menu, category, LocalLook.current.inkColor) { opened.add(it) }
                }
            }
        }
    }

    private fun tap(title: String) {
        ui.onNodeWithText(title).performScrollTo().assertIsDisplayed().performClick()
    }

    private fun expectOpened(vararg expected: Operation) {
        ui.runOnIdle { assertEquals(expected.toList(), opened) }
    }

    @Test fun academicLabelsFitWithLargeTextAndSeparateTouchTargets() {
        val actions = mutableListOf<Service>()
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.35f)) {
                LauncherTheme {
                    Column(Modifier.width(268.dp)) { AcademicShortcuts { actions.add(it) } }
                }
            }
        }
        val slots = listOf("成绩与考试", "作业", "课表").map { label ->
            ui.onNodeWithText(label).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
                .performClick().getUnclippedBoundsInRoot()
        }
        assertTrue(slots.toString(), slots.zipWithNext().all { (left, right) ->
            left.right <= right.left && left.top == right.top && left.bottom == right.bottom
        })
        ui.runOnIdle { assertEquals(listOf(Service.Grades, Service.Homework, Service.Classes), actions) }
    }

    @Test fun followUpDoesNotCompeteWithOpeningOrExpandingTheGroup() {
        val tasks = operation("办事", "tasks", "门户待办")
        val agenda = operation("办事", "agenda", "个人日程")
        val counts = operation("办事", "taskCounts", "待办统计")
        show("办事", agenda, counts, tasks)
        val title = ui.onNodeWithText("日程与待办").getUnclippedBoundsInRoot()
        val shortcut = ui.onNodeWithText("个人日程").assertHasClickAction()
            .assertHeightIsAtLeast(48.dp).getUnclippedBoundsInRoot()
        assertTrue(shortcut.top < title.bottom && title.right <= shortcut.left)
        tap("个人日程")
        expectOpened(agenda)
        ui.onNodeWithContentDescription("展开日程与待办").performClick()
        tap("待办统计")
        tap("日程与待办")
        expectOpened(agenda, counts, tasks)
    }

    @Test fun longShortcutMovesBelowTitleAtLargeFontSize() {
        val projects = operation("体育", "venueProjects", "场馆项目")
        val orders = operation("体育", "venueOrders", "我的场馆订单")
        val details = operation("体育", "venueAvailability", "场馆时段")
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.35f)) {
                LauncherTheme {
                    CampusGroups(listOf(orders, details, projects), "体育", LocalLook.current.inkColor) { opened.add(it) }
                }
            }
        }
        val main = ui.onNodeWithText("场馆预约").getUnclippedBoundsInRoot()
        val shortcut = ui.onNodeWithText("我的场馆订单").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("main=$main, shortcut=$shortcut", shortcut.top >= main.bottom && shortcut.right <= 320.dp)
        ui.onNodeWithText("我的场馆订单").performClick()
        expectOpened(orders)
    }

    @Test fun venueUsesReadOnlyPrimaryAndExpandsWithoutOpeningAnotherService() {
        val projects = operation("体育", "venueProjects", "场馆项目")
        val permission = operation("体育", "scanPermission", "扫码权限")
        val cancel = operation("体育", "cancelVenue", "取消场馆订单", write = true)
        // Catalog order must not decide the primary action.
        show("体育", cancel, permission, projects, operation("办事", "messages", "消息列表"))
        ui.onNodeWithText("我的消息").assertDoesNotExist()
        ui.onNodeWithText("扫码权限").assertDoesNotExist()
        tap("场馆预约")
        expectOpened(projects)
        ui.onNodeWithContentDescription("展开场馆预约").performClick()
        expectOpened(projects)
        tap("扫码权限")
        tap("取消场馆订单")
        expectOpened(projects, permission, cancel)
        ui.onNodeWithContentDescription("收起场馆预约").performScrollTo().performClick()
        ui.onNodeWithText("取消场馆订单").assertDoesNotExist()
        expectOpened(projects, permission, cancel)
    }

    @Test fun messagesRequireExplicitNavigationToTheMarkAsReadAction() {
        val inbox = operation("办事", "messages", "消息列表")
        val history = operation("办事", "history", "历史消息")
        val open = operation("办事", "openMessage", "打开消息", write = true)
        show("办事", open, history, inbox)
        tap("我的消息")
        ui.onNodeWithContentDescription("展开我的消息").performClick()
        ui.onNodeWithText("打开后可能标记为已读").assertIsDisplayed()
        expectOpened(inbox)
        tap("历史消息")
        expectOpened(inbox, history)
        tap("打开消息")
        expectOpened(inbox, history, open)
    }

    @Test fun missingReadOperationOnlyExpandsAndUnknownServicesRemainReachable() {
        val submit = operation("办事", "applyLeave", "提交请假", write = true)
        val unknown = operation("办事", "futureService", "新服务")
        show("办事", submit, unknown, operation("体育", "unrelated", "其他体育服务"))
        ui.onNodeWithText("其他体育服务").assertDoesNotExist()
        ui.onNodeWithText("提交请假").assertDoesNotExist()
        tap("请假与销假")
        ui.onNodeWithText("提交请假").assertIsDisplayed()
        expectOpened()
        tap("新服务")
        expectOpened(unknown)
        tap("提交请假")
        expectOpened(unknown, submit)
    }
}
