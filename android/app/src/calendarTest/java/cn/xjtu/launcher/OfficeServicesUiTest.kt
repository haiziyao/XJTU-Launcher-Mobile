package cn.xjtu.launcher

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.campus.Destination
import cn.xjtu.launcher.feature.campus.LocalServiceMenu
import cn.xjtu.launcher.feature.campus.OfficeServices
import cn.xjtu.launcher.feature.campus.Operation
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h820dp-mdpi")
class OfficeServicesUiTest {
    @get:Rule val ui = createComposeRule()
    private val opened = mutableListOf<Pair<String, JSONObject>>()
    private val menu = listOf(
        "leavePreview" to "请假条件", "leaveWindow" to "请假开放时间", "leaveHistory" to "请假记录",
        "uploadLeave" to "上传请假证明", "applyLeave" to "申请请假", "withdrawLeave" to "撤回请假申请",
        "cancelLeave" to "销假", "messages" to "消息列表", "openMessage" to "打开消息",
        "myServices" to "我的服务", "categories" to "服务分类"
    ).map { (kind, title) ->
        val write = kind in setOf("uploadLeave", "applyLeave", "withdrawLeave", "cancelLeave", "openMessage")
        val fields = JSONArray()
        if (kind == "leaveHistory") fields.put(JSONObject("""{"key":"page","optional":true}"""))
        Operation(JSONObject().put("kind", kind).put("title", title).put("group", "办事")
            .put("section", "办事").put("write", write).put("fields", fields))
    }

    private fun show(kind: String, reply: (String, JSONObject) -> JSONObject) {
        val target = Destination(menu.first { it.kind == kind })
        val data = CampusData { operation, _, params -> reply(operation, requireNotNull(params)) }
        ui.setContent {
            LauncherTheme {
                CompositionLocalProvider(LocalServiceMenu provides menu) {
                    OfficeServices(target, data, Color.Black, { fail("unexpected back navigation") }) { next, params ->
                        opened += next to params
                    }
                }
            }
        }
    }

    @Test fun emptyInboxIsReadableWithoutOpeningAnyMessage() {
        show("messages") { kind, _ ->
            assertEquals("messages", kind)
            JSONObject("""{"status":"ok","data":{"records":[]},"cards":[]}""")
        }
        ui.onNodeWithText("收件箱暂无消息").assertIsDisplayed()
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
        ui.runOnIdle { assertTrue(opened.isEmpty()) }
    }

    @Test fun onlyRecordLinksOfferActionsAndStatusFiltersComeFromTheLoadedRows() {
        val filters = mutableListOf<String>()
        show("leaveHistory") { kind, params ->
            assertEquals("leaveHistory", kind)
            assertEquals(1, params.getInt("page"))
            filters += params.optString("status")
            if (params.has("status")) {
                assertEquals("待审批", params.getString("status"))
                assertEquals(2, params.length())
                JSONObject("""{"status":"ok","data":{"records":[],"total":0},"cards":[]}""")
            } else {
                assertEquals(1, params.length())
                JSONObject("""{"status":"ok","data":{"pages":1,"records":[
                    {"leaveId":71,"leaveStatus":"待审批"},
                    {"leaveId":"72","leaveStatus":"待销假"},
                    {"leaveId":73,"leaveStatus":2}
                ]},"cards":[
                    {"title":"","text":"假别  病假\n开始时间  2026-12-14 08:00\n审批状态  待审批\n请假记录编号  71",
                        "links":[{"label":"核对撤回申请","kind":"withdrawLeave","params":{"record":"71"}}]},
                    {"title":"事假","text":"leaveStatus  待销假\nleaveId  72","links":[]},
                    {"title":"状态未知","text":"leaveStatus  2\nleaveId  73","links":[]}
                ]}""")
            }
        }
        ui.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        ui.onNodeWithText("撤回请假申请").assertDoesNotExist()
        ui.onNodeWithText("销假").assertDoesNotExist()
        ui.onNodeWithText("2").assertDoesNotExist()
        ui.onNodeWithText("核对撤回申请").performClick()
        ui.onNodeWithText("核对销假").performClick()
        ui.runOnIdle {
            assertEquals(listOf("withdrawLeave", "cancelLeave"), opened.map { it.first })
            assertEquals("71", opened.first().second.getString("record"))
            assertEquals("病假 · 2026-12-14 08:00 · 待审批", opened.first().second.getString("_context"))
            assertEquals("72", opened.last().second.getString("record"))
            assertEquals("事假 · 待销假", opened.last().second.getString("_context"))
        }
        ui.onNodeWithText("待审批").performClick()
        ui.onNodeWithText("没有符合条件的请假记录", substring = true).assertIsDisplayed()
        ui.onNodeWithText("核对撤回申请").assertDoesNotExist()
        ui.onNodeWithText("核对销假").assertDoesNotExist()
        ui.onNodeWithText("待销假").assertIsDisplayed()
        ui.onNodeWithText("全部").performClick()
        ui.onNodeWithText("核对销假").assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf("", "待审批", ""), filters) }
    }

    @Test fun leaveTypeSurvivesOtherTabsAndOnlyNavigatesToTheUpload() {
        val types = mutableListOf<String>()
        show("leavePreview") { kind, params ->
            if (kind == "leavePreview") {
                assertEquals(1, params.length())
                types += params.getString("type")
            } else {
                assertEquals("leaveWindow", kind)
                assertEquals(0, params.length())
            }
            JSONObject("""{"status":"ok","cards":[]}""")
        }
        ui.onNodeWithText("病假").performClick()
        ui.onNodeWithText("开放时间").performClick()
        ui.onNode(hasText("请假条件") and hasClickAction()).performClick()
        ui.onNodeWithText("上传证明").performClick()
        ui.runOnIdle {
            assertEquals(listOf("personal", "sick", "sick"), types)
            val (kind, params) = opened.single()
            assertEquals("uploadLeave", kind)
            assertEquals("sick", params.getString("_leaveType"))
            assertFalse(params.has("type"))
            assertEquals("病假证明", params.getString("_context"))
        }
    }

    @Test fun messageSelectionCarriesOnlyTheTitleAndIDToReview() {
        show("messages") { kind, _ ->
            assertEquals("messages", kind)
            JSONObject("""{"status":"ok","cards":[{"title":"校园活动通知","text":"正文  测试内容",
                "links":[{"kind":"openMessage","label":"查看详情","params":{"message":"A"}}]}]}""")
        }
        ui.onNodeWithText("查看详情").performClick()
        ui.runOnIdle {
            val (kind, params) = opened.single()
            assertEquals("openMessage", kind)
            assertEquals("校园活动通知", params.getString("_context"))
            assertEquals("A", params.getString("message"))
            assertEquals(2, params.length())
        }
    }

    @Test fun serviceListOpensBeforeSearchAndCancellingDoesNotChangeTheFilter() {
        val keywords = mutableListOf<String>()
        show("myServices") { kind, params ->
            assertEquals("myServices", kind)
            keywords += params.optString("keyword")
            if (params.has("keyword")) JSONObject("""{"status":"ok","cards":[]}""")
            else JSONObject("""{"status":"ok","cards":[{"title":"证明办理","text":"","links":[]}]}""")
        }
        ui.onNodeWithText("证明办理").assertIsDisplayed()
        ui.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        ui.onNodeWithContentDescription("搜索服务").performClick()
        ui.onNode(hasSetTextAction()).performTextInput(" 档案 ")
        ui.onNode(hasSetTextAction()).performImeAction()
        ui.onNodeWithText("没有匹配的服务", substring = true).assertIsDisplayed()
        ui.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        ui.onNodeWithContentDescription("搜索服务").performClick()
        ui.onNode(hasSetTextAction()).performTextReplacement("不提交")
        ui.onNodeWithContentDescription("关闭搜索").performClick()
        ui.onNodeWithText("与「档案」相关的服务").assertIsDisplayed()
        ui.onNodeWithText("清除筛选").performClick()
        ui.onNodeWithText("证明办理").assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf("", "档案", ""), keywords) }
    }
}
