package cn.xjtu.launcher

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.campus.Destination
import cn.xjtu.launcher.feature.campus.LocalRoomCourses
import cn.xjtu.launcher.feature.campus.LocalServiceMenu
import cn.xjtu.launcher.feature.campus.LocalTextbookCourses
import cn.xjtu.launcher.feature.campus.Operation
import cn.xjtu.launcher.feature.campus.OperationPage
import cn.xjtu.launcher.feature.campus.resourceBatch
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h820dp-mdpi")
class TextbookHubUiTest {
    @get:Rule val ui = createComposeRule()

    private fun show(
        data: CampusData, kind: String = "textbooks", courses: List<Course> = emptyList(),
        open: (String, JSONObject) -> Unit = { _, _ -> error("unexpected navigation") }
    ) {
        val target = Destination(Operation(JSONObject(
            """{"kind":"$kind","title":"资源","group":"学堂","section":"图书资料","fields":[]}"""
        )))
        val files = Operation(JSONObject(
            """{"kind":"attachment","title":"下载课程附件","group":"学堂","section":"思源学堂","fields":[]}"""
        ))
        val personal = Course("个人日程", "自定义地点", LocalDate.of(2026, 12, 30), 3, 4)
        ui.setContent {
            LauncherTheme {
                CompositionLocalProvider(
                    LocalTextbookCourses provides courses, LocalRoomCourses provides listOf(personal),
                    LocalServiceMenu provides listOf(files)
                ) {
                    OperationPage(target, data, Color.Black, {}, open)
                }
            }
        }
    }

    private fun books(rows: List<JSONObject>) = JSONObject().put("status", "ok").put("data", JSONArray(rows))

    private fun fullPage() = books(List(20) { index ->
        JSONObject().put("title", "物理第${index + 1}册").put("author", "示例作者")
            .put("publisher", if (index == 0) "甲社" else "乙社")
    })

    @Test fun coursePickerUsesOnlySchoolTitlesAndSendsOnlyAnExplicitChoice() {
        val queries = mutableListOf<String>()
        val day = LocalDate.of(2026, 12, 30)
        val course = Course("大学物理", "未发送的教室", day, 1, 2)
        show(CampusData { kind, _, raw ->
            assertEquals("textbooks", kind)
            val params = requireNotNull(raw)
            assertEquals(2, params.length())
            assertEquals(1, params.getInt("page"))
            queries += params.getString("keyword")
            books(listOf(JSONObject("""{"title":"大学物理学习指南","publisher":"示例出版社"}""")))
        }, courses = listOf(
            course, course.copy(title = " 大学物理 ", date = day.plusWeeks(1)),
            course.copy(title = "离散数学"), course.copy(title = "   ")
        ))
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
        ui.onNodeWithText("按课名找书 · 2 门").assertIsDisplayed()
        ui.onAllNodesWithText("大学物理").assertCountEquals(1)
        ui.onNodeWithText("个人日程").assertDoesNotExist()
        ui.onNodeWithText("离散数学").assertHasClickAction()
        ui.onNodeWithText("按书名检索").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("尚未提交的书名")
        ui.onNodeWithText("大学物理").assertIsDisplayed()
        ui.onNodeWithContentDescription("收起搜索").performClick()
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
        ui.runOnIdle { assertTrue(queries.isEmpty()) }
        ui.onNodeWithText("大学物理").performClick()
        ui.onNodeWithText("大学物理学习指南").assertIsDisplayed()
        ui.onNodeWithText("不代表老师指定的教材", substring = true).assertIsDisplayed()
        ui.onNodeWithContentDescription("返回教材检索").performClick()
        ui.onNodeWithText("按课名找书 · 2 门").assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf("大学物理"), queries) }
    }

    @Test fun bottomCourseRowWorksBothDirectlyAndWhileEnteringAnotherBookTitle() {
        val queries = mutableListOf<String>()
        val day = LocalDate.of(2026, 12, 30)
        show(CampusData { _, _, params ->
            queries += requireNotNull(params).getString("keyword")
            books(listOf(JSONObject("""{"title":"示例教材"}""")))
        }, courses = listOf(Course("课名甲", "", day, 1, 2), Course("课名乙", "", day, 3, 4)))
        ui.onNodeWithText("课名乙").performTouchInput { click() }
        ui.onNodeWithText("示例教材").assertIsDisplayed()
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
        ui.onNodeWithText("重新选书").performClick()
        ui.onNodeWithText("按书名检索").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("尚未提交的书名")
        ui.onNodeWithText("课名乙").performTouchInput { click() }
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
        ui.onNodeWithText("示例教材").assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf("课名乙", "课名乙"), queries) }
    }

    @Test fun noScheduleOffersFilesAndManualSearchWithoutSendingPersonalEvents() {
        val routes = mutableListOf<String>()
        show(CampusData { _, _, _ -> throw AssertionError("no automatic search") }) { kind, params ->
            routes += kind
            assertEquals(0, params.length())
        }
        ui.onNodeWithText("个人日程").assertDoesNotExist()
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
        ui.onNodeWithText("按书名检索").assertHasClickAction()
        ui.onNodeWithText("查看课程文件").performClick()
        ui.runOnIdle { assertEquals(listOf("attachment"), routes) }
    }

    @Test fun publisherFilterAndRetryKeepLoadedBooksAndNewTitleStartsOnFirstPage() {
        val requests = mutableListOf<Pair<String, Int>>()
        show(CampusData { kind, _, raw ->
            assertEquals("textbooks", kind)
            val params = requireNotNull(raw)
            assertEquals(2, params.length())
            val keyword = params.getString("keyword")
            val page = params.getInt("page")
            requests += keyword to page
            when {
                keyword == "数学" -> books(emptyList())
                page == 1 -> fullPage()
                requests.size == 2 -> JSONObject("""{"status":"error","code":"Rejected"}""")
                else -> books(listOf(JSONObject("""{"bookName":"物理续册","author":"乙","publisher":"甲社"}""")))
            }
        })
        ui.onNodeWithText("按书名检索").performClick()
        ui.onNodeWithText("页码", substring = true).assertDoesNotExist()
        ui.onNodeWithText("搜索").assertIsNotEnabled()
        ui.runOnIdle { assertTrue(requests.isEmpty()) }
        ui.onNode(hasSetTextAction()).performTextInput(" 物理 ")
        ui.onNodeWithText("搜索").performClick()
        ui.onNodeWithText("甲社").performClick()
        ui.onNodeWithText("物理第1册").assertIsDisplayed()
        ui.onNodeWithText("物理第2册").assertDoesNotExist()
        ui.onNodeWithText("加载更多").performClick()
        ui.onNodeWithText("物理第1册").assertIsDisplayed()
        ui.onNodeWithText("重试").performClick()
        ui.onNodeWithText("物理续册").assertIsDisplayed()
        ui.onNodeWithText("加载更多").assertDoesNotExist()
        ui.onNodeWithContentDescription("按书名检索").performClick()
        ui.onNode(hasSetTextAction()).performTextReplacement("数学")
        ui.onNodeWithText("搜索").performClick()
        ui.onNodeWithText("没有找到匹配的教材", substring = true).assertIsDisplayed()
        ui.onNodeWithText("物理续册").assertDoesNotExist()
        ui.onNodeWithText("重新选书").performClick()
        ui.onNodeWithText("按书名检索").assertIsDisplayed()
        ui.runOnIdle {
            assertEquals(listOf("物理" to 1, "物理" to 2, "物理" to 2, "数学" to 1), requests)
        }
    }

    @Test fun detailsShowOnlyProvidedBookFields() {
        show(CampusData { kind, _, _ ->
            assertEquals("textbooks", kind)
            books(listOf(JSONObject("""{"name":"离散数学","author":"示例作者","isbn":"DEMO-ISBN"}""")))
        })
        ui.onNodeWithText("按书名检索").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("离散")
        ui.onNode(hasSetTextAction()).performImeAction()
        ui.onNodeWithText("离散数学").performClick()
        ui.onNodeWithText("ISBN　DEMO-ISBN").assertIsDisplayed()
        ui.onNodeWithText("出版社", substring = true).assertDoesNotExist()
    }

    @Test fun noEmptyDepartmentSheetWhenPhoneIsMissing() {
        show(CampusData { kind, _, _ ->
            assertEquals("departments", kind)
            JSONObject("""{"status":"ok","data":[{"name":"甲系","phone":null},{"name":"乙系","phone":"000"}]}""")
        }, kind = "departments")
        ui.onNodeWithText("暂未提供电话").assertIsDisplayed()
        ui.onNode(hasText("甲系") and hasClickAction()).assertDoesNotExist()
        ui.onNodeWithText("乙系").assertHasClickAction()
    }

    @Test fun textbookPagingHonorsLibraryLimitsAndMalformedDataIsNotAnEmptyResult() {
        assertTrue(resourceBatch("textbooks", fullPage(), 199).more)
        assertFalse(resourceBatch("textbooks", fullPage(), 200).more)
        assertFalse(resourceBatch("textbooks", books(emptyList()), 1).more)
        assertTrue(runCatching { resourceBatch("textbooks", JSONObject(), 1) }.isFailure)
        assertTrue(runCatching { resourceBatch("textbooks", books(listOf(JSONObject())), 1) }.isFailure)
    }
}
