package cn.xjtu.launcher

import cn.xjtu.launcher.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import javax.crypto.KeyGenerator

class HomePreviewTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun weekComesFromCalendarEvenWithoutLessons() {
        val term = readTerms(JSONObject("""{"terms":[["2026-09-07","2027-01-20"]]}""")).single()
        assertEquals(16L, ChronoUnit.WEEKS.between(term.first, LocalDate.of(2026,12,22)) + 1)
        assertTrue(readTerms(JSONObject()).isEmpty())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun wednesdayOpeningSurvivesRestoreWhileTeachingWeeksStartOnMonday() {
        val dates = readTerms(JSONObject("""{"terms":[["2026-09-02","2027-01-20"],["2027-02-24","2027-02-23"]]}"""))
        val opening = LocalDate.of(2026, 9, 2)
        val last = LocalDate.of(2027, 1, 20)
        val monday = LocalDate.of(2026, 8, 31)
        assertEquals(listOf(opening to last), dates)
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val store = LocalProfileStore(File(temp.root, "school.v1"), { key }, {})
        store.save(LocalLogin("synthetic", "", "auto", false), mapOf(monday to SavedWeek(1L, emptyList(), dates)))
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            val model = SchoolModel(store, { error("Offline restore must not authenticate") }, dispatcher, dispatcher)
            dispatcher.scheduler.advanceUntilIdle()
            assertEquals(listOf(opening to last), model.termRanges())
            assertNull(model.termStart(monday.minusDays(1)))
            assertEquals(monday, model.termStart(monday))
            assertEquals(monday, model.termStart(opening))
            val next = monday.plusWeeks(1)
            assertEquals(2L, ChronoUnit.WEEKS.between(requireNotNull(model.termStart(next)), next) + 1)
            assertEquals(monday, model.termStart(last))
            assertNull(model.termStart(last.plusDays(1)))
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test fun deadlineBoundaries() {
        val end = java.time.Instant.parse("2027-01-01T16:05:00Z").toEpochMilli()
        val begin = end - 48 * 3_600_000L
        val item = AgendaEvent(false, "练习", LocalDate.of(2027, 1, 2), "00:05", "数学", endAtMs = end, dueSoonAtMs = begin)
        assertFalse(item.urgent(begin - 1))
        assertTrue(item.urgent(begin))
        assertEquals("还剩 48 小时", item.remaining(begin, begin.campusTime().toLocalDate()))
        assertTrue(item.urgent(end - 1))
        assertFalse(item.urgent(end))
        assertEquals("已过截止", item.remaining(end, item.date))
        assertFalse(item.copy(endAtMs = null).urgent(begin))
    }

    @Test fun sameDayExamReclassifiesWithoutReloading() {
        val day = LocalDate.of(2026, 12, 24)
        val start = day.atTime(9, 0).atZone(campusZone).toInstant().toEpochMilli()
        val exam = AgendaEvent(true, "英语", day, "09:00–11:00", "楼", start, start + 7200000L)
        val later = exam.copy(title = "英语", startAtMs = start + 14400000L, endAtMs = start + 21600000L)
        val rows = listOf(later, exam, later.copy(detail = "其他"), null)
        assertEquals(EventPhase.Active, exam.phase(start, day))
        assertEquals(listOf(exam, later, rows[2], null), rows.agendaOrder(start, day) { it })
        assertEquals(listOf(later, rows[2], null, exam), rows.agendaOrder(start + 7200000L, day) { it })
        assertEquals(EventPhase.Upcoming, exam.copy(endAtMs = null).phase(start + 7200000L, day))
    }
}
