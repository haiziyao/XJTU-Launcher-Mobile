package cn.xjtu.launcher.data

import androidx.compose.runtime.mutableStateMapOf
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class AgendaEvent(val exam: Boolean, val title: String, val date: LocalDate, val time: String, val detail: String)

private fun agendaEvent(exam: Boolean, title: String, date: String?, time: String?, detail: String?): AgendaEvent? {
    val day = date?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
    return AgendaEvent(exam, title, day, time.orEmpty(), detail.orEmpty())
}

internal fun examEvent(title: String, rawDate: String, rawTime: String?, room: String?): AgendaEvent? {
    val date = rawDate.trim().take(10).replace('/', '-')
    val time = rawTime.orEmpty().trim().removePrefix(date).trim().substringBefore('(').substringBefore('（')
    return agendaEvent(true, title, date, time, room)
}

internal data class Record(
    val title: String, val subtitle: String, val value: String?,
    val fields: List<Pair<String, String>>, val term: String? = null, val event: AgendaEvent? = null
)

private fun JSONObject.record(service: String): Record {
    fun field(key: String) = if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }
    fun joined(vararg values: String?) = values.filterNotNull().joinToString(" · ")
    return when (service) {
        "grades" -> {
            val term = getString("term")
            val credits = field("credits")
            val gpa = field("gpa")
            val result = if (isNull("passed")) null else if (getBoolean("passed")) "通过" else "未通过"
            Record(getString("course"), joined(term, credits?.let { "$it 学分" }, gpa?.let { "绩点 $it" }),
                field("score") ?: "待公布", listOf(
                    "学期" to term, "课程代码" to (field("code") ?: "—"), "成绩" to (field("score") ?: "待公布"),
                    "学分" to (credits ?: "—"), "绩点" to (gpa ?: "—"), "结果" to (result ?: "—")
                ), term)
        }
        "exams" -> {
            val event = examEvent(getString("course"), getString("date"), field("time"), field("location"))
            val date = event?.date?.toString() ?: getString("date")
            val time = event?.time ?: field("time").orEmpty()
            Record(getString("course"), joined(date, time, field("location")), null,
                listOf("日期" to date, "时间" to time.ifBlank { "待定" },
                    "考场" to (field("location") ?: "待定"), "座位" to (field("seat") ?: "未提供")),
                event = event)
        }
        "homework" -> {
            val deadline = field("endTime")?.let { raw ->
                try {
                    OffsetDateTime.parse(raw).atZoneSameInstant(ZoneId.of("Asia/Shanghai"))
                        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                } catch (_: DateTimeParseException) {
                    raw
                }
            }
            Record(getString("title"), joined(field("course"), deadline?.let { "$it 截止" }), null,
                listOf("课程" to (field("course") ?: "未提供"), "截止时间" to (deadline ?: "未提供")),
                event = agendaEvent(false, getString("title"), deadline?.substringBefore(' '),
                    deadline?.substringAfter(' ', ""), field("course")))
        }
        else -> error("Timetable has a dedicated page")
    }
}

// One instance per authenticated session. Never persist grades or assignments.
internal class CampusData(
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val fetch: suspend (String, Boolean, JSONObject?) -> JSONObject
) {
    val tools = CampusTools(now, { entries.clear() }) { kind, interactive, params -> fetch(kind, interactive, params) }
    private data class Entry(val rows: List<Record>, val saved: Long)
    private val entries = mutableStateMapOf<String, Entry>()
    private val failures = mutableStateMapOf<String, String>()
    private val locks = listOf("grades", "exams", "homework").associateWith { Mutex() }
    fun rows(kind: String) = entries[kind]?.rows.orEmpty()
    val agenda get() = (rows("exams") + rows("homework")).mapNotNull { it.event }

    val agendaStatus: String?
        get() {
            val kinds = mapOf("exams" to "考试", "homework" to "作业")
            val missing = kinds.filterKeys { it in failures }.values
            if (missing.isNotEmpty()) {
                val names = missing.joinToString("、")
                return "${names}未同步，请在「校园」中查看"
            }
            return if (kinds.keys.any { it !in entries }) "正在同步考试和作业…" else null
        }

    suspend fun load(kind: String, interactive: Boolean, force: Boolean = false): String? =
        locks.getValue(kind).withLock {
            val current = entries[kind]
            if (!force && kind !in failures && current != null && now() - current.saved < 300_000L) return@withLock null
            try {
                val result = fetch(kind, interactive, null)
                if (result.optString("status") != "ok") {
                    val code = result.optString("code")
                    if (code in setOf("SessionExpired", "Superseded", "CredentialsRequired")) { entries.clear(); tools.clear() }
                    failures[kind] = code
                    return@withLock code
                }
                val rows = withContext(Dispatchers.Default) {
                    val items = result.getJSONArray("items")
                    List(items.length()) { items.getJSONObject(it).record(kind) }
                }
                failures.remove(kind)
                entries[kind] = Entry(rows, now())
                null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failures[kind] = "Parse"
                "Parse"
            }
        }
}
