package cn.xjtu.launcher

import cn.xjtu.launcher.data.readTerms
import cn.xjtu.launcher.feature.home.deadlineColor
import cn.xjtu.launcher.feature.home.ink
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.temporal.ChronoUnit

class HomePreviewTest {
    @Test fun weekComesFromCalendarEvenWithoutLessons() {
        val term = readTerms(JSONObject("""{"terms":[["2026-09-07","2027-01-20"]]}""")).single()
        assertEquals(16L, ChronoUnit.WEEKS.between(term.first, LocalDate.of(2026,12,22)) + 1)
        assertTrue(readTerms(JSONObject()).isEmpty())
    }
    @Test fun deadlineBoundaries() {
        assertEquals(deadlineColor(-1), deadlineColor(3))
        assertNotEquals(deadlineColor(3), deadlineColor(4))
        assertEquals(deadlineColor(4), deadlineColor(7))
        assertNotEquals(deadlineColor(7), ink)
        assertEquals(ink, deadlineColor(8))
    }
}
