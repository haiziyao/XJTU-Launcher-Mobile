package cn.xjtu.launcher

import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.data.CourseChange
import cn.xjtu.launcher.data.CourseEdits
import cn.xjtu.launcher.data.appendCourses
import cn.xjtu.launcher.data.decodeChanges
import cn.xjtu.launcher.data.editedCourses
import cn.xjtu.launcher.data.encodeChanges
import cn.xjtu.launcher.data.revise
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class CourseSeriesStorageTest {
    private val first = Course("实验 \"A\"\n测量", "C204", LocalDate.of(2027, 3, 1), 3, 6)
    private val semester = (0L..15L).flatMap { week ->
        listOf(0L, 2L, 4L, 6L).map { day -> first.copy(date = first.date.plusWeeks(week).plusDays(day)) }
    }

    @Test fun oldPairsStillRepresentAdditionsMovesAndHides() {
        val legacy = """[
            [[],["本地课","","2027-03-01",11,11]],
            [["实验","A","2027-03-01",3,4],["实验","B","2027-03-02",3,4]],
            [["英语","","2027-03-03",1,2],[]]
        ]"""
        val old = decodeChanges(legacy)
        assertTrue(old.all { it.seriesId == null })
        assertNull(old[0].original)
        assertEquals(11, old[0].replacement?.end)
        assertEquals("A", old[1].original?.room)
        assertEquals("B", old[1].replacement?.room)
        assertNull(old[2].replacement)
        assertEquals(JSONArray(legacy).toString(), encodeChanges(old))
        val combined = appendCourses(old, semester)
        assertEquals(combined, decodeChanges(encodeChanges(combined)))
    }

    @Test fun sixteenWeeksFourDaysRemainOneSeriesAcrossRefreshAndReload() {
        val batch = appendCourses(emptyList(), semester + semester)
        assertEquals(64, batch.size)
        val id = requireNotNull(batch.first().seriesId)
        assertTrue(batch.all { it.original == null && it.seriesId == id })
        val restored = decodeChanges(encodeChanges(batch))
        assertEquals(batch, restored)
        assertEquals(semester, editedCourses(semester.take(2), restored))
        assertEquals(batch, appendCourses(restored, semester))
        assertEquals(batch, appendCourses(batch, emptyList()))
    }

    @Test fun singleEditDeleteAndBatchUndoLeaveOtherSeriesAndIndividualEditsAlone() {
        val remote = first.copy(title = "学校课")
        val base = appendCourses(listOf(CourseChange(remote, null)), listOf(first, first))
        assertNull(base.last().seriesId)
        val batch = appendCourses(base, semester)
        val id = requireNotNull(batch.last().seriesId)
        val second = appendCourses(batch, semester.take(3).map { it.copy(room = "其他楼") })
        assertNotEquals(id, requireNotNull(second.last().seriesId))
        val moved = first.copy(date = first.date.plusDays(1), start = 11, end = 11)
        val edited = revise(second, semester[1], moved)
        assertEquals(id, edited.single { it.replacement == moved }.seriesId)
        assertEquals(edited, revise(edited, moved, first))
        val reduced = revise(edited, semester[2], null)
        assertEquals(62, reduced.count { it.seriesId == id })
        assertFalse(editedCourses(listOf(remote), reduced).contains(semester[2]))
        val undone = decodeChanges(encodeChanges(reduced)).filterNot { it.seriesId == id }
        assertEquals(base + second.takeLast(3), undone)
        assertEquals(base, appendCourses(base, listOf(first)))
        assertEquals(base, revise(base, null, first))
    }

    @Test fun malformedRowsRejectEntireSnapshotBeforePublishingOrOverwriting() = runBlocking {
        val good = """[[],["实验","A","2027-03-01",3,6]]"""
        val row = """["实验","A","2027-03-01",3,6]"""
        for (bad in listOf("[[],[]]", "[[],$row,42]", "[[],$row,\"\"]", "[$row,[],\"series\"]",
            "[[],$row,\"series\",false]", good.replace(",3,6", ",3,17"),
            good.replace(",3,6", ",3.5,6"), good.replace("03-01", "02-30"))) {
            assertThrows(Exception::class.java) { decodeChanges("[$good,$bad]") }
        }
        var stored = "[$good,[[],[]]]"
        val edits = CourseEdits({ stored }, { stored = it })
        edits.load()
        assertFalse(edits.ready)
        assertTrue(edits.changes.isEmpty())
        assertFalse(edits.save(emptyList()))
        assertEquals("[$good,[[],[]]]", stored)
        stored = "[$good]"
        edits.load()
        assertTrue(edits.ready)
        assertNull(edits.error)
        assertEquals(1, edits.changes.size)
    }

    @Test fun failedWritePublishesNothingAndRetryCommitsOneSnapshot() = runBlocking {
        val old = listOf(CourseChange(first.copy(title = "已隐藏"), null))
        var stored = encodeChanges(old)
        var writes = 0
        val edits = CourseEdits({ stored }, {
            if (++writes == 1) throw IOException("synthetic write failure")
            stored = it
        })
        edits.load()
        val batch = appendCourses(edits.changes, semester).toMutableList()
        assertFalse(edits.save(batch))
        assertNotNull(edits.error)
        assertFalse(edits.saving)
        assertEquals(old, edits.changes)
        assertEquals(old, decodeChanges(stored))
        assertTrue(edits.save(batch))
        batch.clear()
        assertNull(edits.error)
        assertEquals(2, writes)
        assertEquals(65, edits.changes.size)
        assertEquals(edits.changes, decodeChanges(stored))
        assertEquals(semester, edits.apply(emptyList()))
    }
}
