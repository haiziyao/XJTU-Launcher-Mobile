package cn.xjtu.launcher

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.diagnostics.Diagnostics
import cn.xjtu.launcher.diagnostics.Fault
import cn.xjtu.launcher.diagnostics.Incident
import cn.xjtu.launcher.feature.community.Community
import cn.xjtu.launcher.feature.community.CommunityFeed
import cn.xjtu.launcher.feature.community.FeedSource
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h900dp-mdpi")
class CommunityFeedUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun cachedFailureIsReportedOnceAndRetryOnlyReadsAffectedSection() {
        val visible = mutableStateOf(true)
        val reports = mutableListOf<Incident>()
        val calls = mutableListOf<String>()
        val feed = CommunityFeed(7L, { 0L }) { input ->
            val site = input.getString("site")
            calls.add(site)
            if (site == "chat") {
                JSONObject("""{"status":"ok","items":[
                    {"id":"lobby","title":"大厅","text":"正常消息"},
                    {"id":"life","title":"生活","available":${input.getBoolean("refresh")},"text":"恢复消息"}
                ]}""")
            } else JSONObject("""{"status":"ok","items":[{"id":"1","title":"可读文章"}]}""")
        }
        val old = Diagnostics.sink
        try {
            Diagnostics.sink = { reports.add(it) }
            ui.setContent { LauncherTheme { if (visible.value) Community(feed, "") } }
            ui.onNodeWithText("正常消息").assertIsDisplayed()
            ui.onNodeWithText("可读文章").assertExists()
            ui.onNodeWithText("仍显示上次内容", substring = true).assertDoesNotExist()
            ui.onNodeWithText("1 个频道未更新", substring = true).assertIsDisplayed()
            ui.onNodeWithText("恢复消息").assertDoesNotExist()
            ui.onNodeWithText("本次等待", substring = true).assertDoesNotExist()
            ui.onNodeWithText("诊断").performClick()
            ui.onNodeWithText("聊天 · 部分频道读取失败", substring = true).assertIsDisplayed()
            ui.onNodeWithText("未沿用旧摘要", substring = true).assertIsDisplayed()
            ui.onNodeWithText("收起").performClick()
            ui.onNodeWithText("本次等待", substring = true).assertDoesNotExist()
            ui.runOnIdle { visible.value = false }
            ui.onNodeWithText("正常消息").assertDoesNotExist()
            ui.runOnIdle { visible.value = true }
            ui.onNodeWithText("S01", substring = true).assertIsDisplayed()
            ui.onNodeWithText("诊断").performClick()
            ui.onNodeWithText("命中本地缓存", substring = true).assertIsDisplayed()
            ui.runOnIdle {
                assertEquals(FeedSource.Cache, feed.chat.timing?.source)
                assertEquals(listOf(Incident(Fault.Feed, null, null)), reports)
            }
            ui.onNodeWithText("S01", substring = true).performClick()
            ui.onNodeWithText("恢复消息").assertIsDisplayed()
            ui.onNodeWithText("S01", substring = true).assertDoesNotExist()
            ui.onNodeWithText("诊断").assertDoesNotExist()
            ui.onNodeWithText("命中本地缓存", substring = true).assertDoesNotExist()
            ui.runOnIdle {
                assertEquals(2, calls.count { it == "chat" })
                assertEquals(1, calls.count { it == "openlife" })
                assertEquals(1, reports.size)
            }
        } finally {
            Diagnostics.sink = old
        }
    }
}
