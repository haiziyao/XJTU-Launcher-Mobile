package cn.xjtu.launcher.data

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class AgendaEvent(
    val exam: Boolean, val title: String, val date: LocalDate, val time: String, val detail: String,
    val startAtMs: Long? = null, val endAtMs: Long? = null, val dueSoonAtMs: Long? = null,
    val seat: String? = null, val sourceId: String? = null
)

private fun agendaEvent(exam: Boolean, title: String, date: String?, time: String?, detail: String?): AgendaEvent? {
    val day = date?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
    return AgendaEvent(exam, title, day, time.orEmpty(), detail.orEmpty())
}

internal fun examEvent(title: String, rawDate: String, rawTime: String?, room: String?): AgendaEvent? {
    val date = rawDate.trim().take(10).replace('/', '-')
    val raw = rawTime.orEmpty().trim()
    val time = (if (raw.take(10).replace('/', '-') == date) raw.drop(10) else raw)
        .substringBefore('(').substringBefore('（').trim()
    return agendaEvent(true, title, date, time, room)
}

internal data class Record(
    val title: String, val subtitle: String, val value: String?,
    val fields: List<Pair<String, String>>, val term: String? = null, val event: AgendaEvent? = null,
    val sourceId: String? = null, val sourceKind: String? = null
)

internal fun JSONObject.record(service: String): Record {
    fun field(key: String) = if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }
    fun millis(key: String) = if (isNull(key)) null else getLong(key)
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
                ?.copy(startAtMs = millis("startAtMs"), endAtMs = millis("endAtMs"), seat = field("seat"))
            val date = event?.date?.toString() ?: getString("date")
            val time = event?.time ?: field("time").orEmpty()
            Record(getString("course"), joined(date, time, field("location")), null,
                listOf("日期" to date, "时间" to time.ifBlank { "待定" },
                    "考场" to (field("location") ?: "待定"), "座位" to (field("seat") ?: "未提供")),
                event = event)
        }
        "homework" -> {
            val end = millis("endAtMs")
            val deadline = end?.campusTime()?.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                ?: field("endTime")?.let { raw ->
                try {
                    OffsetDateTime.parse(raw).atZoneSameInstant(ZoneId.of("Asia/Shanghai"))
                        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                } catch (_: DateTimeParseException) {
                    raw.replace('/', '-').replace('T', ' ')
                }
            }
            Record(getString("title"), joined(field("course"), deadline?.let { "$it 截止" }), null,
                listOf("课程" to (field("course") ?: "未提供"), "截止时间" to (deadline ?: "未提供")),
                event = agendaEvent(false, getString("title"), deadline?.substringBefore(' '),
                    deadline?.substringAfter(' ', ""), field("course"))
                    ?.copy(endAtMs = end, dueSoonAtMs = millis("dueSoonAtMs"), sourceId = field("id")),
                sourceId = field("id"), sourceKind = field("kind"))
        }
        else -> error("Timetable has a dedicated page")
    }
}

// Last completed enrollment operation in this session, for local inspection only.
// Never retain the response, its detail text, credentials or identifiers here.
internal data class EnrollmentDiagnostics(
    val stage: String, val code: String?, val httpStatus: Int?,
    val cacheHit: Boolean, val forced: Boolean, val queueMs: Long, val clientMs: Long,
    val bridgeQueueMs: Long?, val coreMs: Long?, val challengeMs: Long?,
    val presentationMs: Long?, val totalMs: Long?, val reason: String? = null
)

private val enrollmentStages = setOf("entry", "route", "authentication", "siteAuthorization", "read",
    "identity", "session", "parse", "complete")
private val enrollmentCodes = setOf("EntryUnavailable", "Unexpected", "Http", "Network", "Parse",
    "UnsupportedRoute", "Unsupported", "CredentialsRequired", "SessionExpired", "IdentityRequired",
    "IdentityConflict", "IdentityMissing", "Unauthorized", "MfaRequired", "CaptchaRequired",
    "Superseded", "Rejected", "Unavailable")
private val invalidatingCodes = setOf("SessionExpired", "CredentialsRequired", "Superseded",
    "IdentityConflict", "IdentityRequired", "Unauthorized")

internal data class EnrollmentPreview(
    val fields: List<Pair<String, String>>, val fromLms: Boolean, val updated: String, val saved: Long
)
internal class EnrollmentAccess(val invalidatedBy: String? = null)
private const val PROFILE_TTL_MS = 300_000L

private fun JSONObject.enrollmentPreview(fromLms: Boolean, saved: Long): EnrollmentPreview? {
    val data = optJSONObject("data") ?: return null
    val fields = buildList<Pair<String, String>> {
        fun field(key: String, label: String) {
            val value = (data.opt(key) as? String)?.trim() ?: return
            if (value.isNotEmpty() && value.none { it.isISOControl() }) add(label to value)
        }
        field("grade", "年级")
        if (!fromLms) {
            field("campus", "校区")
            field("academy", "学院")
        }
        field("department", "院系")
        field("major", "专业")
        field("class", "班级")
    }
    if (fields.isEmpty()) return null
    return EnrollmentPreview(fields, fromLms, syncLabel(System.currentTimeMillis()), saved)
}

private fun enrollmentSample(
    reply: JSONObject, started: Long, acquired: Long, finished: Long, force: Boolean, cacheHit: Boolean
): EnrollmentDiagnostics {
    // Never replay timings from the original native call on a cached read.
    val sample = if (cacheHit) null else reply.remove("enrollmentDiagnostics") as? JSONObject
    fun millis(field: String): Long? = when (val value = sample?.opt(field)) {
        is Int -> value.toLong()
        is Long -> value
        else -> null
    }?.takeIf { it >= 0 }
    val code = if (reply.optString("status") == "ok") null else
        reply.optString("code").takeIf { it in enrollmentCodes } ?: "Unknown"
    return EnrollmentDiagnostics(
        stage = if (cacheHit) "cache" else sample?.optString("stage")?.takeIf { it in enrollmentStages } ?: "unknown",
        code = code, httpStatus = reply.optInt("httpStatus").takeIf { code == "Http" && it in 100..599 },
        cacheHit = cacheHit, forced = force, queueMs = (acquired - started).coerceAtLeast(0),
        clientMs = (finished - started).coerceAtLeast(0),
        bridgeQueueMs = millis("bridgeQueueMs"), coreMs = millis("coreMs"), challengeMs = millis("challengeMs"),
        presentationMs = millis("presentationMs"), totalMs = millis("totalMs"),
        reason = sample?.optString("reason")?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
    )
}

// One instance per authenticated session. Never persist grades or assignments.
internal class CampusData(
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    walletCache: WalletCache? = null,
    private val fetch: suspend (String, Boolean, JSONObject?) -> JSONObject
) {
    private class ProfileRead {
        val lock = Mutex()
        var snapshot: String? = null
        var saved = 0L
    }
    private fun profileReads() = mapOf("identity" to ProfileRead(), "enrollment" to ProfileRead())
    @Volatile private var profiles = profileReads()
    @Volatile var enrollmentDiagnostics: EnrollmentDiagnostics? = null
        private set
    private val previewLock = Mutex()
    private val preview = mutableStateOf<EnrollmentPreview?>(null)
    private val access = mutableStateOf(EnrollmentAccess())
    val enrollmentAccess get() = access.value
    val enrollmentPreview get() = preview.value?.takeIf { now() - it.saved in 0L until PROFILE_TTL_MS }

    suspend fun expireEnrollmentPreview(shown: EnrollmentPreview) {
        val age = now() - shown.saved
        if (age in 0L until PROFILE_TTL_MS) delay(PROFILE_TTL_MS - age)
        if (preview.value === shown) preview.value = null
    }

    private class RecordRead {
        val lock = Mutex()
        var completed = 0L
        var interactive = false
    }
    private fun recordReads() = listOf("grades", "exams", "homework").associateWith { RecordRead() }
    private var reads = recordReads()

    private fun clearRecords() {
        reads = recordReads()
        entries.clear()
        failures.clear()
    }

    fun clear() = invalidateProfiles("SessionExpired")

    private fun invalidateProfiles(code: String) {
        if (code == "SessionExpired" || code == "CredentialsRequired" || code == "IdentityConflict") {
            clearRecords()
            tools.clear()
        }
        profiles = profileReads() // Detach pending reads as well as saved cards.
        enrollmentDiagnostics = null
        preview.value = null
        access.value = EnrollmentAccess(code)
    }

    // The optional source may fill a blank screen but must never count as a successful
    // enrollment query, overwrite official fields or interfere with its diagnostics.
    suspend fun loadEnrollmentPreview(expected: EnrollmentAccess = enrollmentAccess) {
        val owner = profiles.getValue("enrollment")
        previewLock.withLock {
            if (expected !== enrollmentAccess || owner !== profiles["enrollment"] || enrollmentPreview != null) return
            val reply = try {
                fetch("enrollmentPreview", false, JSONObject())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return
            }
            currentCoroutineContext().ensureActive()
            if (expected !== enrollmentAccess || owner !== profiles["enrollment"]) return
            val code = reply.optString("code")
            if (code in invalidatingCodes) {
                invalidateProfiles(code)
                return
            }
            if (reply.optString("status") == "ok" && enrollmentPreview == null) {
                preview.value = reply.enrollmentPreview(fromLms = true, saved = now())
            }
        }
    }

    private suspend fun request(kind: String, interactive: Boolean, params: JSONObject?): JSONObject {
        // An enrollment challenge resets only the cards. Expiry reported by
        // another service in the same session must still clear the records.
        val owner = reads
        val reply = fetch(kind, interactive, params)
        if (owner === reads) checkAccess(kind, reply)
        return reply
    }

    private fun checkAccess(kind: String, reply: JSONObject) {
        val code = reply.optString("code")
        if (code in invalidatingCodes || (kind == "enrollment" &&
                code in setOf("IdentityMissing", "Rejected", "CaptchaRequired", "MfaRequired"))) {
            invalidateProfiles(code)
        }
    }

    suspend fun operation(kind: String, params: JSONObject, force: Boolean = false): JSONObject {
        val profile = profiles[kind]
        if (profile == null || params.length() != 0) {
            return request(kind, params.optString("action") !in listOf("confirm", "discard"), params)
        }
        val started = now()
        return profile.lock.withLock {
            currentCoroutineContext().ensureActive()
            if (profile !== profiles[kind]) return@withLock JSONObject().put("status", "error").put("code", "Superseded")
            val acquired = now()
            val snapshot = profile.snapshot
            if (!force && snapshot != null && acquired - profile.saved in 0L until PROFILE_TTL_MS) {
                val reply = JSONObject(snapshot)
                if (kind == "enrollment") enrollmentDiagnostics = enrollmentSample(reply, started, acquired, now(), force, true)
                return@withLock reply
            }
            profile.snapshot = null
            val reply = fetch(kind, true, params)
            currentCoroutineContext().ensureActive()
            // A late error must not evict a newly authorized profile either.
            if (profile !== profiles[kind]) return@withLock JSONObject().put("status", "error").put("code", "Superseded")
            checkAccess(kind, reply)
            if (kind == "enrollment" && (profile === profiles[kind] || reply.optString("code") in invalidatingCodes)) {
                enrollmentDiagnostics = enrollmentSample(reply, started, acquired, now(), force, false)
            }
            if (reply.optString("status") != "ok") return@withLock reply
            if (profile !== profiles[kind]) return@withLock JSONObject().put("status", "error").put("code", "Superseded")
            val card = reply.optJSONArray("cards")?.optJSONObject(0)
            if (kind == "enrollment") {
                // A failed refresh never suppresses the next attempt. Only previously
                // verified display fields may remain visible with their original time.
                val official = reply.enrollmentPreview(fromLms = false, saved = now())
                if (official != null || preview.value?.fromLms == false) preview.value = official
            }
            if (card?.optJSONArray("links") != null &&
                (card.optString("title").isNotBlank() || card.optString("text").isNotBlank())) {
                // Callers receive mutable JSON. Never share it between screen visits.
                profile.snapshot = reply.toString()
                profile.saved = now()
            }
            reply
        }
    }

    val tools: CampusTools = CampusTools(now, ::clearRecords, walletCache = walletCache) { kind, interactive, params ->
        request(kind, interactive, params)
    }
    private data class Entry(val rows: List<Record>, val saved: Long)
    private val entries = mutableStateMapOf<String, Entry>()
    private val failures = mutableStateMapOf<String, String>()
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

    suspend fun load(kind: String, interactive: Boolean, force: Boolean = false): String? {
        val read = reads.getValue(kind)
        val before = read.completed
        return read.lock.withLock {
            if (reads[kind] !== read) return@withLock "Superseded"
            // Share only an overlapping read, including failures. A foreground
            // caller may still verify after a silent prefetch could not.
            if (read.completed != before && (!interactive || read.interactive || kind !in failures)) {
                return@withLock failures[kind]
            }
            val current = entries[kind]
            if (!force && kind !in failures && current != null && now() - current.saved in 0L until 300_000L) {
                return@withLock null
            }
            val error = try {
                val result = fetch(kind, interactive, null)
                currentCoroutineContext().ensureActive()
                if (reads[kind] !== read) return@withLock "Superseded"
                if (result.optString("status") == "ok") {
                    val rows = withContext(Dispatchers.Default) {
                        val items = result.getJSONArray("items")
                        List(items.length()) { items.getJSONObject(it).record(kind) }
                    }
                    if (reads[kind] !== read) return@withLock "Superseded"
                    entries[kind] = Entry(rows, now())
                    null
                } else {
                    checkAccess(kind, result)
                    val code = result.optString("code", "Unavailable")
                    if (code == "Superseded") { clearRecords(); tools.clear() }
                    code
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (reads[kind] !== read) return@withLock "Superseded"
                "Parse"
            }
            if (error == null) failures.remove(kind) else failures[kind] = error
            read.interactive = interactive
            read.completed++
            error
        }
    }
}
