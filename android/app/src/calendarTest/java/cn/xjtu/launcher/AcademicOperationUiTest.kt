package cn.xjtu.launcher

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.data.campusToday
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.design.LocalAccountKey
import cn.xjtu.launcher.feature.campus.Destination
import cn.xjtu.launcher.feature.campus.LocalServiceMenu
import cn.xjtu.launcher.feature.campus.Operation
import cn.xjtu.launcher.feature.campus.OperationPage
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h900dp-mdpi")
class AcademicOperationUiTest {
    @get:Rule val ui = createComposeRule()
    private val current = "2026-2027-1"
    private val previous = "2025-2026-2"
    private val upcoming = "2026-2027-2"
    private val calls = mutableListOf<Pair<String, String?>>()

    private fun grade(term: String, course: String) = JSONObject()
        .put("term", term).put("course", course).put("score", "88").put("credits", 2)

    private fun show(kind: String, term: String? = null, owner: String = "sample:undergrad") {
        val menu = listOf("term", "termGrades", "termExams", "mobileGrades", "evaluations", "credits").map {
            val fields = JSONArray()
            if (it != "term" && it != "credits") fields.put(JSONObject()
                .put("key", "term").put("label", "学期").put("optional", it == "mobileGrades")
                .put("initial", "").put("numeric", false))
            Operation(JSONObject().put("kind", it).put("title", it).put("group", "教务")
                .put("section", "成绩与考试").put("fields", fields))
        }
        val target = Destination(menu.first { it.kind == kind }, JSONObject().also {
            if (term != null) it.put("term", term)
        })
        val data = CampusData { request, _, params ->
            val chosen = params?.opt("term") as? String
            calls.add(request to chosen)
            val reply = JSONObject().put("status", "ok")
            when (request) {
                "term" -> reply.put("data", current)
                "grades" -> reply.put("items", JSONArray()
                    .put(grade(current, "本期摘要")).put(grade(previous, "往期摘要")))
                "termGrades" -> reply.put("data", JSONArray().put(grade(requireNotNull(chosen), "学期课程")))
                "termExams" -> reply.put("data", JSONArray().put(JSONObject().put("course", "期末考试")
                    .put("date", campusToday().plusDays(5).toString()).put("time", "08:00-10:00")
                    .put("location", "示例教室").put("seat", "003")))
                "mobileGrades" -> reply.put("data", JSONArray()
                    .put(grade(current, "移动本期")).put(grade(previous, "移动往期")))
                "selection" -> {
                    assertEquals("terms", params?.optString("action"))
                    reply.put("data", JSONObject().put("terms", JSONArray()
                        .put(JSONObject().put("term", current).put("name", "已列出学期"))
                        .put(JSONObject().put("term", upcoming).put("name", "下一教学学期"))))
                }
                "evaluations" -> reply.put("cards", JSONArray().also { cards ->
                    if (chosen == previous) cards.put(JSONObject().put("title", "课程评教")
                        .put("text", "已完成").put("links", JSONArray()))
                })
                "credits" -> reply.put("data", JSONObject().put("earned", 45).put("gpa", 3.75)
                    .put("gpaCredits", 30).put("mean", 88).put("gradedCredits", 29).put("incomplete", 0))
                else -> error("Unrequested service: $request")
            }
        }
        ui.setContent {
            LauncherTheme {
                CompositionLocalProvider(LocalServiceMenu provides menu, LocalAccountKey provides owner) {
                    OperationPage(target, data, Color.Black, {}) { next, _ -> error("Unexpected navigation to $next") }
                }
            }
        }
    }

    private fun shown(label: String): SemanticsNodeInteraction {
        ui.waitUntil(8000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        return ui.onNodeWithText(label).assertIsDisplayed()
    }

    private fun choose(label: String) {
        val option = hasText(label) and isEnabled()
        ui.waitUntil(8000) { ui.onAllNodes(option).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(option).performSemanticsAction(SemanticsActions.OnClick)
    }

    @Test fun examsOfferPublishedTermsBeforeGradesAreAvailable() {
        show("termExams")
        shown(previous)
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
        ui.runOnIdle { assertFalse(calls.any { it.first == "selection" || it.first == "termExams" }) }
        choose("更多学期")
        choose("下一教学学期")
        shown("期末考试")
        shown("座位号 003")
        ui.runOnIdle {
            assertEquals(listOf("termExams" to upcoming), calls.filter { it.first == "termExams" })
            assertEquals(1, calls.count { it.first == "selection" })
        }
    }

    @Test fun gradeLinkUsesItsTermWithoutLoadingTheDefaultList() {
        show("termGrades", previous)
        shown("学期课程")
        shown(previous)
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf("termGrades" to previous), calls) }
    }

    @Test fun mobileLinkRequiresConsentAndKeepsItsTerm() {
        show("mobileGrades", previous)
        shown("查询移动教务成绩")
        ui.runOnIdle { assertTrue(calls.isEmpty()) }
        choose("查询移动教务成绩")
        shown("移动往期")
        ui.onNodeWithText("移动本期").assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf("mobileGrades" to previous), calls) }
    }

    @Test fun mobileSearchShowsAllTermsOnlyAfterConsent() {
        show("mobileGrades")
        shown("查询移动教务成绩")
        ui.runOnIdle { assertTrue(calls.isEmpty()) }
        choose("查询移动教务成绩")
        shown("移动往期")
        shown("移动本期")
        ui.onNodeWithContentDescription("选择学期").performClick()
        choose(previous)
        shown(previous)
        shown("移动往期")
        ui.onNodeWithText("移动本期").assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf("mobileGrades" to null), calls) }
    }

    @Test fun evaluationSearchSelectsTermsInPlaceAndDropsThePreviousResults() {
        show("evaluations")
        shown(previous)
        ui.runOnIdle { assertFalse(calls.any { it.first == "evaluations" }) }
        choose(previous)
        shown("课程评教")
        ui.onNodeWithContentDescription("选择学期").performClick()
        choose("本学期")
        shown("该学期暂无评教任务")
        ui.onNodeWithText("课程评教").assertDoesNotExist()
        ui.runOnIdle {
            assertEquals(listOf("evaluations" to previous, "evaluations" to current), calls.filter { it.first == "evaluations" })
        }
    }

    @Test fun evaluationLinkBypassesThePickerWhenItsTermIsKnown() {
        show("evaluations", previous)
        shown("课程评教")
        ui.runOnIdle { assertEquals(listOf("evaluations" to previous), calls) }
    }

    @Test fun creditsClearlyShowTheCumulativeScope() {
        show("credits")
        shown("教务系统 · 全部学期")
        shown("已获学分")
        shown("3.75")
        shown("计入绩点的学分")
        ui.runOnIdle { assertEquals(listOf("credits" to null), calls) }
    }

    @Test fun graduateTermPickerNeverRequestsTheUndergraduateCatalog() {
        show("termGrades", owner = "sample:graduate")
        shown(previous)
        choose("更多学期")
        shown("补充未列出的学期")
        ui.runOnIdle { assertEquals(listOf("grades" to null), calls) }
    }
}
