package cn.xjtu.launcher

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.campus.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h780dp-mdpi")
class LearningBrowserUiTest {
    @get:Rule val ui = createComposeRule()

    private fun target(kind: String, params: JSONObject = JSONObject()): Destination {
        val spec = JSONObject("""{"kind":"$kind","title":"课程活动","group":"学堂","section":"思源学堂","fields":[
            {"key":"id","label":"课程编号","optional":false,"numeric":true,"initial":""}]}""")
        if (kind == "submitWork") {
            spec.put("write", true).put("title", "提交作业")
            spec.getJSONArray("fields").getJSONObject(0).put("key", "activity").put("label", "活动编号")
        }
        return Destination(Operation(spec), params)
    }

    private fun tapInSheet(text: String) = ui.onNodeWithText(text).performScrollTo()
        .performSemanticsAction(SemanticsActions.OnClick)

    @Test fun searchIsOptionalAndTwoCoursesWithTheSameNameStayDistinct() {
        val current = mutableStateOf(target("activities"))
        val reads = mutableListOf<String>()
        val opened = mutableListOf<Pair<String, JSONObject>>()
        val data = CampusData { kind, _, params ->
            reads += kind
            when (kind) {
                "courses" -> JSONObject("""{"status":"ok","data":[
                    {"id":901,"name":"示例数学","course_code":"一班"},
                    {"id":902,"name":"示例数学","course_code":"二班"},
                    {"id":903,"name":"示例英语","course_code":"三班"}]}""")
                "activities" -> {
                    assertEquals(1, requireNotNull(params).length())
                    assertEquals(902, params.getInt("id"))
                    JSONObject("""{"status":"ok","data":[{"id":71,"type":"lesson","title":"录像甲"},
                        {"id":72,"type":"homework","title":"练习甲","end_time":"2026-12-07T16:00:00Z"}]}""")
                }
                else -> error("unexpected read: $kind")
            }
        }
        ui.setContent {
            LauncherTheme {
                OperationPage(current.value, data, Color.Black, {}) { kind, args ->
                    if (kind == "activities") current.value = target(kind, args) else opened.add(kind to args)
                }
            }
        }
        ui.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        ui.onAllNodesWithText("示例数学").assertCountEquals(2)
        ui.onNodeWithContentDescription("搜索课名").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("物理")
        ui.onNodeWithText("重置筛选").performClick()
        ui.onNodeWithText("二班").performClick()
        ui.onNodeWithText("示例数学").assertIsDisplayed()
        ui.onNodeWithText("课程编号").assertDoesNotExist()
        ui.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        ui.onNodeWithText("2026-12-08 00:00", substring = true).assertExists()
        ui.onNodeWithText("作业").performClick()
        ui.onNodeWithText("录像甲").assertDoesNotExist()
        ui.onNodeWithContentDescription("练习甲的更多操作").performClick()
        tapInSheet("提交作业")
        ui.runOnIdle {
            assertEquals(listOf("courses", "activities"), reads)
            val (kind, args) = opened.single()
            assertEquals("submitWork", kind)
            assertEquals(72, args.getInt("activity"))
            assertEquals("示例数学 · 练习甲", args.getString("_context"))
        }
    }

    @Test fun preselectedCourseLoadsDirectlyAndRetryDoesNotChangeTheCourse() {
        val reads = mutableListOf<String>()
        val target = target("courseWork", WorkCourse(37, "示例课程", "甲班").destination())
        val data = CampusData { kind, _, params ->
            assertEquals(37, requireNotNull(params).getInt("id"))
            reads += kind
            when (reads.size) {
                1 -> JSONObject("""{"status":"error","code":"Unsupported"}""")
                2 -> JSONObject("""{"status":"ok","data":[]}""")
                else -> JSONObject("""{"status":"ok","data":[{"id":31,"type":"lesson","title":"示例课堂"}]}""")
            }
        }
        ui.setContent { LauncherTheme { OperationPage(target, data, Color.Black, {}) { _, _ -> fail() } } }
        ui.onNodeWithText("这门课暂无待办").assertDoesNotExist()
        ui.onNodeWithText("重试").performClick()
        ui.onNodeWithText("这门课暂无待办").assertIsDisplayed()
        ui.onNodeWithText("活动与资料").performClick()
        ui.onNodeWithText("示例课堂").assertIsDisplayed()
        ui.onNodeWithContentDescription("示例课堂的更多操作").assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf("courseWork", "courseWork", "activities"), reads) }
    }

    @Test fun missingAssignmentStartsAtCoursesAndNeverPreparesAWriteOnSelection() {
        val current = mutableStateOf(target("submitWork"))
        val opened = mutableListOf<String>()
        val data = CampusData { kind, _, params ->
            when (kind) {
                "courses" -> JSONObject("""{"status":"ok","data":[{"id":17,"name":"示例力学"}]}""")
                "activities" -> {
                    assertEquals(17, requireNotNull(params).getInt("id"))
                    JSONObject("""{"status":"ok","data":[{"id":43,"title":"课上录像","type":"lesson"},
                        {"id":44,"title":"练习乙","type":"homework"}]}""")
                }
                else -> error("unexpected read: $kind")
            }
        }
        ui.setContent {
            LauncherTheme {
                OperationPage(current.value, data, Color.Black, {}) { kind, args ->
                    opened += kind
                    if (kind == "activities") current.value = target(kind, args)
                }
            }
        }
        ui.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        ui.onNodeWithText("示例力学").performClick()
        ui.onNodeWithText("课上录像").assertDoesNotExist()
        ui.onNodeWithText("练习乙").performClick()
        ui.onNodeWithText("提交作业").assertHasClickAction()
        ui.runOnIdle { assertEquals(listOf("activities"), opened) }
    }

    @Test fun homeworkReturnsToTheSelectedCourseAfterOpeningActivities() {
        val hub = mutableStateOf(true)
        val data = CampusData { kind, _, _ ->
            when (kind) {
                "courses" -> JSONObject("""{"status":"ok","data":[{"id":31,"name":"示例化学"}]}""")
                "homework" -> JSONObject("""{"status":"ok","items":[]}""")
                "activities" -> JSONObject("""{"status":"ok","data":[]}""")
                else -> error(kind)
            }
        }
        ui.setContent {
            LauncherTheme {
                val holder = rememberSaveableStateHolder()
                if (hub.value) holder.SaveableStateProvider("homework") {
                    HomeworkHub(data, Color.Black, "返回", {}) { kind, args ->
                        assertEquals("activities", kind)
                        assertEquals(31, args.getInt("id"))
                        assertEquals("示例化学", args.getString("_context"))
                        hub.value = false
                    }
                }
            }
        }
        ui.onNodeWithText("我的课程").performClick()
        tapInSheet("示例化学")
        ui.onNodeWithText("活动与资料").performClick()
        ui.onNodeWithText("换课程").assertDoesNotExist()
        ui.runOnIdle { hub.value = true }
        ui.onNodeWithText("换课程").assertIsDisplayed()
        ui.onNodeWithText("示例化学").assertIsDisplayed()
    }
}
