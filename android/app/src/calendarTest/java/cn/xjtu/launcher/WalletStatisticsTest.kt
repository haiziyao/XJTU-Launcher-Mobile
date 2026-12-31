package cn.xjtu.launcher

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.feature.campus.Wallet
import cn.xjtu.launcher.feature.campus.walletTotals
import java.math.BigDecimal
import kotlinx.coroutines.Dispatchers
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
// Hit-testing the last grouped row requires its asymmetrically rounded clipping path.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-mdpi")
class WalletStatisticsTest {
    @get:Rule val ui = createComposeRule()

    private val today = campusToday()
    private val transactions = """[
        {"time":"$today 12:18:45","merchant":"示例食堂","kind":"二维码支付","cents":-1460},
        {"time":"$today 11:00:00","merchant":"示例超市","kind":"消费","cents":-155},
        {"time":"$today 09:10:00","merchant":"示例退款","kind":"退款","cents":201,"income":true},
        {"time":"$today 08:00:00","merchant":"自助充值","kind":"充值","cents":5000,"income":true}
    ]"""

    private fun launch(cache: WalletCache? = null, balance: Long? = 6280L) {
        val tools = CampusTools({ 0L }, {}, { today }, cache) { kind, _, _ ->
            when (kind) {
                "wallet" -> JSONObject("""{"status":"ok","data":{"balance":$balance,
                    "today":1615,"spent":1615,"transactions":$transactions}}""")
                "balance" -> JSONObject("""{"status":"ok","data":{"cents":6280}}""")
                else -> JSONObject("""{"status":"error","code":"Network"}""")
            }
        }
        ui.setContent { LauncherTheme { Column { Wallet(tools, 0, LocalLook.current.inkColor) } } }
        waitFor("总支出 · 2 笔")
    }

    private fun waitFor(text: String) {
        ui.waitUntil(5000) { ui.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun signedCentsPreserveDuplicatesAndExcludeUnconfirmedAmounts() {
        val rows = JSONArray(transactions)
        rows.put(rows.getJSONObject(1))
        rows.put(JSONObject("""{"time":"$today 12:00","kind":"收支未知","cents":1800}"""))
        rows.put(JSONObject("""{"time":"待核实","kind":"消费","cents":-999}"""))
        val totals = walletTotals(walletRows(rows))
        assertEquals(BigDecimal("17.70"), totals.spent)
        assertEquals(BigDecimal("52.01"), totals.received)
        assertEquals(3, totals.payments)
        assertEquals(2, totals.credits)
        assertEquals(2, totals.uncertain)
    }

    @Test fun totalsAndTypeOrDayRowsOpenMatchingTransactions() {
        launch()
        ui.onNodeWithText("共 4 笔").assertIsDisplayed()
        ui.onNodeWithText("¥16.15").assertIsDisplayed()
        ui.onNodeWithText("总收入 · 2 笔").assertIsDisplayed()
        ui.onNodeWithText("¥52.01").assertIsDisplayed()
        ui.onNodeWithText("按类型").performClick()
        ui.onNodeWithText("交易类型").assertIsDisplayed()
        ui.onNodeWithText("二维码支付").performClick()
        ui.onNodeWithText("示例超市").assertDoesNotExist()
        ui.onNodeWithText("示例食堂").performClick()
        waitFor("$today 12:18:45 · 二维码支付")
        // The modal sheet owns a second window. Wait for its dismissal before accessing the table.
        ui.onNodeWithContentDescription("关闭").assertIsDisplayed().assertIsEnabled().performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithContentDescription("关闭").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText("全部流水").performClick()
        ui.onNodeWithText("示例超市").assertIsDisplayed()
        ui.onNodeWithText("按天").performClick()
        ui.onNodeWithText("日期").assertIsDisplayed()
        // The selected range can also be a single date on the first day of a month.
        ui.onNode(hasText(today.toString()) and hasText("4") and hasClickAction())
            .performScrollTo().assertIsDisplayed().performClick()
        // The drill-down replaces the table with a longer lazy list and resets its scroll position.
        ui.onNodeWithText("流水").assertIsSelected()
        ui.onNodeWithText("$today · 4 笔").assertExists().performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("示例食堂").assertIsDisplayed()
        ui.onNodeWithText("今日").performScrollTo().performClick()
        ui.onNodeWithText("今日").assertIsSelected()
        ui.onNodeWithText("自选").performClick()
        waitFor("自选日期")
        ui.onNodeWithText("开始日期").assertIsDisplayed()
        ui.onNodeWithText("结束日期").assertIsDisplayed()
    }

    @Test fun dailyRowAcceptsTouchWithoutOpeningTransactionDetailsFirst() {
        launch()
        ui.onNodeWithText("按天").performClick()
        ui.onNode(hasText(today.toString()) and hasText("4") and hasClickAction())
            .assertIsDisplayed().performClick()
        ui.onNodeWithText("流水").assertIsSelected()
        ui.onNodeWithText("$today · 4 笔").assertIsDisplayed()
        ui.onNodeWithText("示例食堂").assertIsDisplayed()
    }

    @Test fun completeLedgerRemainsCurrentWhenOnlyTheBalanceIsUnavailable() {
        launch(balance = null)
        ui.onNodeWithText("余额暂不可用，流水已更新。").assertIsDisplayed()
        ui.onNodeWithText("当前显示上次获取的记录", substring = true).assertDoesNotExist()
        ui.onNodeWithText("共 4 笔").assertIsDisplayed()
        ui.onNodeWithText("总收入 · 2 笔").assertIsDisplayed()
        ui.onNodeWithText("示例食堂").assertIsDisplayed()
    }

    @Test fun missingDaysNeverBecomeZeroOrFullMonthTotals() {
        val previous = today.withDayOfMonth(1).minusMonths(1)
        val stored = JSONObject("""{"days":[{"date":"$previous","checked":"$today","at":1,"rows":[
            {"time":"$previous 12:00","merchant":"上月餐厅","kind":"消费","cents":-830}]}]}""")
        launch(WalletCache(Dispatchers.Unconfined, { stored }, {}))
        ui.onNodeWithText("上月").performClick()
        waitFor("当前显示上次获取的记录")
        ui.onNodeWithText("已核实 1/${previous.lengthOfMonth()} 天", substring = true).assertIsDisplayed()
        ui.onNodeWithText("已知支出 · 1 笔").assertIsDisplayed()
        ui.onNodeWithText("总支出", substring = true).assertDoesNotExist()
        ui.onNodeWithText("上月餐厅").assertIsDisplayed()
        ui.onNodeWithText("示例食堂").assertDoesNotExist()
        ui.onNodeWithText("所选日期暂无流水").assertDoesNotExist()
        ui.onNodeWithText("重试").assertIsDisplayed()
    }
}
