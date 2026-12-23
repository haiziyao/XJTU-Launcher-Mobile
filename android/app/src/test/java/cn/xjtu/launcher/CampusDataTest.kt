package cn.xjtu.launcher

import cn.xjtu.launcher.data.CampusData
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
}
