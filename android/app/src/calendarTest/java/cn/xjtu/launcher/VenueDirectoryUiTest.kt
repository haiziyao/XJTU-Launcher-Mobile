package cn.xjtu.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.campus.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h780dp-mdpi")
class VenueDirectoryUiTest {
    @get:Rule val ui = createComposeRule()

    private fun project(id: Int, area: String) = JSONObject()
        .put("id", id).put("area", area).put("name", "羽毛球").put("address", "$area · 示例馆$id")

    @Test fun newPagesKeepTheSelectedAreaAndUseTheRowInsteadOfTheSportName() {
        val target = Destination(Operation(JSONObject("""{"kind":"venueAvailability","title":"场馆余量",
            "group":"体育","section":"场馆","fields":[{"key":"project","numeric":true,"label":"项目","initial":""}]}""")))
        val reads = mutableListOf<Int>()
        val data = CampusData { kind, _, params ->
            assertEquals("venueProjects", kind)
            val page = requireNotNull(params).getInt("page")
            reads += page
            val rows = when (page) {
                1 -> (1..8).map { project(it, if (it == 1) "创新港" else "兴庆校区") }
                2 -> listOf(project(1, "创新港"), project(9, "创新港"))
                else -> throw AssertionError(page)
            }
            if (reads.size == 2) JSONObject("""{"status":"error","code":"Network"}""")
            else JSONObject().put("status", "ok").put("data", JSONArray(rows))
        }
        var destination: JSONObject? = null
        ui.setContent {
            LauncherTheme {
                OperationPage(target, data, Color.Black, {}) { service, params ->
                    assertEquals("venueAvailability", service)
                    destination = params
                }
            }
        }
        ui.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        ui.onNode(hasText("创新港") and hasClickAction()).performClick()
        ui.onNodeWithText("兴庆校区 · 示例馆2").assertDoesNotExist()
        ui.onNodeWithText("加载更多项目", substring = true).performScrollTo().performClick()
        ui.onNodeWithText("创新港 · 示例馆1").assertExists()
        ui.onNodeWithText("重试").performScrollTo().performClick()
        ui.onAllNodesWithText("创新港 · 示例馆1").assertCountEquals(1)
        ui.onNodeWithText("创新港 · 示例馆9").performScrollTo().assertIsDisplayed()
            .assertHasClickAction().performSemanticsAction(SemanticsActions.OnClick)
        ui.runOnIdle {
            assertEquals(listOf(1, 2, 2), reads)
            assertEquals(9, requireNotNull(destination).getInt("project"))
            assertFalse(requireNotNull(destination).has("stock"))
        }
    }

    @Test fun repeatedFinalPageTerminatesAndAbsentAddressRemainsBrowsable() {
        val rows = (1..8).map { project(it, "") }
        val list = VenueList().append(1, rows)
        assertTrue(list.more)
        val final = list.append(2, rows)
        assertFalse(final.more)
        assertEquals(8, final.projects.size)
        val noAddress = VenueList().append(1, listOf(JSONObject("""{"name":"游泳","id":33}""")))
        assertEquals("游泳", noAddress.projects.single().caption)
    }
}
