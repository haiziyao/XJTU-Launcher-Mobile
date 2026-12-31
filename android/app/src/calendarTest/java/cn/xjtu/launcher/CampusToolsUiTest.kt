package cn.xjtu.launcher

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.campus.Campus
import cn.xjtu.launcher.feature.campus.Destination
import cn.xjtu.launcher.feature.campus.Operation
import cn.xjtu.launcher.feature.campus.OperationPage
import androidx.compose.ui.graphics.Color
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

    @Test fun ambiguousSubmissionCannotBeReplayed() {
        val calls = mutableListOf<String>()
        val data = CampusData { kind, interactive, params ->
            check(kind == "campusAction")
            val fields = requireNotNull(params)
            val action = fields.getString("action")
            calls.add(action)
            if (action == "prepare") {
                check(interactive && fields.getString("operation") == "runningExemption")
                check(fields.getJSONObject("fields").length() == 0)
                JSONObject("""{"status":"ok","data":{"token":7,"title":"申请校园跑免跑","preview":{"info":"本次免跑申请不指定学期"}},
                    "cards":[{"title":"","text":"说明  本次免跑申请不指定学期","links":[]}]}""")
            } else {
                check(!interactive && fields.getLong("token") == 7L && fields.getBoolean("confirmed"))
                JSONObject("""{"status":"error","code":"Network"}""")
            }
        }
        val target = Destination(Operation(JSONObject(
            """{"kind":"runningExemption","title":"申请校园跑免跑","group":"体育","section":"校园跑","fields":[],"write":true}"""
        )))
        ui.setContent { LauncherTheme { OperationPage(target, data, Color.Black, {}, { _, _ -> }) } }
        ui.onNodeWithText("核对免跑申请").performClick()
        ui.onNodeWithText("确认申请校园跑免跑").assertIsDisplayed()
        org.junit.Assert.assertEquals(listOf("prepare"), calls)
        ui.onNodeWithText("确认申请校园跑免跑").performClick()
        ui.onNodeWithText("结果尚未确认，请先查询业务记录，避免重复提交").assertIsDisplayed()
        ui.onNodeWithText("确认申请校园跑免跑").assertDoesNotExist()
        ui.onNodeWithText("核对免跑申请").assertDoesNotExist()
        org.junit.Assert.assertEquals(listOf("prepare", "confirm"), calls)
    }

    @Test fun classroomMapOpensWithTheSessionDirectory() {
        val assets = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().assets
        org.junit.Assume.assumeTrue(assets.list("room-plugin")?.contains("index.html") == true)
        val data = CampusData { kind, _, _ ->
            check(kind == "roomOptions")
            JSONObject("""{"status":"ok","data":{"campuses":[{"id":"x","name":"兴庆"}],
                "buildings":[{"id":"a","name":"主楼A","campus":"x"}]}}""")
        }
        val visible = androidx.compose.runtime.mutableStateOf(false)
        ui.setContent {
            androidx.compose.runtime.CompositionLocalProvider(cn.xjtu.launcher.feature.campus.LocalMapVisible provides visible) {
                LauncherTheme {
                    cn.xjtu.launcher.feature.campus.CampusTool(
                        cn.xjtu.launcher.feature.campus.Service.Rooms, Color.Black, data.tools, "返回校园") {}
                }
            }
        }
        ui.waitUntil(5000) { visible.value }
    }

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
        val mapVisible = androidx.compose.runtime.mutableStateOf(false)
        ui.setContent {
            androidx.compose.runtime.CompositionLocalProvider(cn.xjtu.launcher.feature.campus.LocalMapVisible provides mapVisible) {
                LauncherTheme { Campus(false, data) {} }
            }
        }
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
        open("校园公告")
        expect("公告dean")
        ui.onNodeWithText("学生处").performClick()
        expect("公告student")
        back()
        val assets = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().assets
        if (assets.list("room-plugin")?.contains("index.html") != true) {
            open("空闲教室")
            // Robolectric has no Android JNI library. Select explicitly instead of guessing a period.
            expect("第 1–2 节")
            ui.onNodeWithText("第 1–2 节").performClick()
            expect("教室1-1-3")
            ui.onNodeWithText("第 3–4 节").performClick()
            expect("教室3-1-3")
            ui.onNodeWithText("东二").performClick()
            expect("教室3-1-2")
            back()
            open("空闲教室")
            // Robolectric has no Android JNI library. Select explicitly instead of guessing a period.
            expect("第 1–2 节")
            ui.onNodeWithText("第 1–2 节").performClick()
            expect("教室1-1-2")
            back()
        }
        open("图书馆")
        // Robolectric exposes Compose semantics, but does not execute the map's JS.
        if (androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
                .assets.list("seat-plugin")?.contains("index.html") == true) {
            ui.runOnIdle { org.junit.Assert.assertTrue(mapVisible.value) }
        } else {
            expect("我的预约")
            expect("A008")
        }
    }
}
