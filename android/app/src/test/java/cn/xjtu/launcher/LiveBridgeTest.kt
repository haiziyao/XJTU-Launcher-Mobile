package cn.xjtu.launcher

import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.data.monday
import cn.xjtu.launcher.data.readCourses
import cn.xjtu.launcher.data.syncLabel
import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class LiveBridgeTest {
    @Test fun liveJniRejectsInvalidInputWithoutNetwork() {
        assumeTrue(System.getProperty("hostJni") == "true")
        fun error(input: String) = JSONObject(LiveBridge.request(input)).getString("code")
        assertEquals("Rejected", error("""{"op":"login","username":"","password":""}"""))
        assertEquals("Superseded", error("""{"op":"week","session":99,"monday":"2026-12-21"}"""))
        assertEquals("InvalidDate", error("""{"op":"week","session":99,"monday":"2026-12-22"}"""))
        assertEquals("Superseded", error("""{"op":"answer","id":123,"value":"send"}"""))
    }

    @Test fun offlineLabelUsesCampusTime() {
        assertEquals("01-01 08:00", syncLabel(0))
    }

    @Test fun weekDatesAndPeriods() {
        val monday = LocalDate.parse("2026-12-28")
        val sunday = LocalDate.parse("2027-01-03")
        val reply = JSONObject("""{"courses":[{"title":"高等数学","date":"2027-01-03","start":15,"end":16}]}""")
        assertEquals(monday, sunday.monday())
        assertEquals(Course("高等数学", "", sunday, 15, 16), readCourses(reply, monday).single())
        assertTrue(readCourses(JSONObject("""{"courses":[]}"""), monday).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { readCourses(reply, monday.plusWeeks(1)) }
        reply.getJSONArray("courses").getJSONObject(0).put("end", 1)
        assertThrows(IllegalArgumentException::class.java) { readCourses(reply, monday) }
    }
}
