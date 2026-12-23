package cn.xjtu.launcher

import cn.xjtu.launcher.design.*
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class SeasonTest {
    @Test fun beijingTermBoundaries() {
        listOf("2026-02-04", "2026-05-05", "2026-08-07", "2026-11-07").forEachIndexed { index, day ->
            val starts = LocalDate.parse(day)
            assertEquals((index + 3) % 4, seasonAt(starts.minusDays(1)))
            assertEquals(index, seasonAt(starts))
        }
        assertEquals(0, seasonAt(LocalDate.of(2029, 2, 3)))
        assertEquals(0, seasonAt(LocalDate.of(2027, 5, 5)))
        assertEquals(1, seasonAt(LocalDate.of(2031, 8, 7)))
        assertEquals(NO_SEASON, seasonAt(LocalDate.of(2033, 1, 1)))
    }
}
