package cn.xjtu.launcher

import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.data.ToolQuery
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CampusProfileTest {
    private fun result(label: String) = JSONObject(
        """{"status":"ok","cards":[{"title":"$label","text":"","links":[]}]}"""
    )
    private fun errorReply(code: String) = JSONObject().put("status", "error").put("code", code)
    private fun JSONObject.title() = getJSONArray("cards").getJSONObject(0).getString("title")
    private suspend fun CampusData.enrollment(force: Boolean = false) =
        operation("enrollment", JSONObject(), force)

    @Test fun repeatedEntriesShareSuccessButManualRefreshAndExpiryFetchAgain() = runBlocking {
        var time = 0L
        var calls = 0
        val data = CampusData({ time }) { kind, interactive, _ ->
            assertTrue(interactive)
            val n = ++calls
            yield()
            result("$kind$n")
        }
        val first = async { data.enrollment() }
        val next = async { data.enrollment() }
        first.await().getJSONArray("cards").getJSONObject(0).put("title", "changed")
        assertEquals("enrollment1", next.await().title())
        time = 299_999L
        assertEquals("enrollment1", data.enrollment().title())
        time++
        assertEquals("enrollment2", data.enrollment().title())
        assertEquals("enrollment3", data.enrollment(force = true).title())
        assertEquals("identity4", data.operation("identity", JSONObject()).title())
        assertEquals("identity4", data.operation("identity", JSONObject()).title())
        assertEquals("enrollment3", data.enrollment().title())
        val other = CampusData { _, _, _ -> result("other") }
        assertEquals("other", other.enrollment().title())
        assertEquals(4, calls)
    }

    @Test fun emptyCardsAndFailedRefreshNeverSuppressTheNextRead() = runBlocking {
        var calls = 0
        val data = CampusData { _, _, _ ->
            when (++calls) {
                2 -> errorReply("Http")
                3 -> JSONObject("""{"status":"ok","cards":[]}""")
                4 -> result("")
                else -> result("read$calls")
            }
        }
        assertEquals("read1", data.enrollment().title())
        assertEquals("Http", data.enrollment(force = true).getString("code"))
        assertEquals(0, data.enrollment().getJSONArray("cards").length())
        assertEquals("", data.enrollment().title())
        assertEquals("read5", data.enrollment().title())
    }

    @Test fun invalidationFromOtherServicesDiscardsCachedAndPendingProfiles() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val data = CampusData { kind, _, _ ->
            when (kind) {
                "enrollment" -> result("read${++calls}")
                "identity" -> {
                    started.complete(Unit)
                    release.await()
                    result("late")
                }
                "grades" -> errorReply("SessionExpired")
                "roomOptions" -> errorReply("CredentialsRequired")
                else -> errorReply("IdentityConflict")
            }
        }
        assertEquals("read1", data.enrollment().title())
        val late = async { data.operation("identity", JSONObject()) }
        started.await()
        assertEquals("SessionExpired", data.load("grades", false))
        release.complete(Unit)
        assertEquals("Superseded", late.await().getString("code"))
        assertEquals("read2", data.enrollment().title())
        data.tools.load(ToolQuery("roomOptions"), false)
        assertEquals("read3", data.enrollment().title())
        data.operation("term", JSONObject())
        assertEquals("read4", data.enrollment().title())
    }

    @Test fun cancelledNativeReadCannotPublishIntoCache() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val data = CampusData { _, _, _ ->
            if (++calls == 1) withContext(NonCancellable) {
                started.complete(Unit)
                release.await()
            }
            result("read$calls")
        }
        val first = launch { data.enrollment() }
        started.await()
        first.cancel()
        release.complete(Unit)
        first.join()
        assertEquals("read2", data.enrollment().title())
    }

    @Test fun actionsAndQueriesWithParametersAlwaysReachTheBridge() = runBlocking {
        val calls = mutableListOf<Pair<String, Boolean>>()
        val data = CampusData { kind, interactive, _ ->
            calls += kind to interactive
            result("test")
        }
        repeat(2) {
            data.operation("campusAction", JSONObject().put("action", "confirm"))
            data.operation("term", JSONObject())
            data.operation("identity", JSONObject().put("extra", "test"))
        }
        val round = listOf("campusAction" to false, "term" to true, "identity" to true)
        assertEquals(round + round, calls)
    }

    @Test fun lateIdentityErrorDoesNotEvictARecoveredProfileOrReplaceItsDiagnostics() = runBlocking {
        val release = CompletableDeferred<Unit>()
        var reads = 0
        val data = CampusData { kind, _, _ ->
            if (kind == "term") errorReply("SessionExpired")
            else if (++reads == 1) {
                release.await()
                errorReply("IdentityConflict")
            } else result("read$reads")
        }
        val stale = async(start = CoroutineStart.UNDISPATCHED) { data.enrollment() }
        data.operation("term", JSONObject())
        assertEquals("read2", data.enrollment().title())
        val sample = data.enrollmentDiagnostics
        release.complete(Unit)
        assertEquals("Superseded", stale.await().getString("code"))
        assertSame(sample, data.enrollmentDiagnostics)
        assertEquals("read2", data.enrollment().title())
        assertEquals(2, reads)
    }
}
