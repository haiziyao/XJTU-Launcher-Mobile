package cn.xjtu.launcher.feature.schedule

import cn.xjtu.launcher.data.CourseChange

internal fun seriesForRevision(changes: List<CourseChange>, seriesId: String): Set<CourseChange> {
    // revise() appends a single edited occurrence. Use storage order, never the first
    // calendar date, since an exception can be moved before the rest of the series.
    val rows = changes.filter { it.seriesId == seriesId && it.original == null }
    val first = rows.firstOrNull()?.replacement ?: return emptySet()
    return rows.filterTo(linkedSetOf()) {
        val lesson = it.replacement ?: return@filterTo false
        lesson.title == first.title && lesson.room == first.room
    }
}

/** A collision rejects the whole edit so no occurrence disappears on deduplication. */
internal fun reviseSeries(
    changes: List<CourseChange>, seriesId: String, title: String, room: String
): List<CourseChange>? {
    val name = title.trim()
    val place = room.trim()
    if (name.isEmpty()) return changes
    val targets = seriesForRevision(changes, seriesId)
    if (targets.isEmpty()) return changes
    val occupied = changes.filterNot { it in targets }.mapNotNullTo(hashSetOf()) { it.replacement }
    return changes.map { change ->
        if (change !in targets) return@map change
        val lesson = requireNotNull(change.replacement).copy(title = name, room = place)
        if (!occupied.add(lesson)) return null
        change.copy(replacement = lesson)
    }
}
