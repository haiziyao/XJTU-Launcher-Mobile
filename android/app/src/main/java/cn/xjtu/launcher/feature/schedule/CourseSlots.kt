package cn.xjtu.launcher.feature.schedule

import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.data.monday
import java.time.LocalDate
import java.time.temporal.ChronoUnit

internal fun courseTerm(
    day: LocalDate, ranges: List<Pair<LocalDate, LocalDate>>
): Pair<LocalDate, LocalDate>? = ranges.lastOrNull { day in it.first..it.second }
    ?: ranges.firstOrNull { day.monday() in it.first.monday()..it.second }

// Paging keeps the weekday unless a partial teaching week starts later or ends earlier.
internal fun weekSelection(day: LocalDate, ranges: List<Pair<LocalDate, LocalDate>>): LocalDate =
    courseTerm(day, ranges)?.let { day.coerceIn(it.first, it.second) } ?: day

internal fun courseWeekCount(term: Pair<LocalDate, LocalDate>?): Int {
    if (term == null) return 16
    val weeks = ChronoUnit.WEEKS.between(term.first.monday(), term.second.monday()) + 1
    return if (weeks in 1L..53L) weeks.toInt() else 16
}

internal fun toggleSlot(
    chosen: Set<Pair<LocalDate, Int>>,
    day: LocalDate,
    period: Int,
    courses: List<Course>
): Set<Pair<LocalDate, Int>> {
    fun occupied(p: Int) = courses.any { it.date == day && p in it.start..it.end }
    if (period !in 1..16 || occupied(period)) return chosen

    // The first five blocks are pairs, but the other half may already have a lesson.
    val first = if (period <= 10) period - (period - 1) % 2 else period
    val last = if (period <= 10) first + 1 else first
    val block = (first..last).filterNot(::occupied).map { day to it }
    return if (chosen.containsAll(block)) chosen - block else chosen + block
}

internal fun mergedSlots(chosen: Set<Pair<LocalDate, Int>>): List<Triple<LocalDate, Int, Int>> = buildList {
    for ((date, period) in chosen.sortedWith(compareBy({ it.first }, { it.second }))) {
        val previous = lastOrNull()
        if (previous != null && previous.first == date && previous.third + 1 == period) {
            this[lastIndex] = Triple(date, previous.second, period)
        } else {
            add(Triple(date, period, period))
        }
    }
}

internal fun expandSlots(
    chosen: Set<Pair<LocalDate, Int>>,
    monday: LocalDate,
    weeks: Set<Int>,
    term: Pair<LocalDate, LocalDate>? = null
): List<Triple<LocalDate, Int, Int>> {
    if (weeks.isEmpty()) return mergedSlots(chosen)

    // Normalize to week one first so the week being viewed never shifts the recurrence.
    val pattern = chosen.mapTo(mutableSetOf()) { (day, period) ->
        monday.plusDays(day.dayOfWeek.value - 1L) to period
    }
    val spans = mergedSlots(pattern)
    return weeks.sorted().flatMap { week ->
        spans.mapNotNull { (day, start, end) ->
            val date = day.plusWeeks(week - 1L)
            if (term == null || date in term.first..term.second) Triple(date, start, end) else null
        }
    }
}
