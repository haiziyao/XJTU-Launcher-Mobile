package cn.xjtu.launcher

import cn.xjtu.launcher.feature.community.*
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CommunityFeedTest {
    private fun chat(lobby: String, life: String?) = JSONObject("""
        {"status":"ok","items":[
          {"id":"lobby","title":"综合大厅","text":"$lobby"},
          {"id":"life","title":"交大生活","available":${life != null},"text":"${life.orEmpty()}"}
        ]}
    """)

    @Test fun partialFailureKeepsOnlyTheMissingChannelAndAllowsEarlierRecovery() = runBlocking {
        var now = 0L
        var calls = 0
        val section = FeedSection("chat", 12L, { now }) { request ->
            assertEquals(12L, request.getLong("session"))
            assertEquals("chat", request.getString("site"))
            when (++calls) {
                1 -> chat("甲", "乙")
                2 -> chat("丙", null)
                else -> chat("丁", "戊")
            }
        }
        section.update(false)
        now = 14_999
        section.update(false)
        assertEquals(1, calls)
        now = 15_000
        section.update(false)
        assertTrue(section.failed)
        assertEquals(FeedIssue.Partial, section.lastRead.issue)
        assertEquals(1, section.lastRead.missing)
        assertEquals(1, section.lastRead.retained)
        assertTrue(section.claimFailure())
        assertEquals(listOf("丙", "乙"), section.items.map { it.preview })
        now = 17_999
        section.update(false)
        assertEquals(2, calls)
        assertEquals(FeedSource.Cache, section.timing?.source)
        assertFalse(section.claimFailure())
        now++
        section.update(false)
        assertFalse(section.failed)
        assertEquals(1, section.lastRead.failures)
        assertEquals(3, section.lastRead.calls)
        assertEquals(listOf("丁", "戊"), section.items.map { it.preview })

        val other = FeedSection("chat", 13L, { now }) { chat("己", null) }
        other.update(false)
        assertEquals("暂时无法读取", other.items.last().preview)
        assertFalse(other.items.last().readable)
        assertEquals(0, other.lastRead.retained)
    }

    @Test fun deniedChannelDoesNotRestoreOldMessagesOrDiscardFreshSiblings() = runBlocking {
        var reply = chat("大厅", "受限消息")
        val section = FeedSection("chat", 12L, { 0L }) { reply }
        section.update(false)
        reply = chat("新消息", null).put("feedStage", "access")
        reply.getJSONArray("items").getJSONObject(1).put("restricted", true)
        section.update(true)
        assertEquals(FeedIssue.Partial, section.lastRead.issue)
        assertEquals(0, section.lastRead.retained)
        assertEquals("新消息", section.items.first().preview)
        assertFalse(section.items.last().readable)
        assertTrue(section.items.none { it.preview == "受限消息" })
        reply = JSONObject("""{"status":"error","code":"Unavailable","feedStage":"access"}""")
        section.update(true)
        assertTrue(section.items.isEmpty())
    }

    @Test fun staleAndMissingRepliesBackOffWithoutBlockingManualRetry() = runBlocking {
        var now = 0L
        val requests = mutableListOf<Boolean>()
        val section = FeedSection("openlife", 1L, { now }) { request ->
            requests.add(request.getBoolean("refresh"))
            when (requests.size) {
                1 -> JSONObject("""{"status":"ok","items":[{"id":"1","title":"文章"}]}""")
                2 -> null
                3 -> JSONObject("""{"status":"ok","items":[],"stale":true}""")
                else -> JSONObject("""{"status":"ok","items":[]}""")
            }
        }
        section.update(false)
        section.update(true)
        assertTrue(section.failed)
        assertEquals(FeedIssue.Bridge, section.lastRead.issue)
        assertEquals(1, section.lastRead.retained)
        now = 2_999
        section.update(false)
        assertEquals(2, requests.size)
        now++
        section.update(false)
        assertEquals(3, requests.size)
        assertTrue(section.failed)
        assertEquals(FeedIssue.Stale, section.lastRead.issue)
        assertEquals(1, section.lastRead.retained)
        assertEquals("文章", section.items.single().title)
        section.update(false)
        section.update(true)
        assertEquals(listOf(false, true, false, true), requests)
        assertTrue(section.items.isEmpty())
        assertFalse(section.failed)
    }

    @Test fun slowChatDoesNotDelayReadingAndReentryTimesOnlyTheNewDraw() = runBlocking {
        var time = 50L
        val releaseChat = CompletableDeferred<Unit>()
        val articleReady = CompletableDeferred<Unit>()
        val feed = CommunityFeed(2L, { time }) { request ->
            if (request.getString("site") == "chat") {
                releaseChat.await()
                chat("甲", null)
            } else {
                time += 140
                articleReady.complete(Unit)
                JSONObject("""{"status":"ok","items":[{"id":"1","title":"测试文章"}]}""")
            }
        }
        val opening = launch { feed.refresh(entry = FeedEntry.Open) }
        articleReady.await()
        val fast = requireNotNull(feed.life.timing)
        assertTrue(feed.chat.busy)
        assertEquals(140L, fast.completedMs)
        time += 5
        fast.drawn(readable = true, settled = true)
        assertEquals(145L, fast.firstReadableDrawMs)
        time = 12_050
        releaseChat.complete(Unit)
        opening.join()
        val slow = requireNotNull(feed.chat.timing)
        assertEquals(12_000L, slow.completedMs)
        assertEquals(FeedSource.Bridge, slow.source)
        slow.drawn(readable = true, settled = true)
        fast.drawn(readable = true, settled = true)
        assertEquals(12_000L, slow.firstReadableDrawMs)
        assertEquals(145L, fast.settledDrawMs)
        feed.refresh(entry = FeedEntry.Return)
        val returned = requireNotNull(feed.chat.timing)
        assertEquals(FeedEntry.Return, returned.entry)
        assertEquals(FeedSource.Cache, returned.source)
        time += 7
        returned.drawn(readable = true, settled = true)
        assertEquals(7L, returned.firstReadableDrawMs)
        assertEquals(1, feed.chat.lastRead.calls)
        assertEquals(1, feed.life.lastRead.calls)
    }

    @Test fun sharedPreloadAndCachedRefreshUseDifferentTimers() = runBlocking {
        var time = 0L
        val release = CompletableDeferred<Unit>()
        val retry = CompletableDeferred<Unit>()
        val section = FeedSection("chat", 3L, { time }) { request ->
            if (request.getBoolean("refresh")) retry.await() else release.await()
            chat("甲", "乙")
        }
        val preload = launch(start = CoroutineStart.UNDISPATCHED) { section.update(false, FeedEntry.Preload) }
        assertNull(section.timing)
        time = 400
        val opening = launch(start = CoroutineStart.UNDISPATCHED) { section.update(false) }
        time = 500
        release.complete(Unit)
        joinAll(preload, opening)
        assertEquals(FeedSource.Shared, section.timing?.source)
        assertEquals(100L, section.timing?.completedMs)
        assertEquals(500L, section.lastRead.bridgeMs)
        val update = launch(start = CoroutineStart.UNDISPATCHED) { section.update(true) }
        val timing = requireNotNull(section.timing)
        time += 8
        timing.drawn(section.items.any { it.readable }, !section.busy)
        assertEquals(8L, timing.firstReadableDrawMs)
        assertNull(timing.settledDrawMs)
        time += 100
        retry.complete(Unit)
        update.join()
        time += 5
        timing.drawn(section.items.any { it.readable }, !section.busy)
        assertEquals(8L, timing.firstReadableDrawMs)
        assertEquals(108L, timing.completedMs)
        assertEquals(113L, timing.settledDrawMs)
    }

    @Test fun alternateIsDistinctFromStaleAccessDenialAndRecovery() = runBlocking {
        var response = JSONObject("""{"status":"ok","alternate":true,"feedStage":"timeout",
            "items":[{"id":"12","title":"备用推荐"}]}""")
        val section = FeedSection("openlife", 7L, { 0L }) { response }
        section.update(false)
        assertTrue(section.lastRead.alternate)
        assertEquals(FeedStage.Timeout, section.lastRead.stage)
        assertFalse(section.failed)
        assertFalse(section.claimFailure())
        response.put("stale", true).put("feedStage", "http").put("feedHttp", 503)
        section.update(true)
        assertEquals(FeedIssue.Stale, section.lastRead.issue)
        assertEquals(503, section.lastRead.http)
        assertEquals(1, section.lastRead.retained)
        response = JSONObject("""{"status":"error","code":"Unavailable","feedStage":"access"}""")
        section.update(true)
        assertTrue(section.items.isEmpty())
        assertEquals(FeedStage.Access, section.lastRead.stage)
        assertFalse(section.lastRead.alternate)
        response = JSONObject("""{"status":"ok","feedStage":"untrusted","feedHttp":800,
            "items":[{"id":"10","title":"目录已恢复"}]}""")
        section.update(true)
        assertFalse(section.failed)
        assertNull(section.lastRead.stage)
        assertNull(section.lastRead.http)
        assertEquals("目录已恢复", section.items.single().title)
    }

    @Test fun failuresAreClassifiedWithoutKeepingBridgeTextOrReportingExpiredSessions() = runBlocking {
        var reply = chat("上次内容", "乙")
        val section = FeedSection("chat", 3L, { 0L }) { reply }
        section.update(false)
        for ((code, issue) in listOf("Unavailable" to FeedIssue.Unavailable, "Rejected" to FeedIssue.Request,
            "arbitrary server text" to FeedIssue.Response, "Superseded" to FeedIssue.Session)) {
            reply = JSONObject().put("status", "error").put("code", code)
            section.update(true)
            assertEquals(issue, section.lastRead.issue)
            assertEquals(issue != FeedIssue.Session, section.claimFailure())
            assertFalse(section.claimFailure())
            assertFalse(section.lastRead.toString().contains("arbitrary server text"))
            assertFalse(section.lastRead.toString().contains("上次内容"))
        }
        assertTrue(section.items.isEmpty())
        reply = JSONObject("""{"status":"ok","items":[{"id":"lobby","title":"大厅","available":false}]}""")
        section.update(true)
        assertEquals(FeedIssue.Unavailable, section.lastRead.issue)
        val timing = requireNotNull(section.timing)
        timing.drawn(section.items.any { it.readable }, !section.busy)
        assertNull(timing.firstReadableDrawMs)
        assertEquals(0L, timing.settledDrawMs)
    }

    @Test fun reentryTakesOverCancelledWorkAndCoalescesConcurrentRefresh() = runBlocking {
        var calls = 0
        val release = CompletableDeferred<Unit>()
        val section = FeedSection("chat", 3L, { 0L }) {
            if (++calls == 1) awaitCancellation()
            release.await()
            chat("已恢复", "")
        }
        val previous = launch(start = CoroutineStart.UNDISPATCHED) { section.update(false) }
        val returning = launch(start = CoroutineStart.UNDISPATCHED) { section.update(false) }
        val retry = launch(start = CoroutineStart.UNDISPATCHED) { section.update(true) }
        assertTrue(section.busy)
        previous.cancelAndJoin()
        release.complete(Unit)
        joinAll(returning, retry)
        assertEquals(2, calls)
        assertFalse(section.busy)
        assertFalse(section.failed)
        assertEquals("已恢复", section.items.first().preview)
    }
}
