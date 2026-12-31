package cn.xjtu.launcher

import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.diagnostics.Diagnostics
import cn.xjtu.launcher.diagnostics.Fault
import cn.xjtu.launcher.feature.campus.nextRoomClass
import cn.xjtu.launcher.feature.campus.roomMapProblem
import cn.xjtu.launcher.feature.campus.roomRead
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RoomMapTest {
    private val day = LocalDate.of(2026, 12, 28)
    private val directory = ToolPage(
        choices = listOf(Choice("X", "兴庆"), Choice("Y", "雁塔")),
        buildings = listOf(Choice("M", "主楼 A", "X"), Choice("C", "教学楼"))
    )
    private val path = listOf("1", "0", "0", day.toEpochDay().toString(), "3", "0", "1")

    @Test fun nextClassUsesOnlyTodaysUpcomingValidStarts() {
        val bells = TeachingDay(starts = listOf(480, 540, 610, 670, 870, 930))
        fun course(period: Int) = Course("", "", day, period, period + 1)
        val items = listOf(course(5), course(1), course(3), course(2).copy(date = day.plusDays(1)), course(11))
        assertEquals(610, nextRoomClass(day, 480, bells, items))
        assertEquals(870, nextRoomClass(day, 610, bells, items))
        assertNull(nextRoomClass(day, 870, bells, items))
        assertNull(nextRoomClass(day, 0, TeachingDay(), items))
    }

    @Test fun nextClassIncludesTheContinuationOnlyDuringTheBreak() {
        val items = listOf(Course("示例A", "", day, 1, 2), Course("示例B", "", day, 3, 4))
        val pause = teachingDay(day, items) { request ->
            assertEquals("[[1,2],[3,4]]", request.getJSONArray("courses").toString())
            JSONObject("""{"status":"ok","date":"$day","periods":[[480,530],[540,590],[610,660],[670,720]],
                "active":[],"next":[0],"focusPeriod":2,"roomStart":1}""")
        }
        assertEquals(610, nextRoomClass(day, 529, pause.copy(active = true, period = 1), items))
        assertEquals(540, nextRoomClass(day, 530, pause, items))
        assertEquals(540, nextRoomClass(day, 535, pause, items.take(1)))
        assertEquals(610, nextRoomClass(day, 540, pause.copy(active = true), items))
        assertNull(nextRoomClass(day, 540, pause.copy(active = true), items.take(1)))
    }

    @Test fun mapShowsExactlyTheFaultItReportsAndSkipsBusinessErrors() {
        val original = Diagnostics.sink
        val reported = mutableListOf<Fault>()
        try {
            Diagnostics.sink = { reported.add(it.fault) }
            for ((code, fault) in listOf("Network" to Fault.Network, "Parse" to Fault.CampusParse,
                "Http" to Fault.Campus, "Unavailable" to Fault.Campus, "Unexpected" to Fault.Campus,
                "Stale" to Fault.Campus)) {
                assertEquals(fault.message(), roomMapProblem(code))
                assertEquals(listOf(fault), reported)
                reported.clear()
            }
            assertEquals(messageFor("SessionExpired"), roomMapProblem("SessionExpired"))
            assertTrue(reported.isEmpty())
        } finally {
            Diagnostics.sink = original
        }
    }

    @Test fun acceptsOnlyCurrentDirectoryAndValidDatePairs() {
        fun replace(index: Int, value: Any) = path.toMutableList().apply { this[index] = value.toString() }
        val read = requireNotNull(directory.roomRead(path, day))
        assertEquals(ToolQuery("rooms", mapOf("campus" to "X", "building" to "M", "date" to "2026-12-28",
            "start" to "3")), read.query)
        assertTrue(read.selected && !read.force)
        assertNotNull(directory.roomRead(replace(2, 1), day))
        assertNotNull(directory.roomRead(replace(4, 15), day))
        assertNotNull(directory.roomRead(path, day.minusDays(6)))
        assertNull(directory.roomRead(path, day.minusDays(7)))
        assertNull(directory.roomRead(path, day.plusDays(1)))
        assertNull(directory.roomRead(path.dropLast(1), day))
        for ((i, value) in listOf(0 to 0, 1 to 1, 1 to -1, 2 to 2, 3 to "bad", 4 to 2, 4 to 17, 5 to 2, 6 to -1)) {
            assertNull(directory.roomRead(replace(i, value), day))
        }
    }

    @Test fun sameResponseFeedsTheMapAndNativeList() = runBlocking {
        val query = requireNotNull(directory.roomRead(path, day)).query
        var reads = 0
        val tools = CampusTools({ 0L }, {}, { day }) { kind, interactive, params ->
            assertEquals("rooms", kind)
            assertTrue(interactive)
            assertEquals(3, params.getInt("start"))
            assertEquals("M", params.getString("building"))
            if (++reads == 1) JSONObject("""{"status":"ok","data":[
                {"name":"主楼A 305","building":"主楼A","capacity":96,"category":"多媒体教室"},
                {"name":"研讨室","capacity":null}]}""")
            else JSONObject("""{"status":"ok","data":[]}""")
        }
        val page = tools.load(query, false)
        assertNull(page.error)
        assertEquals(page.rows.map { it.title }, page.rooms.map { it.name })
        assertEquals("96 座", page.rows.first().value)
        assertEquals(RoomResult("主楼A 305", "主楼A", "多媒体教室", "96"), page.rooms.first())
        assertEquals("", page.rooms.last().capacity)
        assertEquals(page, tools.load(query, false))
        assertEquals(1, reads)
        val empty = tools.load(query, true)
        assertNull(empty.error)
        assertTrue(empty.rooms.isEmpty() && empty.rows.isEmpty())
        assertEquals("0 间", empty.summary)
    }
}
