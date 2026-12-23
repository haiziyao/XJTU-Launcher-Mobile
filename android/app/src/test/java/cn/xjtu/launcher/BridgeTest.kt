package cn.xjtu.launcher

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class BridgeTest {
    @Test fun previewTermFromNativeLibrary() {
        assumeTrue(System.getProperty("hostJni") == "true")
        val start = LocalDate.of(2026, 9, 7)
        val first = Bridge.week(start)
        assertEquals("数据结构", first.first().title)
        assertEquals("东三 302", first.first().room)
        assertEquals(start, first.first().date)
        assertEquals(1, first.first().start)
        assertEquals(2, first.first().end)
        assertNotEquals(first.size, Bridge.week(start.plusWeeks(1)).size)
        assertTrue(Bridge.week(start.minusWeeks(1)).isEmpty())
        assertTrue(Bridge.week(start.plusWeeks(20)).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { Bridge.week(start.plusDays(1)) }
    }
}
