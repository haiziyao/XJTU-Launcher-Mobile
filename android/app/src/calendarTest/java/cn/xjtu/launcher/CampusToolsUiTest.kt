package cn.xjtu.launcher

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.campus.Campus
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp-mdpi")
class CampusToolsUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun openToolsAndChangeFilters() {
        val data = CampusData { kind, _, p ->
            val params = requireNotNull(p)
            val result = when (kind) {
                "roomOptions" -> """{"campuses":[{"id":"9","name":"创新港"},{"id":"1","name":"兴庆校区"}],"buildings":[{"id":"2","name":"东二"},{"id":"3","name":"主楼A"}]}"""
                "rooms" -> """[{"name":"教室${params.getInt("start")}-${params.getString("campus")}-${params.getString("building")}"}]"""
                "wallet" -> """{"balance":3712,"transactions":[],"spent":0,"today":0}"""
                "notices" -> """[{"title":"公告${params.getString("channel")}","url":"https://dean.xjtu.edu.cn/info/demo"}]"""
                "areas" -> """[{"id":"A","name":"一分区"}]"""
                "seats" -> """["A008"]"""
                else -> error(kind)
            }
            JSONObject("""{"status":"ok","data":$result}""")
        }
        ui.setContent { LauncherTheme { Campus(false, data) {} } }
        fun expect(name: String) {
            ui.waitUntil(5000) { ui.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText(name).assertIsDisplayed()
        }
        fun open(name: String) {
            ui.onNodeWithText(name).performScrollTo().performClick()
            ui.mainClock.advanceTimeBy(600)
        }
        fun back() {
            ui.onNodeWithContentDescription("返回校园").performClick()
            ui.mainClock.advanceTimeBy(600)
        }
        open("校园卡")
        expect("¥37.12")
        back()
        open("空闲教室")
        expect("教室1-1-3")
        ui.onNodeWithText("第 3–4 节").performClick()
        expect("教室3-1-3")
        ui.onNodeWithText("东二").performClick()
        expect("教室3-1-2")
        back()
        open("空闲教室")
        expect("教室1-1-2")
        back()
        open("图书馆")
        expect("我的预约")
        if (ui.onAllNodesWithText("座位列表").fetchSemanticsNodes().isNotEmpty()) {
            ui.onNodeWithText("座位列表").performClick()
        }
        expect("A008")
        back()
        open("校园公告")
        expect("公告dean")
        ui.onNodeWithText("学生处").performClick()
        expect("公告student")
    }
}
