package cn.xjtu.launcher

import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.data.CourseChange
import cn.xjtu.launcher.data.decodeChanges
import cn.xjtu.launcher.data.editedCourses
import cn.xjtu.launcher.data.encodeChanges
import cn.xjtu.launcher.data.revise
import cn.xjtu.launcher.feature.schedule.overlapGroups
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CourseEditTest {
    private val remote = Course("高数", "东二", LocalDate.of(2027, 1, 1), 1, 2)

    @Test fun moveEditHideAndRestore() {
        val moved = remote.copy(date = remote.date.plusWeeks(2), room = "西三")
        val renamed = moved.copy(title = "数学")
        val once = revise(emptyList(), remote, moved)
        val twice = revise(once, moved, renamed)
        assertEquals(listOf(CourseChange(remote, renamed)), twice)
        assertEquals(listOf(renamed), editedCourses(listOf(remote), twice))
        assertEquals(listOf(renamed), editedCourses(emptyList(), twice))
        assertTrue(revise(twice, renamed, remote).isEmpty())
        val hidden = revise(twice, renamed, null)
        assertEquals(listOf(CourseChange(remote, null)), hidden)
        assertTrue(editedCourses(listOf(remote), hidden).isEmpty())
        assertEquals(hidden, decodeChanges(encodeChanges(hidden)))
    }

    @Test fun customChangesSurviveRefresh() {
        val added = remote.copy(title = "英语")
        val changed = added.copy(start = 2, end = 3)
        val edits = revise(revise(emptyList(), null, added), added, changed)
        assertEquals(edits, decodeChanges(encodeChanges(edits)))
        assertEquals(listOf(remote, changed), editedCourses(listOf(remote), edits))
        assertTrue(revise(edits, changed, null).isEmpty())
    }

    @Test fun chainedConflicts() {
        val middle = remote.copy(start = 2, end = 4)
        val last = remote.copy(start = 4, end = 5)
        val separate = remote.copy(start = 6, end = 7)
        assertEquals(listOf(listOf(remote, middle, last), listOf(separate)),
            overlapGroups(listOf(last, separate, middle, remote)))
    }
}
