package cn.xjtu.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.campus.Destination
import cn.xjtu.launcher.feature.campus.Operation
import cn.xjtu.launcher.feature.campus.OperationPage
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h720dp-mdpi")
class BusBookingsUiTest {
    @get:Rule val ui = createComposeRule()
    private val pages = mutableListOf<Int>()

    private fun show(reply: (Int) -> JSONObject) {
        val target = Destination(Operation(JSONObject("""{
            "kind":"busBookings","title":"乘车预约记录","section":"校车","group":"生活","fields":[]}""")))
        val data = CampusData { kind, _, params ->
            assertEquals("busBookings", kind)
            pages += requireNotNull(params).getInt("page")
            reply(pages.last())
        }
        ui.setContent { LauncherTheme { OperationPage(target, data, Color.Black, {}) { _, _ -> fail() } } }
    }

    private fun page(index: Int) = JSONObject("""{"status":"ok",
        "data":{"current":$index,"total":21,"records":[{"id":$index}]},
        "cards":[{"title":"预约 $index","text":"08:00","links":[]}]}""")

    @Test fun emptyFirstPageHasNeitherManualInputNorPagingControls() {
        show { JSONObject("""{"status":"ok","data":{"current":1,"total":0,"records":[]},"cards":[]}""") }
        ui.onNodeWithText("暂无待乘车预约").assertIsDisplayed()
        ui.onNodeWithText("上一页").assertDoesNotExist()
        ui.onNodeWithText("下一页").assertDoesNotExist()
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
    }

    @Test fun failedSecondPageKeepsFirstPageUntilAnExplicitRetrySucceeds() {
        show { n ->
            if (pages.size == 2) JSONObject("""{"status":"error","code":"Http","httpStatus":502}""")
            else page(n)
        }
        val first = ui.onNodeWithText("预约 1")
        val next = ui.onNodeWithText("下一页")
        assertTrue(first.fetchSemanticsNode().boundsInRoot.bottom < next.fetchSemanticsNode().boundsInRoot.top)
        next.performClick()
        first.assertIsDisplayed()
        ui.onNodeWithText("第 1 页").assertIsDisplayed()
        ui.onNodeWithText("重试第 2 页").performClick()
        ui.onNodeWithText("预约 2").assertIsDisplayed()
        first.assertDoesNotExist()
        next.assertIsNotEnabled()
        ui.onNodeWithText("上一页").performClick()
        first.assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf(1, 2, 2, 1), pages) }
    }

    @Test fun accessDenialRemovesOlderBookings() {
        show { n ->
            if (n == 1) page(n) else JSONObject("""{"status":"error","code":"Http","httpStatus":403}""")
        }
        ui.onNodeWithText("预约 1").assertIsDisplayed()
        ui.onNodeWithText("下一页").performClick()
        ui.onNodeWithText("预约 1").assertDoesNotExist()
        ui.onNodeWithText("服务权限", substring = true).assertIsDisplayed()
        ui.onNodeWithText("重试").assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf(1, 2), pages) }
    }
}
