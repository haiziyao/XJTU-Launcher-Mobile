package cn.xjtu.launcher.data

import java.time.LocalDate

internal enum class EventPhase { Active, Upcoming, Unknown, Past }

internal fun AgendaEvent?.phase(now: Long, today: LocalDate): EventPhase {
    if (this == null) return EventPhase.Unknown
    if (date < today || endAtMs != null && endAtMs <= now) return EventPhase.Past
    if (exam && startAtMs != null && endAtMs != null && now >= startAtMs) return EventPhase.Active
    return EventPhase.Upcoming
}

internal fun AgendaEvent.urgent(now: Long) = !exam && endAtMs != null && dueSoonAtMs != null &&
    now >= dueSoonAtMs && now < endAtMs

internal fun AgendaEvent.transitions() = listOfNotNull(startAtMs, endAtMs, dueSoonAtMs)

internal fun AgendaEvent.whenLabel(): String {
    val dateText = "${date.monthValue} 月 ${date.dayOfMonth} 日"
    return dateText + if (time.isBlank()) " · 时间待定" else "  $time"
}

internal fun AgendaEvent.remaining(now: Long, today: LocalDate): String {
    when (phase(now, today)) {
        EventPhase.Active -> return "进行中"
        EventPhase.Past -> return if (exam) "已结束" else "已过截止"
        else -> Unit
    }
    val days = date.toEpochDay() - today.toEpochDay()
    if (exam) return when (days) {
        0L -> "今天"
        1L -> "明天"
        else -> "还有 $days 天"
    }
    if (endAtMs == null) return "时间待定"
    val minutes = (endAtMs - now + 59_999L) / 60_000L
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        minutes > 48 * 60 -> "还剩 $days 天"
        hours == 0L -> "还剩 $rest 分钟"
        rest == 0L -> "还剩 $hours 小时"
        else -> "还剩 $hours 小时 $rest 分"
    }
}

// Kotlin's stable sort keeps separate records for identical names and simultaneous deadlines.
internal fun <T> List<T>.agendaOrder(now: Long, today: LocalDate, event: (T) -> AgendaEvent?): List<T> =
    sortedWith(compareBy<T> { event(it).phase(now, today) }.thenBy {
        event(it)?.let { e -> if (e.phase(now, today) == EventPhase.Past) -e.date.toEpochDay() else e.date.toEpochDay() }
    }.thenBy {
        event(it)?.let { e ->
            if (e.phase(now, today) == EventPhase.Past) (e.endAtMs ?: e.startAtMs)?.let { t -> -t } ?: Long.MAX_VALUE
            else (if (e.exam) e.startAtMs else e.endAtMs) ?: Long.MAX_VALUE
        }
    })
