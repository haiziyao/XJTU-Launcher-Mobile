package cn.xjtu.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.campus.Destination
import cn.xjtu.launcher.feature.campus.Operation
import cn.xjtu.launcher.feature.campus.OperationPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp-mdpi")
class EnrollmentPreviewUiTest {
    @get:Rule val ui = createComposeRule()

    private fun show(data: CampusData) {
        val target = Destination(Operation(JSONObject(
            """{"kind":"enrollment","title":"学籍信息","group":"教务","section":"个人资料",
                "fields":[],"enrollmentPreview":true}"""
        )))
        ui.setContent { LauncherTheme { OperationPage(target, data, Color.Black, {}, { _, _ -> }) } }
    }

    @Test fun slowOfficialReadShowsVerifiedPreviewAndKeepsTheRealErrorUntilRetrySucceeds() {
        val finish = CompletableDeferred<Unit>()
        var official = 0
        var preview = 0
        show(CampusData { kind, interactive, _ ->
            if (kind == "enrollmentPreview") {
                assertFalse(interactive)
                preview++
                JSONObject("""{"status":"ok","data":{"major":"示例专业","user_no":"private"}}""")
            } else if (++official == 1) {
                finish.await()
                JSONObject("""{"status":"error","code":"Http","httpStatus":503}""")
            } else JSONObject("""{"status":"ok","cards":[{"title":"示例学院","text":"","links":[]}]}""")
        })
        ui.mainClock.advanceTimeBy(800)
        ui.onNodeWithText("思源学堂资料", substring = true).assertIsDisplayed()
        ui.onNodeWithText("示例专业").assertIsDisplayed()
        ui.onNodeWithText("正在读取学籍信息…").assertIsDisplayed()
        ui.onNodeWithText("private", substring = true).assertDoesNotExist()
        ui.runOnIdle { finish.complete(Unit) }
        ui.onNodeWithText("（C01）", substring = true).assertIsDisplayed()
        ui.onNodeWithText("示例专业").assertIsDisplayed()
        ui.onNodeWithText("重试").performClick()
        ui.onNodeWithText("示例学院").assertIsDisplayed()
        ui.onNodeWithText("示例专业").assertDoesNotExist()
        ui.onNodeWithText("（C01）", substring = true).assertDoesNotExist()
        ui.runOnIdle {
            assertEquals(2, official)
            assertEquals(1, preview)
        }
    }

    @Test fun refreshShowsLastVerifiedTimeAndLoginFailureRemovesIt() {
        var calls = 0
        show(CampusData { kind, _, _ ->
            assertEquals("enrollment", kind)
            when (++calls) {
                1 -> JSONObject("""{"status":"ok","data":{"major":"本次专业"},
                    "cards":[{"title":"学校学籍","text":"本次专业","links":[]}]}""")
                2 -> JSONObject("""{"status":"error","code":"EntryUnavailable"}""")
                3 -> JSONObject("""{"status":"error","code":"SessionExpired"}""")
                else -> throw AssertionError("An expired session must not trigger automatic enrollment retries")
            }
        })
        ui.onNodeWithText("学校学籍").assertIsDisplayed()
        ui.onNodeWithContentDescription("刷新").performClick()
        ui.onNodeWithText("上次查询的学籍信息", substring = true).assertIsDisplayed()
        ui.onNodeWithText("本次专业").assertIsDisplayed()
        ui.onNodeWithText("（C01）", substring = true).assertIsDisplayed()
        ui.onNodeWithText("重试").performClick()
        ui.onNodeWithText("会话已失效", substring = true).assertIsDisplayed()
        ui.mainClock.advanceTimeBy(1_000)
        ui.onNodeWithText("本次专业").assertDoesNotExist()
        ui.runOnIdle { assertEquals(3, calls) }
    }

    @Test fun anotherServiceCanRevokeAlreadyVisibleOfficialCardsWithoutClosingThePage() {
        val calls = mutableListOf<String>()
        val data = CampusData { kind, _, _ ->
            calls += kind
            if (kind == "enrollment") JSONObject("""{"status":"ok","data":{"major":"旧专业"},
                "cards":[{"title":"旧学籍","text":"旧专业","links":[]}]}""")
            else JSONObject("""{"status":"error","code":"IdentityConflict"}""")
        }
        show(data)
        ui.onNodeWithText("旧学籍").assertIsDisplayed()
        ui.runOnIdle { runBlocking { data.operation("term", JSONObject()) } }
        ui.mainClock.advanceTimeBy(800)
        ui.onNodeWithText("旧学籍").assertDoesNotExist()
        ui.onNodeWithText("旧专业").assertDoesNotExist()
        ui.onNodeWithText("请确认本研身份及教务访问权限").assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf("enrollment", "term"), calls) }
    }

    @Test fun previewExpiresWhileTheFailedPageIsOpenWithoutAnotherRequest() {
        var time = 0L
        var calls = 0
        val data = CampusData({ time }) { kind, _, _ ->
            calls++
            if (kind == "enrollmentPreview") JSONObject("""{"status":"ok","data":{"major":"即将到期资料"}}""")
            else JSONObject("""{"status":"error","code":"Http","httpStatus":503}""")
        }
        runBlocking { data.loadEnrollmentPreview() }
        time = 299_000L
        show(data)
        ui.onNodeWithText("即将到期资料").assertIsDisplayed()
        ui.onNodeWithText("（C01）", substring = true).assertIsDisplayed()
        time = 300_000L
        ui.mainClock.advanceTimeBy(1_600)
        ui.onNodeWithText("即将到期资料").assertDoesNotExist()
        ui.onNodeWithText("（C01）", substring = true).assertIsDisplayed()
        ui.runOnIdle { assertEquals(2, calls) }
    }
}
