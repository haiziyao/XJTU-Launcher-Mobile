package cn.xjtu.launcher

import cn.xjtu.launcher.data.CampusData
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EnrollmentDiagnosticsTest {
    private suspend fun CampusData.enrollment(force: Boolean = false) =
        operation("enrollment", JSONObject(), force)

    private fun success() = JSONObject("""{"status":"ok","cards":[{"title":"synthetic-name","links":[]}],
        "enrollmentDiagnostics":{"stage":"complete","bridgeQueueMs":1,"coreMs":18,
        "challengeMs":2,"presentationMs":1,"totalMs":22}}""")

    @Test fun failuresPreserveCodesAndLocalSampleNeverRetainsArbitraryText() = runBlocking {
        var reply = JSONObject("""{"status":"error","code":"Http","httpStatus":403,"detail":"sentinel",
            "enrollmentDiagnostics":{"stage":"authentication","coreMs":32,"other":"sentinel"}}""")
        val data = CampusData { _, _, _ -> reply }
        assertEquals("Http", data.enrollment().getString("code"))
        val sample = requireNotNull(data.enrollmentDiagnostics)
        assertEquals("authentication", sample.stage)
        assertEquals(403, sample.httpStatus)
        assertEquals(32L, sample.coreMs)
        assertFalse(sample.toString().contains("sentinel"))
        reply = JSONObject("""{"status":"error","code":"sentinel","httpStatus":999,
            "enrollmentDiagnostics":{"stage":"sentinel","coreMs":-8,"totalMs":"sentinel"}}""")
        data.enrollment()
        val invalid = requireNotNull(data.enrollmentDiagnostics)
        assertEquals("unknown", invalid.stage)
        assertEquals("Unknown", invalid.code)
        assertNull(invalid.httpStatus)
        assertNull(invalid.coreMs)
        assertNull(invalid.totalMs)
        assertFalse(invalid.toString().contains("sentinel"))
    }

    @Test fun cacheHitAndRefreshNeverReuseOldNativeTimings() = runBlocking {
        var time = 0L
        var calls = 0
        val data = CampusData({ time }) { _, _, _ ->
            calls++
            time += 24L
            success()
        }
        data.enrollment()
        val first = requireNotNull(data.enrollmentDiagnostics)
        assertEquals("complete", first.stage)
        assertEquals(24L, first.clientMs)
        assertEquals(22L, first.totalMs)
        assertEquals(2L, first.challengeMs)
        assertFalse(first.toString().contains("synthetic-name"))
        val cached = data.enrollment()
        assertEquals("synthetic-name", cached.getJSONArray("cards").getJSONObject(0).getString("title"))
        val hit = requireNotNull(data.enrollmentDiagnostics)
        assertTrue(hit.cacheHit)
        assertEquals("cache", hit.stage)
        assertNull(hit.coreMs)
        assertNull(hit.totalMs)
        assertEquals(1, calls)
        data.enrollment(force = true)
        val refresh = requireNotNull(data.enrollmentDiagnostics)
        assertTrue(refresh.forced)
        assertFalse(refresh.cacheHit)
        assertEquals(18L, refresh.coreMs)
        assertEquals(2, calls)
    }

    @Test fun concurrentReopenMeasuresProfileQueueWithoutIssuingAnotherRead() = runBlocking {
        var time = 0L
        var calls = 0
        val release = CompletableDeferred<Unit>()
        val data = CampusData({ time }) { _, _, _ ->
            calls++
            release.await()
            success()
        }
        val first = async(start = CoroutineStart.UNDISPATCHED) { data.enrollment() }
        time = 5L
        val queued = async(start = CoroutineStart.UNDISPATCHED) { data.enrollment() }
        time = 30L
        release.complete(Unit)
        awaitAll(first, queued)
        val hit = requireNotNull(data.enrollmentDiagnostics)
        assertEquals(1, calls)
        assertTrue(hit.cacheHit)
        assertEquals(25L, hit.queueMs)
        assertEquals(25L, hit.clientMs)
        assertNull(hit.bridgeQueueMs)
    }

    @Test fun invalidationAndCancellationDoNotPublishOldMeasurements() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val data = CampusData { kind, _, _ ->
            if (kind == "enrollment") {
                withContext(NonCancellable) { release.await() }
                success()
            } else JSONObject("""{"status":"error","code":"SessionExpired"}""")
        }
        val stale = async(start = CoroutineStart.UNDISPATCHED) { data.enrollment() }
        data.operation("term", JSONObject())
        val cancelled = launch(start = CoroutineStart.UNDISPATCHED) { data.enrollment() }
        cancelled.cancel()
        release.complete(Unit)
        cancelled.join()
        assertEquals("Superseded", stale.await().getString("code"))
        assertNull(data.enrollmentDiagnostics)
    }
}
