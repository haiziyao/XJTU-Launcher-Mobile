package cn.xjtu.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.diagnostics.Diagnostics
import cn.xjtu.launcher.diagnostics.Incident
import cn.xjtu.launcher.feature.campus.Destination
import cn.xjtu.launcher.feature.campus.Operation
import cn.xjtu.launcher.feature.campus.OperationPage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp-mdpi")
class EnrollmentDiagnosisUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun detailsAreLocalCollapsedAndBoundToTheFailedAttempt() {
        val target = Destination(Operation(JSONObject(
            """{"kind":"enrollment","title":"学籍信息","group":"教务","section":"个人资料","fields":[]}"""
        )))
        var clock = 0L
        var calls = 0
        val data = CampusData({ clock }) { _, _, _ ->
            clock += 180
            when (++calls) {
                1 -> JSONObject("""{"status":"error","code":"Http","httpStatus":503,"detail":"sentinel",
                    "enrollmentDiagnostics":{"stage":"read","coreMs":159,"challengeMs":16,"totalMs":175}}""")
                2 -> JSONObject("""{"status":"error","code":"Unexpected","detail":"sentinel",
                    "enrollmentDiagnostics":{"stage":"sentinel"}}""")
                3 -> error("sentinel")
                else -> JSONObject("""{"status":"error","code":"Parse","enrollmentDiagnostics":{"stage":"parse"}}""")
            }
        }
        val events = mutableListOf<Incident>()
        val original = Diagnostics.sink
        Diagnostics.sink = { events.add(it) }
        try {
            ui.setContent { LauncherTheme { OperationPage(target, data, Color.Black, {}, { _, _ -> }) } }
            val toggle = ui.onNodeWithText("查看本次诊断")
            val error = ui.onNodeWithText("（C01）", substring = true)
            val status = ui.onNodeWithText("读取学籍信息时出错 · HTTP 503")
            error.assertIsDisplayed()
            status.assertDoesNotExist()
            toggle.performClick()
            status.assertIsDisplayed()
            ui.onNodeWithText("180 毫秒").assertIsDisplayed()
            ui.onNodeWithText("159 毫秒").assertIsDisplayed()
            ui.onNodeWithText("16 毫秒").assertIsDisplayed()
            ui.onNodeWithText("sentinel", substring = true).assertDoesNotExist()
            ui.onNodeWithText("收起本次诊断").performClick()
            toggle.performClick()
            ui.runOnIdle {
                assertEquals(1, calls)
                assertEquals(listOf("C01"), events.map { it.fault.id })
            }
            ui.onNodeWithText("重试").performClick()
            status.assertDoesNotExist()
            toggle.performClick()
            ui.onNodeWithText("暂时无法确定出错环节").assertIsDisplayed()
            ui.onNodeWithText("159 毫秒").assertDoesNotExist()
            ui.onNodeWithText("sentinel", substring = true).assertDoesNotExist()
            // The exception produces C01 without a fresh sample. Never reuse the previous one.
            ui.onNodeWithText("重试").performClick()
            error.assertIsDisplayed()
            toggle.assertDoesNotExist()
            ui.onNodeWithText("收起本次诊断").assertDoesNotExist()
            ui.onNodeWithText("重试").performClick()
            ui.onNodeWithText("（C02）", substring = true).assertIsDisplayed()
            toggle.assertDoesNotExist()
        } finally {
            Diagnostics.sink = original
        }
    }
}
