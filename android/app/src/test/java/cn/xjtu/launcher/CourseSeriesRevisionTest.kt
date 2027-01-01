package cn.xjtu.launcher

import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.data.CourseChange
import cn.xjtu.launcher.data.CourseEdits
import cn.xjtu.launcher.data.appendCourses
import cn.xjtu.launcher.data.decodeChanges
import cn.xjtu.launcher.data.encodeChanges
import cn.xjtu.launcher.data.revise
import cn.xjtu.launcher.feature.schedule.reviseSeries
import cn.xjtu.launcher.feature.schedule.seriesForRevision
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CourseSeriesRevisionTest {
    private val first = Course("实验", "A102", LocalDate.of(2027, 3, 1), 3, 6)
    private val lessons = (0L..15L).map { first.copy(date = first.date.plusWeeks(it)) }
    private val batch = appendCourses(emptyList(), lessons)
    private val id = requireNotNull(batch.first().seriesId)

    @Test fun onlySelectedSeriesChangesAcrossAllPagesAndKeepsDatesAndPeriods() {
        val other = appendCourses(emptyList(), lessons.map { it.copy(start = 11, end = 11) })
        val separate = listOf(CourseChange(null, first.copy(date = first.date.minusDays(1))),
            CourseChange(first.copy(title = "教务课"), null))
        val changes = other + batch + separate
        val next = requireNotNull(reviseSeries(changes, id, " 物理实验 ", " B204 "))
        assertEquals(other + lessons.map { CourseChange(null, it.copy(title = "物理实验", room = "B204"), id) } +
            separate, next)
        assertEquals(other + separate, next.filterNot { it.seriesId == id })
        assertEquals(next, decodeChanges(encodeChanges(next)))
    }

    @Test fun exceptionsOnFirstCalendarDateAndRemovedLessonsArePreserved() {
        val moved = first.copy(date = first.date.minusDays(2), start = 11, end = 11, room = "单独改址")
        val renamed = lessons[1].copy(title = "单独改名")
        val edits = revise(revise(revise(batch, first, moved), lessons[1], renamed), lessons[2], null)
        val stored = decodeChanges(encodeChanges(edits))
        assertEquals(13, seriesForRevision(stored, id).size)
        val next = requireNotNull(reviseSeries(stored, id, "新课名", ""))
        assertEquals(lessons.drop(3).map { it.copy(title = "新课名", room = "") } + moved + renamed,
            next.mapNotNull { it.replacement })
        assertEquals(14, revise(next, moved, null).size)
    }

    @Test fun invalidOrMissingGroupDoesNotSaveAndOneDuplicateRejectsWholeChange() {
        val collision = CourseChange(null, lessons.last().copy(room = "B204"))
        val changes = batch + collision
        assertEquals(changes, reviseSeries(changes, id, "  ", "B204"))
        assertEquals(changes, reviseSeries(changes, "missing", "实验", "B204"))
        assertEquals(changes, reviseSeries(changes, id, "实验", "A102"))
        assertNull(reviseSeries(changes, id, "实验", "B204"))
        assertEquals(batch + collision, changes)
    }

    @Test fun failedGroupWriteCanRetryWithOneAtomicSnapshot() = runBlocking {
        var stored = encodeChanges(batch)
        var attempts = 0
        val edits = CourseEdits({ stored }, {
            if (++attempts == 1) throw IOException("synthetic failure")
            stored = it
        })
        edits.load()
        val next = requireNotNull(reviseSeries(edits.changes, id, "实验", "B204"))
        assertFalse(edits.save(next))
        assertEquals(batch, edits.changes)
        assertEquals(batch, decodeChanges(stored))
        assertTrue(edits.save(next))
        assertEquals(2, attempts)
        assertEquals(next, decodeChanges(stored))
        assertEquals(next, edits.changes)
    }
}
