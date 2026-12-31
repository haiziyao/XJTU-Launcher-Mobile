package cn.xjtu.launcher

import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.feature.schedule.courseTerm
import cn.xjtu.launcher.feature.schedule.courseWeekCount
import cn.xjtu.launcher.feature.schedule.expandSlots
import cn.xjtu.launcher.feature.schedule.mergedSlots
import cn.xjtu.launcher.feature.schedule.toggleSlot
import cn.xjtu.launcher.feature.schedule.weekSelection
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CourseSlotsTest {
    private val monday = LocalDate.of(2026, 12, 28)

    @Test fun pagingClampsOnlyPartialWeeksAndLeavesWednesdayAtSeventeenMeetings() {
        val term = monday.minusWeeks(14) to monday.plusWeeks(3)
        val next = monday.plusWeeks(9).plusDays(2) to monday.plusWeeks(26)
        val terms = listOf(term, next)
        val wednesday = monday.plusDays(2)
        assertEquals(term.second, weekSelection(wednesday.plusWeeks(3), terms))
        assertEquals(next.first, weekSelection(monday.plusWeeks(9), terms))
        assertEquals(wednesday, weekSelection(wednesday, terms))
        assertEquals(wednesday.plusWeeks(4), weekSelection(wednesday.plusWeeks(4), terms))
        val slots = setOf(wednesday to 1, wednesday to 2)
        val weeks = (1..courseWeekCount(term)).toSet()
        val dates = expandSlots(slots, term.first, weeks, term)
        assertEquals(17, dates.size)
        assertEquals(LocalDate.of(2027, 1, 13), dates.last().first)
        assertEquals(1, expandSlots(slots, term.first, setOf(1)).size * weeks.size - dates.size)
    }

    @Test fun selectedTermNotTodaysTermDeterminesFirstAndLastTeachingWeeks() {
        val past = monday.minusWeeks(24) to monday.minusWeeks(8).minusDays(1)
        val term = monday.plusDays(2) to monday.plusWeeks(17).plusDays(4)
        val ranges = listOf(past, term)
        assertEquals(term, courseTerm(monday.plusWeeks(13), ranges))
        assertEquals(term, courseTerm(monday, ranges))
        assertEquals(null, courseTerm(monday.minusWeeks(1), ranges))
        assertEquals(18, courseWeekCount(term))
        assertEquals(16, courseWeekCount(null))
        val selected = setOf(monday.plusWeeks(13) to 11, monday.plusWeeks(13).plusDays(6) to 11)
        val rows = expandSlots(selected, monday, (1..18).toSet(), term)
        assertEquals(34, rows.size)
        assertTrue(rows.all { it.first in term.first..term.second && it.second == 11 && it.third == 11 })
        assertEquals(monday.plusDays(6), rows.first().first)
        assertEquals(monday.plusWeeks(17), rows.last().first)
    }

    @Test fun eitherHalfTogglesItsNaturalPairAndLatePeriodsToggleIndividually() {
        for (first in 1..9 step 2) {
            val picked = toggleSlot(emptySet(), monday, first + 1, emptyList())
            assertEquals(setOf(monday to first, monday to first + 1), picked)
            assertTrue(toggleSlot(picked, monday, first, emptyList()).isEmpty())
        }
        for (period in 11..16) {
            val picked = toggleSlot(emptySet(), monday, period, emptyList())
            assertEquals(setOf(monday to period), picked)
            assertTrue(toggleSlot(picked, monday, period, emptyList()).isEmpty())
        }
    }

    @Test fun aBusyHalfDoesNotPreventSelectingItsFreeNeighbour() {
        val other = monday.plusDays(1)
        val courses = listOf(Course("实验", "A", monday, 4, 5), Course("晚课", "B", monday, 11, 11))
        val initial = setOf(other to 1)
        for (period in listOf(4, 5, 11)) {
            assertEquals(initial, toggleSlot(initial, monday, period, courses))
        }
        for (period in listOf(3, 6)) {
            val picked = toggleSlot(initial, monday, period, courses)
            assertEquals(initial + (monday to period), picked)
            assertEquals(initial, toggleSlot(picked, monday, period, courses))
        }
        assertEquals(initial + setOf(other to 3, other to 4), toggleSlot(initial, other, 4, courses))
    }

    @Test fun fourWeekdaysWithTwoAdjacentBlocksBecomeSixtyFourMeetings() {
        val viewedMonday = monday.plusWeeks(14)
        var picked = emptySet<Pair<LocalDate, Int>>()
        for (offset in listOf(6L, 2L, 4L, 0L)) {
            val day = viewedMonday.plusDays(offset)
            picked = toggleSlot(picked, day, 5, emptyList())
            picked = toggleSlot(picked, day, 3, emptyList())
        }
        val occurrences = expandSlots(picked, monday, (16 downTo 1).toSet())
        assertEquals(64, occurrences.size)
        assertEquals((0L..15L).flatMap { week ->
            listOf(0L, 2L, 4L, 6L).map { offset -> Triple(monday.plusWeeks(week).plusDays(offset), 3, 6) }
        }, occurrences)
    }

    @Test fun gapsAndDayBoundariesStaySeparateEvenWhenInputIsUnsorted() {
        val next = monday.plusDays(1)
        val picked = setOf(next to 12, monday to 11, monday to 9, monday to 4, monday to 10, monday to 3)
        assertEquals(listOf(Triple(monday, 3, 4), Triple(monday, 9, 11), Triple(next, 12, 12)), mergedSlots(picked))
    }

    @Test fun emptyWeeksKeepTheOriginalDateOfEachOneOffMeeting() {
        val day = monday.plusWeeks(8).plusDays(2)
        val picked = setOf(day.plusWeeks(1) to 11, day to 11)
        assertEquals(listOf(Triple(day, 11, 11), Triple(day.plusWeeks(1), 11, 11)),
            expandSlots(picked, monday, emptySet()))
        assertTrue(expandSlots(emptySet(), monday, setOf(1, 16)).isEmpty())
    }

    @Test fun nonconsecutiveWeeksCrossTheYearWithoutDuplicatingWeekdays() {
        val friday = LocalDate.of(2027, 1, 1)
        val picked = setOf(friday to 11, friday.plusWeeks(1) to 11, friday.plusWeeks(1) to 12)
        assertEquals(listOf(Triple(friday, 11, 12), Triple(friday.plusWeeks(2), 11, 12),
            Triple(friday.plusWeeks(23), 11, 12)), expandSlots(picked, monday, setOf(24, 3, 1)))
    }
}
