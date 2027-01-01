package cn.xjtu.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.data.campusToday
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.diagnostics.Fault
import cn.xjtu.launcher.feature.campus.WalletHistoryPage
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-mdpi")
class WalletHistoryPageTest {
    @get:Rule val ui = createComposeRule()

    @Test fun confirmedEmptyHistorySurvivesBalanceNetworkError() {
        val data = CampusData { kind, _, _ ->
            when (kind) {
                "balance" -> JSONObject("""{"status":"error","code":"Network"}""")
                "transactions" -> JSONObject("""{"status":"ok","data":[]}""")
                "wallet" -> JSONObject("""{"status":"ok","data":{"balance":null,"transactions":[]}}""")
                else -> throw AssertionError("Unexpected operation $kind")
            }
        }
        ui.setContent { LauncherTheme { WalletHistoryPage(data, Color.Black, {}) } }
        ui.onNodeWithText("上月").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("所选日期暂无流水").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("上月").assertIsSelected()
        ui.onNodeWithText("共 0 笔").assertIsDisplayed()
        ui.onNodeWithText(Fault.Campus.message(), substring = true).assertIsDisplayed()
        ui.onNodeWithText("上次获取", substring = true).assertDoesNotExist()
        ui.onNodeWithText("重试").assertIsEnabled()
    }

    @Test fun historyStartsWithSevenDaysAndOpensFiltersWithoutTyping() {
        val today = campusToday()
        val start = today.minusDays(6)
        var next = ""
        var closed = false
        val sample = """[{"time":"$today 12:10","merchant":"示例餐厅","kind":"消费","cents":-123}]"""
        val data = CampusData { kind, _, params ->
            val result = when (kind) {
                "balance" -> """{"cents":6200}"""
                "transactions" -> {
                    assertEquals(start.toString(), requireNotNull(params).getString("from"))
                    assertEquals(today.toString(), params.getString("to"))
                    sample
                }
                "wallet" -> {
                    // On the seventh day of the month the two ranges coincide.
                    assertEquals(7, today.dayOfMonth)
                    """{"balance":6200,"transactions":$sample}"""
                }
                else -> throw AssertionError("Unexpected operation $kind")
            }
            JSONObject("""{"status":"ok","data":$result}""")
        }
        ui.setContent {
            LauncherTheme {
                WalletHistoryPage(data, Color.Black, { closed = true }) { kind, _ -> next = kind }
            }
        }
        ui.waitUntil(5000) { ui.onAllNodesWithText("示例餐厅").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("历史消费流水").assertIsDisplayed()
        ui.onNodeWithText("近7天").assertIsSelected()
        ui.onNodeWithText("$start 至 $today").assertIsDisplayed()
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
        ui.onNodeWithText("按类型").performClick()
        ui.onNodeWithText("消费").performClick()
        ui.onNodeWithText("消费 · 1 笔").assertIsDisplayed()
        ui.onNodeWithContentDescription("加餐券").performClick()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.runOnIdle {
            assertEquals("coupons", next)
            assertTrue(closed)
        }
        ui.onNodeWithText("自选").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("自选日期").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("开始日期").assertIsDisplayed()
        ui.onNodeWithText("结束日期").assertIsDisplayed()
        ui.onNodeWithText("查看账单").assertIsEnabled()
    }
}
