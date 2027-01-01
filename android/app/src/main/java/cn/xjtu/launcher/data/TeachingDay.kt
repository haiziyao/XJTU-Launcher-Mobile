package cn.xjtu.launcher.data

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cn.xjtu.launcher.LiveBridge
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

internal val campusZone: ZoneId = ZoneId.of("Asia/Shanghai")
internal fun Long.campusTime() = Instant.ofEpochMilli(this).atZone(campusZone)

internal data class TeachingDay(
    val focused: List<Course> = emptyList(),
    val active: Boolean = false,
    val period: Int? = null,
    val starts: List<Int> = emptyList(),
    val roomStart: Int? = null,
    val finished: Boolean = false
) {
    val flag get() = if (active) "上课中" else "下一节"
    fun matches(items: List<Course>, range: IntRange = 1..16) =
        period != null && period in range && items.any { it in focused }
    fun startLabel(index: Int) = starts.getOrNull(index - 1)?.let {
        String.format(Locale.ROOT, "%02d:%02d", it / 60, it % 60)
    }
    val description: String?
        get() {
            if (finished) return "今天的课已结束"
            val item = focused.firstOrNull() ?: return null
            val index = period ?: return null
            val title = item.title + if (focused.size > 1) "等 ${focused.size} 门课" else ""
            val whenText = if (active) "第 $index 节" else
                startLabel(index).orEmpty() + if (index > item.start) " 继续" else " 开始"
            return "$title · $whenText"
        }
}

// Keep the exact order of local edits, including overlapping courses. No identities cross this bridge.
internal fun teachingDay(
    date: LocalDate, courses: List<Course>,
    request: (JSONObject) -> JSONObject = { JSONObject(LiveBridge.request(it.toString())) }
): TeachingDay {
    val lessons = courses.filter { it.date == date && it.start in 1..it.end && it.end <= 16 }
    val spans = JSONArray()
    lessons.forEach { spans.put(JSONArray().put(it.start).put(it.end)) }
    val result = request(JSONObject().put("op", "teachingDay").put("date", date.toString()).put("courses", spans))
    require(result.getString("status") == "ok" && result.getString("date") == date.toString())
    val active = result.getJSONArray("active")
    val indices = if (active.length() != 0) active else result.getJSONArray("next")
    val bells = result.getJSONArray("periods")
    return TeachingDay(
        focused = List(indices.length()) { lessons[indices.getInt(it)] },
        active = active.length() != 0,
        period = result.optInt("focusPeriod").takeIf { it in 1..bells.length() },
        starts = List(bells.length()) { bells.getJSONArray(it).getInt(0) },
        roomStart = result.optInt("roomStart").takeIf { it in 1..9 && it % 2 == 1 },
        finished = result.optBoolean("finished")
    )
}

// Suspend while backgrounded and realign to Beijing minute boundaries on every resume.
// A deadline can occur between two ticks. Wake once at each exact transition as well.
@Composable
internal fun campusNow(boundaries: List<Long> = emptyList()): Long {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val now by produceState(System.currentTimeMillis(), lifecycle, boundaries) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                val time = System.currentTimeMillis()
                value = time
                val minute = 60_000L - Math.floorMod(time, 60_000L)
                val next = boundaries.filter { it > time }.minOrNull()
                delay(if (next == null) minute else minOf(minute, next - time).coerceAtLeast(1L))
            }
        }
    }
    return now
}

@Composable
internal fun rememberTeachingDay(date: LocalDate, courses: List<Course> = emptyList()): TeachingDay? {
    val now = campusNow()
    val list = remember(date, courses) { courses.filter { it.date == date } }
    return key(date, list) {
        val value by produceState<TeachingDay?>(null, now) {
            value = withContext(Dispatchers.Default) {
                try {
                    teachingDay(date, list)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    TeachingDay()
                } catch (_: LinkageError) {
                    TeachingDay()
                }
            }
        }
        value
    }
}
