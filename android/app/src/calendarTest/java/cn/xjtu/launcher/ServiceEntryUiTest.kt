package cn.xjtu.launcher

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.campus.*
import java.util.concurrent.ConcurrentLinkedQueue
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// Run separately with -PcalendarTest -PhostJni --tests '*ServiceEntryUiTest'.
// The native bridge supplies only local catalog metadata. School traffic is stubbed.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h700dp-mdpi")
class ServiceEntryUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun openingAServiceNeedsNoInternalKeyAndCannotStartAWrite() {
        assumeTrue(System.getProperty("hostJni") == "true")
        val raw = LiveBridge.request("""{"op":"campus","kind":"catalog"}""")
        val items = JSONObject(raw).getJSONArray("data").objects().map(::Operation)
        val menu = items.filterNot { it.kind == "notices" }
        val writes = items.filter { it.write }.map { it.kind }.toSet() + "campusAction"
        assertTrue(items.any { it.kind == "courses" } && "submitWork" in writes)
        assertEquals(items.size, items.distinctBy { it.kind }.size)
        val current = mutableStateOf<Destination?>(null)
        val unexpected = ConcurrentLinkedQueue<String>()
        ui.setContent {
            LauncherTheme {
                CompositionLocalProvider(LocalServiceMenu provides menu, LocalDensity provides Density(1f, 1.35f)) {
                    current.value?.let { target ->
                        key(target) {
                            val data = remember {
                                CampusData { kind, _, _ ->
                                    if (kind in writes) unexpected.add("${target.item.kind} → $kind")
                                    JSONObject("""{"status":"error","code":"Http","httpStatus":502}""")
                                }
                            }
                            if (target.item.kind == "notices") {
                                CampusTool(Service.Notices, Color.Black, data.tools, "返回校园") {}
                            } else {
                                OperationPage(target, data, Color.Black, {}) { kind, _ ->
                                    unexpected.add("${target.item.kind} opened $kind without a tap")
                                }
                            }
                        }
                    }
                }
            }
        }
        for (item in items) {
            ui.runOnIdle { current.value = Destination(item) }
            ui.waitForIdle()
            // A new leave request has user-authored dates, reason and contact data.
            // Its uploaded proof ID must never be an editable control.
            if (item.kind == "applyLeave") {
                assertFalse(item.userFields().any { it.getString("key") == "evidence" })
                ui.onNodeWithText("原因").assertExists()
            } else {
                assertTrue("Unexpected input on ${item.kind}",
                    ui.onAllNodes(hasSetTextAction(), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
            }
            assertTrue("No action on ${item.kind}", ui.onAllNodes(hasClickAction()).fetchSemanticsNodes().isNotEmpty())
            ui.runOnIdle { current.value = null }
        }
        ui.waitForIdle()
        assertTrue(unexpected.joinToString(), unexpected.isEmpty())
    }
}
