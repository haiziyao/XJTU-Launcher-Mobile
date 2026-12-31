package cn.xjtu.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.data.campusToday
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.campus.AttendanceHub
import cn.xjtu.launcher.feature.campus.Destination
import cn.xjtu.launcher.feature.campus.Operation
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp-mdpi")
class AttendanceQueryTest {
    @get:Rule val ui = createComposeRule()

    private fun show(kind: String, data: CampusData) {
        val title = if (kind == "punches") "打卡明细" else "课程考勤"
        val target = Destination(Operation(JSONObject(
            """{"kind":"$kind","title":"$title","group":"教务","section":"考勤","fields":[]}"""
        )), JSONObject("""{"from":"2025-12-29","to":"2026-01-04"}"""))
        ui.setContent {
            LauncherTheme { AttendanceHub(target, data, Color.Black, {}) { _, _ -> error("不应跳转") } }
        }
    }

    private fun query(preset: String? = null) {
        fun tap(label: String) {
            ui.onNodeWithText(label).performScrollTo().assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        }
        ui.onNodeWithContentDescription("选择日期").performClick()
        if (preset != null) tap(preset)
        tap("查询")
    }

    @Test fun foldedIdentifiersAndNoPageSummaryStillMatchTheCorrectDay() {
        val reads = mutableListOf<String>()
        show("attendance", CampusData { kind, _, params ->
            reads += kind
            if (kind == "attendance") JSONObject("""{"status":"ok","data":{"page":1,"page_size":50,"total":2,
                "rows":[{"date":"2025-12-29","course":"示例数学","status":"出勤","id":"A"},
                        {"date":"2025-12-30","course":"示例数学","status":"迟到","id":"B"}]},"cards":[
                {"title":"示例数学","text":"日期  2025-12-29\n状态  出勤","reference":"编号  A","links":[]},
                {"title":"示例数学","text":"日期  2025-12-30\n状态  迟到","reference":"编号  B","links":[]}]}""")
            else {
                assertEquals("2025-12-30", requireNotNull(params).getString("from"))
                assertEquals("2025-12-30", params.getString("to"))
                JSONObject("""{"status":"ok","data":{"page":1,"page_size":50,"total":1,
                    "rows":[{"time":"09:00","valid":false,"id":"C"}]},"cards":[
                    {"title":"09:00","text":"有效  否","reference":"编号  C","links":[]}]}""")
            }
        })
        ui.onNodeWithText("只看异常").performClick()
        ui.onNodeWithText("出勤").assertDoesNotExist()
        ui.onNodeWithText("迟到").performClick()
        ui.onNodeWithText("核对当日打卡", substring = true).performClick()
        ui.onNodeWithText("09:00").assertIsDisplayed()
        ui.onNodeWithText("无效").assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf("attendance", "punches"), reads) }
    }

    @Test fun requeryKeepsPageAndFilterUntilTheDateRangeChanges() {
        val calls = mutableListOf<Triple<String, String, Int>>()
        show("attendance", CampusData { kind, _, params ->
            assertEquals("attendance", kind)
            val query = requireNotNull(params)
            val from = query.getString("from")
            val to = query.getString("to")
            val page = query.getInt("page")
            calls += Triple(from, to, page)
            val status = if (page == 1) "迟到" else "出勤"
            JSONObject("""{"status":"ok","data":{"page":$page,"page_size":1,"total":2,
                "rows":[{"date":"$to","course":"课程 $page","status":"$status"}]},"cards":[
                {"title":"","text":"页码  $page\n每页条数  1\n总数  2","links":[]},
                {"title":"课程 $page","text":"日期  $to\n状态  $status","links":[]}
            ]}""")
        })
        val first = Triple("2025-12-29", "2026-01-04", 1)
        val second = first.copy(third = 2)
        ui.onNodeWithText("只看异常").performClick()
        query()
        ui.onNodeWithText("显示全部").assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf(first, first), calls) }

        ui.onNodeWithText("下一页").performClick()
        ui.onNodeWithText("本页 0 条异常考勤").assertIsDisplayed()
        ui.onNodeWithText("课程 2").assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf(first, first, second), calls) }
        query()
        ui.onNodeWithText("显示全部").assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf(first, first, second, second), calls) }
        ui.onNodeWithText("显示全部").performClick()
        ui.onNodeWithText("课程 2").assertIsDisplayed()
        ui.onNodeWithText("上一页").performClick()
        ui.onNodeWithText("只看异常").performClick()
        ui.onNodeWithText("下一页").performClick()
        query("今天")
        ui.onNodeWithText("只看异常").assertIsDisplayed()
        ui.onNodeWithText("课程 1").assertIsDisplayed()
        ui.runOnIdle {
            val today = campusToday().toString()
            assertEquals(listOf(first, first, second, second, first, second, Triple(today, today, 1)), calls)
        }
    }

    @Test fun punchQuerySharesInFlightLoadAndRefreshesAfterCompletion() {
        var reads = 0
        val gate = CompletableDeferred<Unit>()
        show("punches", CampusData { kind, _, params ->
            assertEquals("punches", kind)
            assertEquals(1, requireNotNull(params).getInt("page"))
            reads++
            gate.await()
            JSONObject("""{"status":"ok","data":{"page":1,"page_size":50,"total":1,
                "rows":[{"time":"08:05","valid":false}]},"cards":[
                {"title":"","text":"页码  1\n每页条数  50\n总数  1","links":[]},
                {"title":"08:05","text":"有效  否","links":[]}
            ]}""")
        })
        query()
        ui.runOnIdle {
            assertEquals(1, reads)
            gate.complete(Unit)
        }
        ui.onNodeWithText("只看异常").performClick()
        query()
        ui.onNodeWithText("显示全部").assertIsDisplayed()
        ui.onNodeWithText("08:05").assertIsDisplayed()
        ui.runOnIdle { assertEquals(2, reads) }
    }
}
