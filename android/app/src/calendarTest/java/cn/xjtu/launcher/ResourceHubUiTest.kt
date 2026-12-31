package cn.xjtu.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.campus.*
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h820dp-mdpi")
class ResourceHubUiTest {
    @get:Rule val ui = createComposeRule()

    private fun show(kind: String, data: CampusData) {
        val target = Destination(Operation(JSONObject("""{"kind":"$kind","title":"资源","fields":[],"group":"生活","section":"查询"}""")))
        ui.setContent { LauncherTheme { OperationPage(target, data, Color.Black, {}, { _,_ -> error("unexpected navigation") }) } }
    }

    @Test fun emptyDirectoryBeforeSearchingIsNotAKeywordMiss() {
        show("teachers", CampusData { kind, _, _ ->
            when (kind) {
                "departments" -> JSONObject("""{"status":"ok","data":[]}""")
                "teachers" -> JSONObject("""{"status":"ok","data":{"teacherData":[],"totalnum":"0"}}""")
                else -> error(kind)
            }
        })
        ui.onNodeWithText("暂无院系与部门电话，可以按姓名找老师。").assertIsDisplayed()
        ui.onNodeWithText("没有匹配结果，请换个关键词").assertDoesNotExist()
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
        ui.onNodeWithText("找老师").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("示例")
        ui.onNodeWithText("搜索").performClick()
        ui.onNodeWithText("没有匹配结果，请换个关键词").assertIsDisplayed()
    }

    @Test fun folderClickPassesItsIdAndReturnsWithoutRereadingParent() {
        val reads = mutableListOf<Long>()
        show("drive", CampusData { kind, _, params ->
            if (kind == "driveUsage") JSONObject("""{"status":"ok","data":{"bytes":1024}}""") else {
                val folder = requireNotNull(params).optLong("folder")
                reads += folder
                if (folder == 0L) JSONObject("""{"status":"ok","data":{"items":[{"name":"实验资料","is_folder":true,"id":8}]}}""")
                else JSONObject("""{"status":"ok","data":{"items":[{"name":"实验讲义.pdf","id":11,"size":100}]}}""")
            }
        })
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
        ui.onNodeWithContentDescription("搜索文件").assertIsDisplayed()
        ui.onNodeWithText("实验资料").performClick()
        ui.onNodeWithText("实验讲义.pdf").assertIsDisplayed()
        ui.onNodeWithContentDescription("上一级").performClick()
        ui.onNodeWithText("实验资料").assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf(0L, 8L), reads) }
    }

    @Test fun closingSearchAndReturningFromFilteredSubfolderRestoreBothListsWithoutNewReads() {
        val reads = mutableListOf<Pair<Long, String>>()
        var usageReads = 0
        show("drive", CampusData { kind, _, raw ->
            if (kind == "driveUsage") {
                usageReads++
                JSONObject("""{"status":"ok","data":{"bytes":2048}}""")
            } else {
                val params = requireNotNull(raw)
                val folder = params.optLong("folder")
                val keyword = params.optString("keyword")
                reads += folder to keyword
                when {
                    folder == 8L -> JSONObject("""{"status":"ok","data":{"items":[{"name":"课程讲义.pdf","size":100}]}}""")
                    keyword == "实验" -> JSONObject("""{"status":"ok","data":{"items":[{"name":"实验资料","is_folder":true,"id":8}]}}""")
                    else -> JSONObject("""{"status":"ok","data":{"items":[{"name":"全部资料","is_folder":true,"id":9}]}}""")
                }
            }
        })
        ui.onNodeWithText("全部资料").assertIsDisplayed()
        ui.onNodeWithContentDescription("搜索文件").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("实验")
        ui.onNodeWithContentDescription("收起搜索").performClick()
        ui.onNodeWithText("全部资料").assertIsDisplayed()
        ui.onNodeWithContentDescription("搜索文件").performClick()
        ui.onNode(hasSetTextAction()).assertTextEquals("实验")
        ui.onNodeWithText("搜索").performClick()
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
        ui.onNodeWithText("实验资料").performClick()
        ui.onNodeWithText("课程讲义.pdf").assertIsDisplayed()
        ui.onNodeWithContentDescription("上一级").performClick()
        ui.onNodeWithText("实验资料").assertIsDisplayed()
        ui.onNodeWithText("清除搜索").performClick()
        ui.onNodeWithText("全部资料").assertIsDisplayed()
        ui.runOnIdle {
            assertEquals(listOf(0L to "", 0L to "实验", 8L to ""), reads)
            assertEquals(1, usageReads)
        }
    }

    @Test fun searchTeacherAndFilterDepartmentsWithoutSendingBlankQuery() {
        val reads = mutableListOf<String>()
        show("teachers", CampusData { kind, _, params ->
            reads += kind
            if (kind == "departments") JSONObject("""{"status":"ok","data":[{"name":"示例院系","phone":"000"}]}""")
            else {
                assertEquals("示例教师", requireNotNull(params).getString("keyword"))
                JSONObject("""{"status":"ok","data":{"totalnum":"1","teacherData":[{"name":"示例教师","department":"示例学院","professionalTitle":"讲师"}]}}""")
            }
        })
        ui.onNodeWithText("示例院系").assertIsDisplayed()
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
        ui.onNodeWithContentDescription("搜索教师").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("示例教师")
        ui.onNodeWithText("搜索").performClick()
        ui.onNodeWithText("示例学院 · 讲师").assertIsDisplayed()
        ui.onNodeWithText("院系与部门").performClick()
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
        ui.onNodeWithContentDescription("搜索院系或电话").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("000")
        ui.onNodeWithText("示例院系").assertIsDisplayed()
        ui.onNodeWithContentDescription("收起搜索").performClick()
        ui.onNodeWithText("找老师").performClick()
        ui.onNodeWithText("示例学院 · 讲师").assertIsDisplayed()
        ui.onNodeWithText("院系与部门").performClick()
        ui.onNodeWithText("“000” · 1 项").assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf("departments", "teachers"), reads) }
    }

    @Test fun returningToFailedTeacherSearchWaitsForExplicitRetry() {
        var attempts = 0
        show("departments", CampusData { kind, _, params ->
            if (kind == "departments") JSONObject("""{"status":"ok","data":[]}""")
            else {
                assertEquals("teachers", kind)
                assertEquals("示例", requireNotNull(params).getString("keyword"))
                attempts++
                if (attempts == 1) JSONObject("""{"status":"error","code":"Rejected"}""")
                else JSONObject("""{"status":"ok","data":{"teacherData":[{"name":"示例教师","phone":"000"}]}}""")
            }
        })
        ui.onNodeWithText("找老师").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("示例")
        ui.onNodeWithText("搜索").performClick()
        ui.onNodeWithText("重试").assertIsDisplayed()
        ui.onNodeWithText("院系与部门").performClick()
        ui.onNodeWithText("找老师").performClick()
        ui.runOnIdle { assertEquals(1, attempts) }
        ui.onNodeWithText("重试").performClick()
        ui.onNodeWithText("示例教师").assertIsDisplayed()
        ui.runOnIdle { assertEquals(2, attempts) }
    }
}
