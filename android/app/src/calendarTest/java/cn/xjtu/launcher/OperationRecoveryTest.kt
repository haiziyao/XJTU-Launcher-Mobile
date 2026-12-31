package cn.xjtu.launcher

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.data.campusToday
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.campus.Destination
import cn.xjtu.launcher.feature.campus.HomeworkHub
import cn.xjtu.launcher.feature.campus.LocalServiceMenu
import cn.xjtu.launcher.feature.campus.Operation
import cn.xjtu.launcher.feature.campus.OperationPage
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp-mdpi")
class OperationRecoveryTest {
    @get:Rule val ui = createComposeRule()

    @Test fun runningRecordsAndScoreShareALocalCaptionButExemptionsDoNot() {
        fun read(kind: String, title: String) = Operation(JSONObject("""{
            "kind":"$kind","title":"$title","group":"体育","section":"校园跑","source":"runningTerms",
            "fields":[{"key":"term","label":"学期","initial":"","numeric":false,"optional":false}]}"""))
        val records = read("runningRecords", "跑步记录")
        val score = read("runningScore", "校园跑成绩")
        val exemption = Operation(JSONObject("""{"kind":"runningExemption","title":"申请校园跑免跑",
            "group":"体育","section":"校园跑","fields":[],"write":true}"""))
        val menu = listOf(records, score, exemption)
        val stack = mutableStateListOf(Destination(records, JSONObject().put("term", "T1").put("_sportsTitle", "示例秋季")))
        val calls = mutableListOf<String>()
        val data = CampusData { kind, _, payload ->
            val params = requireNotNull(payload)
            assertEquals("T1", params.getString("term"))
            assertFalse(params.has("_sportsTitle"))
            assertEquals(if (kind == "runningRecords") 2 else 1, params.length())
            calls += kind
            JSONObject("""{"status":"ok","cards":[],"data":[]}""")
        }
        ui.setContent {
            LauncherTheme {
                CompositionLocalProvider(LocalServiceMenu provides menu) {
                    val target = stack.last()
                    key(target) {
                        OperationPage(target, data, Color.Black, {}) { next, args ->
                            stack.add(Destination(menu.single { it.kind == next }, args))
                        }
                    }
                }
            }
        }
        ui.onNodeWithText("校园跑成绩").performClick()
        ui.runOnIdle { assertEquals("示例秋季", stack.last().initial.getString("_sportsTitle")) }
        ui.onNodeWithText("跑步记录").performClick()
        ui.runOnIdle { assertEquals("示例秋季", stack.last().initial.getString("_sportsTitle")) }
        ui.onNodeWithText("更多相关服务").performClick()
        ui.onNodeWithText("申请校园跑免跑").performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(listOf("runningRecords", "runningScore", "runningRecords"), calls)
            assertEquals(0, stack.last().initial.length())
        }
    }

    @Test fun runningExemptionDisplaysRulesAndDiscardsWithoutUsingTheBrowsedTerm() {
        val action = Operation(JSONObject("""{"kind":"runningExemption","title":"申请校园跑免跑",
            "section":"校园跑","group":"体育","write":true,"fields":[]}"""))
        val rules = Operation(JSONObject("""{"kind":"runningRules","title":"校园跑规则",
            "section":"校园跑","group":"体育","fields":[]}"""))
        val target = Destination(action, JSONObject().put("term", "past"))
        val calls = mutableListOf<String>()
        val data = CampusData { kind, _, payload ->
            assertEquals("campusAction", kind)
            val params = requireNotNull(payload)
            calls += params.getString("action")
            when (calls.last()) {
                "prepare" -> {
                    assertEquals("runningExemption", params.getString("operation"))
                    assertEquals(0, params.getJSONObject("fields").length())
                    JSONObject("""{"status":"ok","data":{"token":15,"title":"申请校园跑免跑",
                        "preview":{"info":"不指定学期"}},"cards":[{"title":"","text":"说明  不指定学期","links":[]}]}""")
                }
                "discard" -> {
                    assertEquals(15L, params.getLong("token"))
                    JSONObject("""{"status":"ok","cards":[]}""")
                }
                else -> error("Unexpected action")
            }
        }
        ui.setContent {
            LauncherTheme {
                CompositionLocalProvider(LocalServiceMenu provides listOf(action, rules)) {
                    OperationPage(target, data, Color.Black, {}) { next, params ->
                        assertEquals("runningRules", next)
                        assertEquals(0, params.length())
                        calls += next
                    }
                }
            }
        }
        ui.onNodeWithText("查看校园跑规则").performClick()
        ui.runOnIdle { assertEquals(listOf("runningRules"), calls) }
        ui.onNodeWithText("核对免跑申请").performClick()
        ui.onNodeWithText("说明  不指定学期").assertIsDisplayed()
        ui.onNodeWithText("确认申请校园跑免跑").assertIsEnabled()
        ui.onNodeWithText("放弃此次操作").performClick()
        ui.onNodeWithText("确认申请校园跑免跑").assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf("runningRules", "prepare", "discard"), calls) }
    }

    @Test fun sickLeaveExplainsTheUploadAndNeedsAFileBeforeReview() {
        val upload = Operation(JSONObject("""{"kind":"uploadLeave","title":"上传请假证明",
            "section":"请假","group":"办事","write":true,"fields":[
            {"key":"file","label":"选择文件（最大 6 MB）","initial":"","optional":false}]}"""))
        val target = Destination(upload, JSONObject().put("_leaveType", "sick").put("_context", "病假证明"))
        val data = CampusData { _, _, _ -> error("No file selected") }
        ui.setContent { LauncherTheme { OperationPage(target, data, Color.Black, {}) { _, _ -> fail() } } }
        ui.onAllNodesWithText("病假证明").assertCountEquals(1)
        ui.onNodeWithText("病假证明").assertIsDisplayed()
        ui.onNodeWithText("选择文件（最大 6 MB）").assertIsEnabled()
        ui.onNodeWithText("核对证明文件").assertIsNotEnabled()
    }

    // ModalBottomSheet owns a second window. Invoke the node in that window
    // directly rather than injecting a coordinate into the underlying activity.
    private fun selectInSheet(label: String) {
        ui.onNodeWithText(label).performScrollTo().assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
    }

    @Test fun homeworkChecksSubmissionsOnlyForTheSelectedCoursesHomework() {
        val reads = mutableListOf<String>()
        val data = CampusData { kind, _, params ->
            reads += kind
            when (kind) {
                "homework" -> JSONObject("""{"status":"ok","items":[]}""")
                "courses" -> JSONObject("""{"status":"ok","data":[{"id":55,"name":"示例离散数学"}]}""")
                "activities" -> {
                    assertEquals(55, requireNotNull(params).getInt("id"))
                    JSONObject("""{"status":"ok","data":[
                        {"id":10,"type":"lesson","title":"课程录像"},
                        {"id":11,"type":"homework","title":"练习甲"},
                        {"id":12,"type":"homework","title":"练习乙","is_closed":true},
                        {"id":13,"type":"homework","title":"练习丙"}
                    ]}""")
                }
                "submissions" -> when (requireNotNull(params).getInt("id")) {
                    11 -> JSONObject("""{"status":"ok","data":[{"submitted_at":"2026-12-08T16:15:00Z"}]}""")
                    12 -> JSONObject("""{"status":"ok","data":[]}""")
                    13 -> JSONObject("""{"status":"ok","data":[
                        {"is_draft":true,"submitted_at":"2026-12-08T16:15:00Z"},
                        {"status":"submitted","state":"draft","submitted_at":"2026-12-09T16:15:00Z"}
                    ]}""")
                    else -> throw AssertionError("非作业活动不可查提交记录")
                }
                else -> throw AssertionError("不应触发 $kind")
            }
        }
        ui.setContent {
            LauncherTheme {
                HomeworkHub(data, Color.Black, "返回校园", {}) { _, _ -> throw AssertionError("仅查看作业") }
            }
        }
        ui.onNodeWithText("待交作业").assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf("homework"), reads) }
        ui.onNodeWithText("我的课程").performClick()
        selectInSheet("示例离散数学")
        ui.onNodeWithText("换课程").assertIsDisplayed()
        ui.onNodeWithText("已确认 1 项 · 已核对 3/3").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("2026-12-09 00:15 已交").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("暂无提交记录").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("仅保存草稿").performScrollTo().assertIsDisplayed()
        ui.runOnIdle { assertEquals(3, reads.count { it == "submissions" }) }
    }

    @Test fun homeworkResourcesIncludeDriveOnceAndKeepSeparateLmsStorage() {
        val data = CampusData { kind, _, _ ->
            assertEquals("homework", kind)
            JSONObject("""{"status":"ok","items":[]}""")
        }
        val destinations = mutableListOf<String>()
        ui.setContent {
            LauncherTheme {
                HomeworkHub(data, Color.Black, "返回校园", {}) { kind, _ -> destinations.add(kind) }
            }
        }
        ui.onNodeWithContentDescription("学习资源").performClick()
        ui.onNodeWithText("网盘已用空间").assertDoesNotExist()
        ui.onNodeWithText("教材检索").assertHasClickAction()
        ui.onNodeWithText("学堂存储").assertHasClickAction()
        selectInSheet("思源网盘")
        ui.runOnIdle { assertEquals(listOf("drive"), destinations) }
    }

    private fun confirmationScreen(reply: (String) -> JSONObject) {
        val target = Destination(Operation(JSONObject("""
            {"kind":"openMessage","title":"打开消息","section":"消息","group":"办事","write":true,"source":"messages",
             "fields":[{"key":"message","label":"消息编号","optional":false,"numeric":false,"initial":""}]}
        """)), JSONObject().put("message", "M2").put("_context", "课程安排"))
        val data = CampusData { kind, interactive, payload ->
            assertEquals("campusAction", kind)
            val params = requireNotNull(payload)
            val action = params.getString("action")
            assertEquals(action == "prepare", interactive)
            if (action == "prepare") {
                assertEquals("openMessage", params.getString("operation"))
                assertEquals(1, params.getJSONObject("fields").length())
                assertEquals("M2", params.getJSONObject("fields").getString("message"))
            } else {
                assertEquals(72L, params.getLong("token"))
                assertTrue(params.getBoolean("confirmed"))
            }
            reply(action)
        }
        ui.setContent { LauncherTheme { OperationPage(target, data, Color.Black, {}, { _, _ -> }) } }
        ui.onNodeWithText("消息编号").assertDoesNotExist()
        ui.onNodeWithText("核对信息").assertIsDisplayed().performClick()
    }

    private fun actionPreview() = JSONObject("""
        {"status":"ok","data":{"token":72,"title":"打开消息","preview":{"message":"课程安排"}},
         "cards":[{"title":"课程安排","text":"打开后可能标记为已读","links":[]}]}
    """)

    @Test fun anExpiredFirstPreviewCanOnlyBePreparedAgainWithAnExplicitTap() {
        val calls = mutableListOf<String>()
        confirmationScreen { action ->
            calls += action
            if (action == "prepare") actionPreview() else JSONObject("""{"status":"error","code":"DraftExpired"}""")
        }
        ui.onNodeWithText("确认打开消息").performScrollTo().performClick()
        ui.onNodeWithText("预览已失效，请重新核对").assertIsDisplayed()
        ui.onNodeWithText("确认打开消息").assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf("prepare","confirm"), calls) }
        ui.onNodeWithText("核对信息").performClick()
        ui.onNodeWithText("确认打开消息").assertExists()
        ui.runOnIdle { assertEquals(listOf("prepare","confirm","prepare"), calls) }
    }

    @Test fun unknownWriteOutcomeCannotBeReplayedOrPreparedInTheSameView() {
        val calls = mutableListOf<String>()
        confirmationScreen { action ->
            calls += action
            if (action == "prepare") actionPreview() else JSONObject("""{"status":"error","code":"Network"}""")
        }
        ui.onNodeWithText("确认打开消息").performScrollTo().performClick()
        ui.onNodeWithText("结果尚未确认", substring = true).assertIsDisplayed()
        for (text in listOf("确认打开消息", "核对信息", "重试")) ui.onNodeWithText(text).assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf("prepare","confirm"), calls) }
    }

    @Test fun aMalformedPreviewNeverLeavesALiveConfirmationButton() {
        confirmationScreen { actionPreview().put("cards", org.json.JSONArray()) }
        ui.onNodeWithText("核对信息").assertExists()
        ui.onNodeWithText("确认打开消息").assertDoesNotExist()
    }

    @Test fun enrollmentShowsLoadingThenC01AndRecoversWithOneRetry() {
        val target = Destination(Operation(JSONObject(
            """{"kind":"enrollment","title":"学籍信息","group":"教务","section":"个人资料","fields":[]}"""
        )))
        val firstReply = CompletableDeferred<Unit>()
        var calls = 0
        val data = CampusData { kind, interactive, params ->
            assertEquals("enrollment", kind)
            assertTrue(interactive)
            assertEquals(0, requireNotNull(params).length())
            if (++calls == 1) {
                firstReply.await()
                JSONObject("""{"status":"error","code":"Http","httpStatus":503}""")
            } else {
                JSONObject("""{"status":"ok","cards":[{"title":"示例学院","text":"示例专业","links":[]}]}""")
            }
        }
        ui.setContent { LauncherTheme { OperationPage(target, data, Color.Black, {}, { _, _ -> }) } }
        ui.onNodeWithText("正在读取学籍信息…").assertIsDisplayed()
        ui.onNodeWithContentDescription("刷新").assertIsNotEnabled()
        ui.runOnIdle { firstReply.complete(Unit) }
        val error = ui.onNodeWithText("（C01）", substring = true)
        error.assertIsDisplayed()
        ui.onNodeWithText("我的 → 账号管理", substring = true).assertIsDisplayed()
        ui.onNodeWithText("暂无可显示的学籍信息").assertDoesNotExist()
        ui.runOnIdle { assertEquals(1, calls) }
        ui.onNodeWithText("重试").performClick()
        ui.onNodeWithText("示例学院").assertIsDisplayed()
        error.assertDoesNotExist()
        ui.onNodeWithText("重试").assertDoesNotExist()
        ui.runOnIdle { assertEquals(2, calls) }
    }

    @Test fun punchesUseSelectedDatesOnPageOneAndBackRestoresAttendancePage() {
        fun operation(kind: String, title: String) = Operation(JSONObject(
            """{"kind":"$kind","title":"$title","group":"教务","section":"考勤","fields":[
                {"key":"from","label":"开始日期","initial":"2026-12-01","numeric":false,"optional":false},
                {"key":"to","label":"结束日期","initial":"2026-12-07","numeric":false,"optional":false},
                {"key":"page","label":"页码","initial":"1","numeric":true,"optional":true}
            ]}"""
        ))
        val history = mutableStateListOf(Destination(operation("attendance", "课程考勤")))
        val punches = operation("punches", "打卡明细")
        val today = campusToday()
        val start = today.minusDays(29).toString()
        val calls = mutableListOf<Pair<String, JSONObject>>()
        val data = CampusData { kind, _, params ->
            val query = requireNotNull(params)
            calls.add(kind to query)
            val page = query.getInt("page")
            if (kind == "punches") JSONObject("""{"status":"ok","data":{"page":1,"page_size":50,
                "rows":[{"time":"08:05","valid":true}]},"cards":[
                {"title":"","text":"页码  1\n每页条数  50","links":[]},
                {"title":"08:05","text":"有效  是","links":[]}
            ]}""") else JSONObject("""{"status":"ok","data":{"page":$page,"page_size":1,"total":4,
                "rows":[{"date":"${query.getString("to")}","course":"示例课程 $page","status":" 迟到 "}]},"cards":[
                {"title":"","text":"页码  $page\n每页条数  1\n总数  4","links":[]},
                {"title":"示例课程 $page","text":"日期  ${query.getString("to")}\n状态   迟到 ","links":[]}
            ]}""")
        }
        ui.setContent {
            LauncherTheme {
                val target = history.last()
                key(target) {
                    OperationPage(target, data, Color.Black, { history.removeAt(history.lastIndex) }) { kind, initial ->
                        assertEquals("punches", kind)
                        assertEquals(2, initial.length())
                        assertFalse(initial.has("page"))
                        history.add(Destination(punches, initial))
                    }
                }
            }
        }
        ui.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        ui.onNodeWithContentDescription("选择日期").performClick()
        selectInSheet("近 30 天")
        ui.onNodeWithText("${today.year}年${today.monthValue}月${today.dayOfMonth}日").assertExists()
        selectInSheet("查询")
        ui.runOnIdle {
            assertEquals(start, calls.last().second.getString("from"))
            assertEquals(today.toString(), calls.last().second.getString("to"))
        }
        repeat(3) { ui.onNodeWithText("下一页").performClick() }
        ui.onNodeWithText("示例课程 4").assertIsDisplayed()
        ui.onNodeWithText("本页 1 条异常考勤").assertIsDisplayed()
        ui.onNodeWithText("只看异常").performClick()
        ui.onNodeWithText("查看打卡明细").performClick()
        ui.onNodeWithText("打卡明细").assertIsDisplayed()
        ui.runOnIdle {
            val (kind, params) = calls.last()
            assertEquals("punches", kind)
            assertEquals(start, params.getString("from"))
            assertEquals(today.toString(), params.getString("to"))
            assertEquals(1, params.getInt("page"))
        }
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("课程考勤").assertIsDisplayed()
        ui.onNodeWithText("示例课程 4").assertIsDisplayed()
        ui.onNodeWithText("显示全部").assertIsDisplayed()
        ui.runOnIdle {
            val (kind, params) = calls.last()
            assertEquals("attendance", kind)
            assertEquals(start, params.getString("from"))
            assertEquals(today.toString(), params.getString("to"))
            assertEquals(4, params.getInt("page"))
        }
        ui.onNodeWithText("示例课程 4").performClick()
        ui.onNodeWithText("核对当日打卡", substring = true).performClick()
        ui.onNodeWithText("08:05").assertIsDisplayed()
        ui.onNodeWithText("有效").assertIsDisplayed()
        ui.onNodeWithText("迟到").assertIsDisplayed()
        ui.runOnIdle {
            val (kind, params) = calls.last()
            assertEquals("punches", kind)
            assertEquals(today.toString(), params.getString("from"))
            assertEquals(today.toString(), params.getString("to"))
        }
    }
}
