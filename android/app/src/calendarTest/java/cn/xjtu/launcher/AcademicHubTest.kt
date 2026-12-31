package cn.xjtu.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.data.campusToday
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.campus.AcademicHub
import cn.xjtu.launcher.feature.campus.Operation
import cn.xjtu.launcher.feature.campus.Service
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h900dp-mdpi")
class AcademicHubTest {
    @get:Rule val ui = createComposeRule()
    private val current = "2026-2027-1"
    private val previous = "2025-2026-2"
    private val calls = mutableListOf<Pair<String, String?>>()

    private fun grade(term: String, course: String) = JSONObject()
        .put("course", course).put("term", term).put("credits", 3).put("score", "92")

    private fun showHub() {
        val menu = listOf("term", "termGrades", "termExams", "mobileGrades").map { kind ->
            Operation(JSONObject().put("kind", kind).put("title", kind).put("group", "教务")
                .put("section", "成绩与考试").put("fields", JSONArray()))
        }
        val data = CampusData { kind, _, params ->
            calls.add(kind to params?.optString("term")?.takeIf { it.isNotBlank() })
            val result = JSONObject().put("status", "ok")
            when (kind) {
                "grades" -> result.put("items", JSONArray()
                    .put(grade(current, "本期课程")).put(grade(previous, "往期摘要")))
                "term" -> result.put("data", current)
                "termGrades" -> result.put("data", JSONArray().put(grade(previous, "往期课程")))
                "termExams" -> result.put("data", JSONArray().put(JSONObject()
                    .put("course", "往期考试").put("date", campusToday().minusDays(7).toString())
                    .put("time", "14:00").put("location", "主楼 C204").put("seat", "012")))
                "mobileGrades" -> result.put("data", JSONArray()
                    .put(grade(current, "移动本期")).put(grade(previous, "移动往期")))
                else -> error("Unexpected academic query: $kind")
            }
        }
        ui.setContent {
            LauncherTheme {
                AcademicHub(data, Color.Black, menu, Service.Grades, "返回校园", {},
                    { kind, _ -> error("Unexpected navigation: $kind") })
            }
        }
        expect("本学期")
        expect("本期课程")
        ui.onNodeWithText("往期摘要").assertDoesNotExist()
    }

    private fun expect(label: String): SemanticsNodeInteraction {
        try {
            ui.waitUntil(8000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        } catch (timeout: ComposeTimeoutException) {
            throw AssertionError("Missing '$label' after academic requests $calls", timeout)
        }
        return ui.onNodeWithText(label).assertIsDisplayed()
    }

    // The bottom sheet runs in a separate dialog window under Robolectric.
    private fun pressSheetAction(label: String) {
        expect(label).assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun choosePrevious() {
        ui.onNodeWithContentDescription("选择学期").performClick()
        pressSheetAction(previous)
    }

    @Test fun examsUseTheChosenTermAndGradesReturnToItsCachedResult() {
        showHub()
        choosePrevious()
        expect("往期课程")
        ui.onNodeWithText("考试").performClick()
        expect("已结束").performClick()
        expect("往期考试")
        expect("座位号 012")
        expect(previous)
        ui.onNodeWithText("成绩").performClick()
        expect("往期课程")
        expect(previous)
        ui.runOnIdle {
            assertEquals(listOf("termGrades" to previous, "termExams" to previous),
                calls.filter { it.first == "termGrades" || it.first == "termExams" })
            assertFalse(calls.any { it.first == "mobileGrades" || it.first == "exams" })
        }
    }

    @Test fun mobileSourceRequiresConfirmationAndChangingTermFiltersLocally() {
        showHub()
        ui.onNodeWithContentDescription("更多教务服务").performClick()
        pressSheetAction("移动教务成绩")
        val confirm = expect("查询移动教务成绩").assertIsEnabled()
        ui.runOnIdle { assertFalse(calls.any { it.first == "mobileGrades" }) }
        confirm.performSemanticsAction(SemanticsActions.OnClick)
        expect("移动本期")
        ui.onNodeWithText("移动往期").assertDoesNotExist()
        choosePrevious()
        expect("移动往期")
        ui.onNodeWithText("移动本期").assertDoesNotExist()
        ui.runOnIdle {
            assertEquals(listOf("mobileGrades" to null), calls.filter { it.first == "mobileGrades" })
            assertFalse(calls.any { it.first == "termGrades" })
        }
    }
}
