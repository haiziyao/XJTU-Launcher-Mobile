package cn.xjtu.launcher

import android.app.Application
import android.content.Intent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.feature.campus.CampusTool
import cn.xjtu.launcher.feature.campus.Service
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h750dp-mdpi")
class NoticeReaderUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun articleIsReadInPlaceAndOnlyAnExplicitTapOpensTheOriginal() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val app = shadowOf(application)
        fun browserIntent() = generateSequence { app.nextStartedActivity }.firstOrNull { it.action == Intent.ACTION_VIEW }
        val url = "https://dean.xjtu.edu.cn/info/1000/2000.htm"
        var reads = 0
        val data = CampusData { kind, _, params ->
            check(kind == "notices" && requireNotNull(params).getString("channel") == "dean")
            when (params?.optString("url")) {
                url -> {
                    reads++
                    JSONObject("""{"status":"ok","data":{"text":"公告正文示例","date":"2026-03-01","extras":true}}""")
                }
                else -> JSONObject("""{"status":"ok","data":[{"title":"公告标题示例","url":"$url"}]}""")
            }
        }
        ui.setContent { LauncherTheme { CampusTool(Service.Notices, Color.Black, data.tools, "返回校园") {} } }
        fun wait(text: String) = ui.waitUntil(5000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        wait("公告标题示例")
        assertEquals(0, reads)
        ui.onNodeWithText("公告标题示例").performClick()
        wait("公告正文示例")
        ui.onNodeWithText("公告正文示例").assertIsDisplayed()
        ui.onNodeWithText("教务处 · 2026-03-01").assertExists()
        assertEquals(1, reads)
        assertNull(browserIntent())
        ui.onNodeWithText("在浏览器查看原文").assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForIdle()
        assertEquals(url, browserIntent()?.dataString)
    }

    @Test fun longArticleKeepsOriginalAndAttachmentHintVisibleAndBadLinksAreInactive() {
        val url = "https://dean.xjtu.edu.cn/info/1000/2000.htm"
        val article = (1..48).joinToString("\n") { "第 $it 段公告正文" }
        val data = CampusData { _, _, params ->
            if (params?.has("url") == true) {
                check(params.getString("url") == url)
                JSONObject("""{"status":"ok","data":{"text":${JSONObject.quote(article)},"date":"","extras":true}}""")
            } else {
                JSONObject("""{"status":"ok","data":[{"title":"失效公告","url":""},{"title":"长公告","url":"$url"}]}""")
            }
        }
        ui.setContent { LauncherTheme { CampusTool(Service.Notices, Color.Black, data.tools, "返回校园") {} } }
        ui.waitUntil(5000) { ui.onAllNodesWithText("长公告").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("校园公告").assertIsDisplayed()
        ui.onNodeWithText("失效公告").assertIsDisplayed()
        ui.onNode(hasText("失效公告") and hasClickAction()).assertDoesNotExist()
        ui.onNodeWithText("原文暂不可用").assertIsDisplayed()
        ui.onNodeWithText("长公告").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText(article).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("在浏览器查看原文").assertIsDisplayed().assertHasClickAction()
        ui.onNodeWithText("图片、附件或链接请在原文中查看。").assertIsDisplayed()
    }
}
