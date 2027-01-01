package cn.xjtu.launcher

import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.data.ToolQuery
import java.time.LocalDate
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CampusDataTest {
    @Test fun calendarKeepsAllEventsAndHandlesMidnight() = runBlocking {
        val data = CampusData { kind, _, _ ->
            if (kind == "exams") JSONObject("""{"status":"ok","items":[{"course":"数学","date":"2027-01-01 00:00:00","time":"2027-01-01 09:00-11:00(星期五)"}]}""")
            else JSONObject("""{"status":"ok","items":[{"title":"练习","endTime":"2026-12-31T16:00:00Z"},{"title":"待定","endTime":null}]}""")
        }
        assertNull(data.load("exams", false))
        assertNull(data.load("homework", false))
        assertNull(data.agendaStatus)
        assertEquals(2, data.rows("homework").size)
        assertEquals(2, data.agenda.size)
        assertTrue(data.agenda.all { it.date == LocalDate.of(2027, 1, 1) })
        assertEquals("09:00-11:00", data.agenda.single { it.exam }.time)
        assertEquals("00:00", data.agenda.single { !it.exam }.time)
    }

    @Test fun warmAndInteractiveShareResultsUntilExpiry() = runBlocking {
        var time = 0L
        var calls = 0
        var error: String? = null
        val data = CampusData({ time }) { _, _, _ ->
            calls++
            yield()
            if (error != null) JSONObject().put("code", error).put("status", "error")
            else JSONObject("""{"status":"ok","items":[{"course":"数学","term":"1"}]}""")
        }
        coroutineScope {
            launch { data.load("grades", false) }
            launch { data.load("grades", true) }
        }
        assertEquals(1, calls)
        time = 300_000
        data.load("grades", true)
        assertEquals(2, calls)
        error = "Network"
        assertEquals("Network", data.load("grades", true, force = true))
        assertEquals("数学", data.rows("grades").single().title)
        error = "SessionExpired"
        data.load("grades", true, force = true)
        assertTrue(data.rows("grades").isEmpty())
    }

    @Test fun partialFailureDoesNotLookLikeAnEmptyCalendar() = runBlocking {
        var failed = true
        val data = CampusData { kind, _, _ ->
            if (kind == "homework" && failed) JSONObject("""{"status":"error","code":"MfaRequired"}""")
            else JSONObject("""{"status":"ok","items":[]}""")
        }
        assertNotNull(data.agendaStatus)
        data.load("exams", false)
        data.load("homework", false)
        assertTrue(data.agendaStatus.orEmpty().contains("作业未同步"))
        failed = false
        data.load("homework", true)
        assertNull(data.agendaStatus)
    }

    @Test fun expiredSessionDiscardsBothRunningAndQueuedReads() = runBlocking {
        val release = CompletableDeferred<Unit>()
        var fetches = 0
        val data = CampusData { kind, _, _ ->
            if (kind == "term") JSONObject("""{"status":"error","code":"SessionExpired"}""")
            else {
                fetches++
                release.await()
                JSONObject("""{"status":"ok","items":[{"course":"数学","term":"1"}],"data":["A"]}""")
            }
        }
        val seats = ToolQuery("seats")
        val lateGrades = List(2) { async(start = CoroutineStart.UNDISPATCHED) { data.load("grades", false) } }
        val lateSeats = List(2) { async(start = CoroutineStart.UNDISPATCHED) { data.tools.load(seats, false) } }
        data.operation("term", JSONObject())
        release.complete(Unit)
        assertEquals(listOf("Superseded", "Superseded"), lateGrades.awaitAll())
        assertEquals(listOf("Superseded", "Superseded"), lateSeats.awaitAll().map { it.error })
        assertTrue(data.rows("grades").isEmpty())
        assertNull(data.tools.cached(seats))
        assertEquals(2, fetches)
        assertNull(data.load("grades", true))
        assertNull(data.tools.load(seats, false).error)
        assertEquals(4, fetches)
    }

    @Test fun simultaneousReloadsShareFailureButAFreshRetryReachesTheBridge() = runBlocking {
        val calls = mutableListOf<Boolean>()
        var successful = false
        val data = CampusData { _, interactive, _ ->
            calls += interactive
            yield()
            if (successful) JSONObject("""{"status":"ok","items":[]}""")
            else JSONObject("""{"status":"error","code":"Network"}""")
        }
        val results = List(50) { async { data.load("homework", false, force = true) } }.awaitAll()
        assertEquals(setOf("Network"), results.toSet())
        assertEquals(1, calls.size)
        successful = true
        assertTrue(List(50) { async { data.load("homework", true, force = true) } }.awaitAll().all { it == null })
        assertEquals(listOf(false, true), calls)
    }

    @Test fun interactiveJoinCanVerifyAfterAPrefetchFailsSilently() = runBlocking {
        val calls = mutableListOf<Boolean>()
        val data = CampusData { _, interactive, _ ->
            calls += interactive
            yield()
            if (interactive) JSONObject("""{"status":"ok","items":[]}""")
            else JSONObject("""{"status":"error","code":"MfaRequired"}""")
        }
        val warm = async { data.load("exams", false) }
        val opened = List(5) { async { data.load("exams", true) } }
        assertEquals("MfaRequired", warm.await())
        assertTrue(opened.awaitAll().all { it == null })
        assertEquals(listOf(false, true), calls)
    }

    @Test fun enrollmentChallengeCannotMaskAnExpiredSessionFromAnotherService() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val data = CampusData { kind, _, _ ->
            when (kind) {
                "grades" -> JSONObject("""{"status":"ok","items":[{"course":"数学","term":"1"}]}""")
                "enrollment" -> JSONObject("""{"status":"error","code":"MfaRequired"}""")
                else -> {
                    release.await()
                    JSONObject("""{"status":"error","code":"SessionExpired"}""")
                }
            }
        }
        assertNull(data.load("grades", true))
        val late = async(start = CoroutineStart.UNDISPATCHED) { data.tools.teachingTerm() }
        data.operation("enrollment", JSONObject())
        assertEquals(1, data.rows("grades").size)
        release.complete(Unit)
        assertNull(late.await())
        assertTrue(data.rows("grades").isEmpty())
    }
}
