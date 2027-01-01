package cn.xjtu.launcher

import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.feature.campus.*
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LearningBrowserTest {
    @Test fun courseDatesUseBeijingAndNeverInventAnOpenTerm() {
        val day = LocalDate.of(2026, 12, 30)
        assertEquals(day, learningDay("2026-12-29T16:01:00Z"))
        assertEquals(day, learningDay("2026/12/30"))
        val course = WorkCourse(11, "课程甲", "", day, day)
        assertEquals(CoursePeriod.Current, course.period(day))
        assertEquals(CoursePeriod.Ended, course.period(day.plusDays(1)))
        assertEquals(CoursePeriod.Upcoming, course.period(day.minusDays(1)))
        assertEquals(CoursePeriod.Undated, course.copy(start = null).period(day))
        assertEquals(CoursePeriod.Undated, course.copy(end = day.minusDays(1)).period(day))
        assertEquals(CoursePeriod.Ended, course.copy(start = null).period(day.plusDays(1)))
    }

    @Test fun sameCourseNameNeverMergesIdsOrSendsCaptionsToTheSchool() = runBlocking {
        val data = CampusData { kind, _, params ->
            if (kind == "courses") {
                assertEquals(0, requireNotNull(params).length())
                JSONObject("""{"status":"ok","data":[
                    {"id":18,"name":"示例课","course_code":"甲班","start_date":"2025-01-01"},
                    {"id":19,"name":"示例课","course_code":"乙班","end_date":"2026-03-02"}]}""")
            } else {
                assertEquals("activities", kind)
                assertEquals(1, requireNotNull(params).length())
                assertEquals(19L, params.getLong("id"))
                JSONObject("""{"status":"ok","data":[]}""")
            }
        }
        val rows = data.learningCourses().rows
        assertEquals(listOf(18L, 19L), rows.map { it.id })
        assertTrue(rows.last().detail.contains("乙班"))
        assertEquals("示例课", rows.last().destination().getString("_context"))
        assertNull(data.loadCourseWork(rows.last()).problem)
    }

    @Test fun malformedIdsCannotBecomeAnotherRecordsId() {
        listOf("0", "-1", "1.7", "001", "abc", "9223372036854775808").forEach {
            assertNull(JSONObject().put("id", it).learningId())
        }
        assertEquals(42L, JSONObject().put("id", 42).learningId())
    }
}
