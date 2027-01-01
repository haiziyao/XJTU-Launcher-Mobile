package cn.xjtu.launcher

import cn.xjtu.launcher.feature.community.FeedIssue
import cn.xjtu.launcher.feature.community.FeedSection
import cn.xjtu.launcher.feature.community.readFeedSummary
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CommunityRecoveryTest {
    @Test fun nonInteractiveReadCancelsOnlyItsPromptAndDoesNotReportVerification() = runBlocking {
        val calls = mutableListOf<String>()
        var challenge = false
        val section = FeedSection("chat", 7L, { 0L }) { input ->
            readFeedSummary(input) { request ->
                calls += request.getString("op")
                when {
                    request.getString("op") == "cancel" -> {
                        assertEquals(82L, request.getLong("id"))
                        assertEquals(2, request.length())
                        JSONObject("""{"status":"ok"}""")
                    }
                    challenge -> JSONObject("""{"status":"challenge","id":82,"kind":"sms","hint":"private"}""")
                    else -> JSONObject("""{"status":"ok","items":[{"id":"life","title":"生活","text":"示例"}]}""")
                }
            }
        }
        section.update(false)
        assertEquals("示例", section.items.single().preview)
        challenge = true
        section.update(true)
        assertEquals(listOf("communityFeed", "communityFeed", "cancel"), calls)
        assertTrue(section.items.isEmpty())
        assertEquals(FeedIssue.Verification, section.lastRead.issue)
        assertFalse(section.claimFailure())
        assertFalse(section.lastRead.toString().contains("private"))
        challenge = false
        section.update(true)
        assertFalse(section.failed)
        assertEquals("示例", section.items.single().preview)
    }

    @Test fun explicitCoreFailureCannotResurrectPurgedOrRestrictedSummaries() = runBlocking {
        var reply = JSONObject("""{"status":"ok","items":[{"id":"life","title":"生活","text":"旧消息"}]}""")
        val section = FeedSection("chat", 7L, { 0L }) { reply }
        section.update(false)
        reply = JSONObject("""{"status":"ok","feedStage":"transport","items":[
            {"id":"life","title":"生活","restricted":true,"author":"旧作者","text":"旧消息"},
            {"id":"lobby","title":"大厅","text":"新消息"}
        ]}""")
        section.update(true)
        assertFalse(section.items.first().readable)
        assertTrue(section.items.first().author.isEmpty())
        assertEquals("新消息", section.items.last().preview)
        assertEquals(0, section.lastRead.retained)
        reply = JSONObject("""{"status":"error","code":"Unavailable","feedStage":"transport"}""")
        section.update(true)
        assertTrue(section.items.isEmpty())
        assertEquals(0, section.lastRead.retained)
        assertTrue(section.claimFailure())
        assertFalse(section.claimFailure())
    }

    @Test fun alternateRecoversOnNextVisitAfterThreeSecondsWithNoAutomaticRetry() = runBlocking {
        var now = 0L
        var calls = 0
        val section = FeedSection("openlife", 8L, { now }) {
            if (++calls == 1) JSONObject("""{"status":"ok","alternate":true,"items":[{"id":"6","title":"备用"}]}""")
            else JSONObject("""{"status":"ok","items":[{"id":"7","title":"正常"}]}""")
        }
        section.update(false)
        assertFalse(section.claimFailure())
        now = 2999L
        section.update(false)
        assertEquals(1, calls)
        now++
        section.update(false)
        assertEquals(2, calls)
        assertEquals("正常", section.items.single().title)
        assertFalse(section.lastRead.alternate)
    }
}
