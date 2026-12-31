package cn.xjtu.launcher

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.CampusTools
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.campus.SeatLookup
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-mdpi")
class SeatListRefreshUiTest {
    @get:Rule val ui = createComposeRule()

    private fun show(tools: CampusTools) {
        val reload = mutableIntStateOf(0)
        ui.setContent {
            LauncherTheme {
                SeatLookup(tools, reload.intValue, Color.Black, {}, "返回校园", installed = false) {
                    reload.intValue++
                }
            }
        }
    }

    private fun expect(text: String) {
        ui.waitUntil(5000) { ui.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(text, substring = true).assertIsDisplayed()
    }

    @Test fun manualRefreshKeepsCampusFloorAndAreaAndBypassesBothCaches() {
        val floors = mutableListOf<String>()
        val seats = mutableListOf<String>()
        val refresh = CompletableDeferred<Unit>()
        // The clock never advances. A refresh must still query the selected area again.
        // Parse the tiny fixtures on the Compose test thread. The deferred response
        // below controls exactly when the in-flight refresh can complete.
        val tools = CampusTools({ 0L }, {}, parser = Dispatchers.Unconfined) { kind, _, params ->
            val data = when (kind) {
                "libraryBooking" -> {
                    assertEquals("current", params.getString("action"))
                    """{"ticket":null}"""
                }
                "areas" -> {
                    floors += params.getString("floor")
                    """[{"id":"A","name":"东区"},{"id":"B","name":"西区"}]"""
                }
                "seats" -> {
                    val place = params.getString("floor") + "-" + params.getString("area")
                    seats += place
                    if (seats.count { it == place } > 1) refresh.await()
                    """["$place-${seats.size}"]"""
                }
                else -> throw AssertionError(kind)
            }
            JSONObject("""{"status":"ok","data":$data}""")
        }
        show(tools)
        expect("xingqing2floor-A-1")
        ui.onNodeWithText("创新港").performClick()
        expect("inno1floor-A-2")
        ui.onNodeWithText("2 层").performClick()
        expect("inno2floor-A-3")
        ui.onNodeWithText("西区").performClick()
        expect("inno2floor-B-4")
        ui.onNodeWithContentDescription("刷新图书馆").performClick()
        ui.waitUntil(5000) { seats.size == 5 }
        ui.onNodeWithText("inno2floor-B-4").assertDoesNotExist()
        ui.runOnIdle { refresh.complete(Unit) }
        expect("inno2floor-B-5")
        ui.runOnIdle {
            assertEquals(listOf("xingqing2floor", "inno1floor", "inno2floor", "inno2floor"), floors)
            assertEquals(listOf("inno2floor-B", "inno2floor-B"), seats.takeLast(2))
        }
    }

    @Test fun failedSeatReadOffersRetryWithTheLibraryCode() {
        var reads = 0
        val tools = CampusTools({ 0L }, {}, parser = Dispatchers.Unconfined) { kind, _, _ ->
            when (kind) {
                "libraryBooking" -> JSONObject("""{"status":"ok","data":{"ticket":null}}""")
                "areas" -> JSONObject("""{"status":"ok","data":[{"id":"A","name":"东区"}]}""")
                "seats" -> if (++reads == 1) JSONObject("""{"status":"error","code":"Network"}""")
                    else JSONObject("""{"status":"ok","data":["A007"]}""")
                else -> throw AssertionError(kind)
            }
        }
        show(tools)
        expect("（L04）")
        ui.onNodeWithText("暂无空座编号").assertDoesNotExist()
        ui.onNodeWithText("重试").performClick()
        expect("A007")
        ui.onNodeWithText("（L04）", substring = true).assertDoesNotExist()
        ui.runOnIdle { assertEquals(2, reads) }
    }
}
