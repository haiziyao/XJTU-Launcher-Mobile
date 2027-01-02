package cn.xjtu.launcher

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import cn.xjtu.launcher.feature.home.Today
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.feature.account.LoginDraft
import cn.xjtu.launcher.feature.account.LoginPanel
import cn.xjtu.launcher.feature.campus.Campus
import cn.xjtu.launcher.feature.campus.LocalMapVisible
import cn.xjtu.launcher.feature.campus.rememberCampusNavigation
import cn.xjtu.launcher.feature.campus.RoomLookup
import cn.xjtu.launcher.feature.campus.Wallet
import cn.xjtu.launcher.feature.profile.FeedbackForm
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w667dp-h320dp-land-mdpi")
class AdaptiveServiceTest {
    @get:Rule val ui = createComposeRule()

    @Test fun shortLandscapeShowsLastWeekAndKeepsTheDockReachable() {
        val today = LocalDate.of(2026, 12, 27)
        val selected = mutableStateOf(today)
        val opened = mutableListOf<String>()
        ui.setContent {
            LauncherTheme {
                Box(Modifier.size(550.dp, 296.dp)) {
                    Today(selected.value, { selected.value = it }, emptyList(), wallpaper = false, today = today,
                        pins = listOf("校园卡", "考试", "思源学堂", "空闲教室"), shortcut = { opened.add(it) }) {}
                }
            }
        }
        ui.onNodeWithContentDescription("12月31日 星期四", substring = true).assertIsDisplayed().performClick()
        ui.runOnIdle { assertEquals(LocalDate.of(2026, 12, 31), selected.value) }
        ui.onNodeWithContentDescription("搜索").assertIsDisplayed().performClick()
        ui.runOnIdle { assertEquals(listOf("搜索"), opened) }
    }

    @Test fun failedPasswordRetainedAcrossRouteAndClearedOnUsernameChange() {
        val draft = LoginDraft("direct")
        val failure = mutableStateOf<String?>(null)
        val attempts = mutableListOf<String>()
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.20f)) {
                LauncherTheme {
                    Column(Modifier.fillMaxSize()) {
                        LoginPanel(draft, false, failure.value, { _, password, route, _ ->
                            assertEquals("fixture", password)
                            attempts += route
                            failure.value = "连接失败"
                        })
                    }
                }
            }
        }
        val fields = ui.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("example")
        fields[0].performImeAction()
        fields[1].assertIsFocused().performTextInput("fixture")
        fields[1].performImeAction()
        ui.onNodeWithText("连接失败").assertExists()
        ui.onNodeWithContentDescription("显示密码").performClick()
        ui.onNodeWithContentDescription("隐藏密码").assertExists()
        ui.onNodeWithText("WebVPN").performScrollTo().performClick()
        ui.onNodeWithText("已切换通道。").assertExists()
        ui.onNodeWithText("上次登录提示　连接失败").assertExists()
        ui.onNodeWithText("重试登录").performScrollTo().performClick()
        ui.onNodeWithContentDescription("清除账号并更换").performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(listOf("direct", "webvpn"), attempts)
            assertTrue(draft.username.isEmpty() && draft.password.isEmpty() && !draft.revealed)
        }
    }

    @Test fun midnightKeepsAValidRoomDateAndTheManualPeriodUntilItExpires() {
        val date = mutableStateOf(LocalDate.of(2026, 12, 30))
        val data = CampusData { kind, _, p ->
            val result = if (kind == "roomOptions") {
                """{"campuses":[{"id":"x","name":"兴庆"}],"buildings":[{"id":"m","name":"主楼A","campus":"x"}]}"""
            } else {
                val request = requireNotNull(p)
                """[{"name":"教室 ${request.getString("date")} 第${request.getInt("start")}节"}]"""
            }
            JSONObject("""{"status":"ok","data":$result}""")
        }
        ui.setContent { LauncherTheme { Column(Modifier.fillMaxSize()) { RoomLookup(data.tools, 0, date.value) } } }
        ui.waitUntil(5000) { ui.onAllNodesWithText("1/1").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("1/1").performClick()
        ui.onNodeWithText("第 3–4 节").performClick()
        val result = "教室 2027-01-01 第3节"
        ui.waitUntil(5000) { ui.onAllNodesWithText(result).fetchSemanticsNodes().isNotEmpty() }
        ui.runOnIdle { date.value = date.value.plusDays(1) }
        ui.onNodeWithText("明天 1/1").assertExists()
        ui.onNodeWithText(result).assertExists()
        ui.runOnIdle { date.value = date.value.plusDays(1) }
        ui.onNodeWithText("今天 1/1").assertExists()
        ui.onNodeWithText(result).assertExists()
        ui.runOnIdle { date.value = date.value.plusDays(1) }
        ui.onNodeWithText(result).assertDoesNotExist()
        ui.onNodeWithText("已按你的选择查询。").assertDoesNotExist()
    }

    @Test fun locationChangeRequiresNewBuildingAndPreservesManualPeriod() {
        val seen = mutableListOf<String>()
        val data = CampusData { kind, _, p ->
            val options = """{"campuses":[{"id":"x","name":"兴庆"},{"id":"i","name":"创新港"}],
                "buildings":[{"id":"m","name":"主楼A","campus":"x"},{"id":"h","name":"涵英楼","campus":"i"}]}"""
            val result = if (kind == "roomOptions") options else {
                val request = requireNotNull(p)
                val key = request.getString("campus") + request.getString("building") + request.getInt("start")
                seen.add(key)
                """[{"name":"教室$key"}]"""
            }
            JSONObject("""{"status":"ok","data":$result}""")
        }
        ui.setContent { LauncherTheme { Column(Modifier.fillMaxSize()) { RoomLookup(data.tools, 0) } } }
        ui.waitUntil(5000) { ui.onAllNodesWithText("第 3–4 节").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("第 3–4 节").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("教室xm3").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("创新港").performScrollTo().assertIsDisplayed().performClick()
        ui.onNodeWithText("请选择楼宇").assertExists()
        ui.onNodeWithText("教室xm3").assertDoesNotExist()
        ui.onNodeWithText("校区").performTouchInput { swipeUp(startY = centerY, endY = centerY - 140) }
        ui.waitForIdle()
        ui.onNodeWithText("涵英楼").assertIsDisplayed().performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("教室ih3").fetchSemanticsNodes().isNotEmpty() }
        ui.runOnIdle {
            assertFalse(seen.any { it.startsWith("im") })
            assertEquals("i" to "h", data.tools.roomLocation)
        }
    }

    @Test fun walletSummaryAndRowsInSeparatePanes() {
        val data = CampusData { _, _, _ -> JSONObject("""{"status":"ok","data":{
            "balance":6280,"today":1460,"spent":2770,"transactions":[
            {"time":"${campusToday()} 12:18","merchant":"示例食堂","kind":"二维码支付","cents":-1460}]}}""") }
        ui.setContent { LauncherTheme { Column { Wallet(data.tools, 0, Color.Black) } } }
        ui.waitUntil(5000) { ui.onAllNodesWithText("示例食堂").fetchSemanticsNodes().isNotEmpty() }
        val left = ui.onNodeWithText("¥62.80").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val right = ui.onNodeWithText("−¥14.60").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(left.right < right.left)
    }

    @Test fun shortcutReturnsToItsOwnOrigin() {
        var closed = false
        val data = CampusData { _, _, _ -> JSONObject("""{"status":"ok","items":[]}""") }
        ui.setContent {
            LauncherTheme { Campus(false, data, shortcut = "成绩", closeShortcut = { closed = true }) {} }
        }
        ui.onNodeWithContentDescription("返回校园").assertDoesNotExist()
        ui.onNodeWithContentDescription("返回首页").performClick()
        ui.runOnIdle { assertTrue(closed) }
    }

    @Test fun openingServiceHidesRootNavigationAndBackRestoresIt() {
        val data = CampusData { _, _, _ -> JSONObject("""{"status":"ok","items":[]}""") }
        ui.setContent {
            val navigation = rememberCampusNavigation(data)
            LauncherTheme {
                if (!navigation.secondary) androidx.compose.material3.Text("主导航")
                Campus(false, data, navigation = navigation) {}
            }
        }
        ui.onNodeWithText("成绩与考试").performScrollTo().performClick()
        ui.onNodeWithText("主导航").assertDoesNotExist()
        ui.onNodeWithContentDescription("返回校园").performClick()
        ui.onNodeWithText("主导航").assertExists()
    }

    @Test @Config(qualifiers = "w360dp-h780dp-mdpi") fun libraryBackReleasesMapInTheFirstCatalogFrame() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        org.junit.Assume.assumeTrue(context.assets.list("seat-plugin")?.contains("index.html") == true)
        val data = CampusData { _, _, _ -> JSONObject("""{"status":"ok","data":{}}""") }
        val map = mutableStateOf(false)
        val frames = mutableListOf<Pair<Boolean, Boolean>>()
        lateinit var back: androidx.activity.OnBackPressedDispatcher
        ui.setContent {
            back = checkNotNull(androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            val navigation = rememberCampusNavigation(data)
            val primary = !navigation.secondary
            CompositionLocalProvider(LocalMapVisible provides map) {
                LauncherTheme { Campus(false, data, navigation = navigation) {} }
            }
            // Capture the route used for layout and the WebView lifetime after each commit.
            SideEffect { frames.add(primary to map.value) }
        }
        repeat(2) {
            ui.onNodeWithText("图书馆").performScrollTo().performClick()
            ui.runOnIdle {
                assertEquals(false to true, frames.last())
                frames.clear()
                back.onBackPressed()
            }
            ui.onNodeWithText("图书馆").assertIsDisplayed()
            ui.runOnIdle { assertEquals(listOf(true to false), frames.distinct()) }
        }

        ui.onNodeWithContentDescription("搜索服务").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("图书")
        ui.onNodeWithText("图书馆").performClick()
        ui.runOnIdle {
            assertEquals(false to true, frames.last())
            frames.clear()
            back.onBackPressed()
        }
        ui.onNode(hasSetTextAction()).assertTextContains("图书")
        ui.runOnIdle { assertEquals(listOf(false to false), frames.distinct()) }
        ui.onNodeWithContentDescription("关闭搜索").performClick()
        ui.runOnIdle { assertEquals(true to false, frames.last()) }
    }

    @Test @Config(qualifiers = "w360dp-h780dp-mdpi") fun feedbackPreservesOverlongPasteAndCountsUnicodeScalars() {
        val issue = "字".repeat(1799) + "😀"
        val contact = "😀".repeat(100)
        ui.setContent { LauncherTheme { FeedbackForm({}) { error("no send while editing") } } }
        val fields = ui.onAllNodes(hasSetTextAction())
        fields[0].performTextInput(issue + "多")
        fields[0].assertTextContains(issue + "多")
        ui.onNodeWithText("超出 1 个字，请精简后再预览").assertExists()
        ui.onNodeWithText("预览反馈").assertIsNotEnabled()
        fields[0].performTextReplacement(issue)
        fields[1].performTextInput(contact + "多")
        ui.onNodeWithText("联系方式最多 100 个字").assertExists()
        ui.onNodeWithText("预览反馈").assertIsNotEnabled()
        fields[1].performTextReplacement(contact)
        ui.onNodeWithText("预览反馈").assertIsEnabled()
    }

    @Test @Config(qualifiers = "w360dp-h780dp-mdpi") fun manualFeedbackNeedsPreviewThenConfirmation() {
        val seen = mutableListOf<String>()
        val issue = "测试预览中填写的问题描述"
        ui.setContent { LauncherTheme { FeedbackForm({}) { seen.add(it.issue); true } } }
        ui.onNodeWithText("预览反馈").assertIsNotEnabled()
        ui.onAllNodes(hasSetTextAction())[0].performTextInput(issue)
        ui.onNodeWithText("预览反馈").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("返回修改").performSemanticsAction(SemanticsActions.OnClick)
        ui.runOnIdle { assertTrue(seen.isEmpty()) }
        ui.onNodeWithText("预览反馈").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        ui.onNodeWithText("确认发送").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        ui.waitUntil(5000) { ui.onAllNodesWithText("反馈已发送，谢谢你的帮助。").fetchSemanticsNodes().isNotEmpty() }
        ui.runOnIdle { assertEquals(listOf(issue), seen) }
    }
}
