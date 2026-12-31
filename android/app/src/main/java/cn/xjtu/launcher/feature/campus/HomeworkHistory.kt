package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.data.Record
import cn.xjtu.launcher.data.campusZone
import cn.xjtu.launcher.data.record
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import cn.xjtu.launcher.diagnostics.Fault
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

internal data class WorkCourse(
    val id: Long, val name: String, val detail: String,
    val start: LocalDate? = null, val end: LocalDate? = null, val code: String? = null
) : java.io.Serializable {
    // Only the numeric key goes to the LMS. The native destination also carries
    // its label so a child can identify the course without matching on its name.
    fun destination() = JSONObject().put("id", id).put("_context", name).put("_courseDetail", detail)
        .put("_courseCode", code)
}
internal data class CourseWork(val rows: List<Record> = emptyList(), val problem: String? = null)
internal data class LearningList<T>(val rows: List<T> = emptyList(), val problem: String? = null)

internal suspend fun <T> CampusData.learningList(
    kind: String, id: Long? = null, parse: (JSONObject) -> T
): LearningList<T> {
    return try {
        val params = JSONObject()
        if (id != null) params.put("id", id)
        val reply = operation(kind, params)
        currentCoroutineContext().ensureActive()
        if (reply.optString("status") != "ok") LearningList(problem = operationProblem(reply))
        else LearningList(reply.getJSONArray("data").objects().map(parse))
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        LearningList(problem = Fault.CampusParse.report())
    }
}

internal fun JSONObject.learningText(key: String) = (opt(key) as? String)?.trim()?.takeIf { it.isNotBlank() }

internal fun JSONObject.learningId() = optString("id").let { value ->
    value.toLongOrNull()?.takeIf { it > 0 && it.toString() == value }
}

internal fun learningTime(raw: String): LocalDateTime? {
    val iso = raw.replace('/', '-').replace(' ', 'T')
    return runCatching { OffsetDateTime.parse(iso).atZoneSameInstant(campusZone).toLocalDateTime() }
        .getOrNull() ?: runCatching { LocalDateTime.parse(iso) }.getOrNull()
}

internal fun learningDay(raw: String): LocalDate? =
    runCatching { LocalDate.parse(raw.replace('/', '-')) }.getOrNull() ?: learningTime(raw)?.toLocalDate()

internal suspend fun CampusData.learningCourses() = learningList("courses") { row ->
    val first = row.learningText("start_date")
    val last = row.learningText("end_date")
    val start = first?.let(::learningDay)
    val end = last?.let(::learningDay)
    val dates = when {
        first != null && last != null -> "${start ?: first} – ${end ?: last}"
        first != null -> "${start ?: first} 开课"
        last != null -> "${end ?: last} 结束"
        else -> null
    }
    val code = row.learningText("course_code")
    val detail = listOfNotNull(code, dates).joinToString(" · ")
    WorkCourse(requireNotNull(row.learningId()), requireNotNull(row.learningText("name")), detail, start, end, code)
}

@Composable
internal fun WorkCourses(
    data: CampusData, active: WorkCourse?, close: () -> Unit, select: (WorkCourse?) -> Unit, original: (() -> Unit)? = null
) {
    var courses by remember(data) { mutableStateOf<LearningList<WorkCourse>?>(null) }
    var retry by remember(data) { mutableIntStateOf(0) }
    LaunchedEffect(data, retry) {
        courses = null
        courses = data.learningCourses()
    }
    LauncherSheet("我的课程", close, listContent = true) {
        val current = courses
        when {
            current == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            current.problem != null -> {
                Text(current.problem, color = profileMuted)
                LauncherTextButton({ retry++ }) { Text("重试") }
            }
            current.rows.isEmpty() -> Text("思源学堂暂无课程", color = profileMuted)
            else -> LearningCourses(current.rows, profileInk, inSheet = true, active = active,
                footer = original?.let { showAll ->
                    {
                        if (active != null) LauncherTextButton({ select(null) }, Modifier.fillMaxWidth()) {
                            Text("全部课程的待交作业")
                        }
                        LauncherTextButton(showAll, Modifier.fillMaxWidth()) { Text("查看课程信息与活动") }
                    }
                }, select = select)
        }
    }
}

internal suspend fun CampusData.loadCourseWork(course: WorkCourse): CourseWork {
    val result = learningList("activities", course.id) { row ->
        if (row.learningText("type") != "homework") null else {
            val id = requireNotNull(row.learningId())
            JSONObject().put("id", id).put("title", row.getString("title")).put("kind", "homework")
                .put("course", course.name).put("endTime", row.learningText("end_time")).record("homework")
        }
    }
    return CourseWork(result.rows.filterNotNull().distinctBy { it.sourceId }, result.problem)
}

internal data class SubmissionCheck(
    val confirmed: Boolean, val label: String, val retry: Boolean = false, val empty: Boolean = false
)

private fun JSONObject.submissionStates() = listOfNotNull(learningText("status"), learningText("state")).map { it.lowercase() }

private fun JSONObject.isDraft() = optBoolean("is_draft") ||
    submissionStates().any { it == "draft" || it == "草稿" }

// Only explicit submission evidence counts. A closed activity, an empty list of todos,
// or a draft alone does not establish that this student (or their group) submitted.
private fun JSONObject.submissionProof(): String? {
    // A workflow state can mark a draft or withdrawal even if a second status
    // field and the original submission timestamp are still present.
    val states = submissionStates()
    if (isDraft() || states.any { it in setOf("withdrawn", "unsubmitted", "not_submitted", "已撤回", "未提交") }) return null
    val raw = learningText("submitted_at")
    if (raw != null) {
        val stamp = learningTime(raw)
        if (stamp != null) return stamp.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    }
    return if (states.any { it in setOf("submitted", "已提交", "已交") }) "" else null
}

private suspend fun CampusData.checkSubmission(id: Long): SubmissionCheck {
    val result = learningList("submissions", id) { it }
    if (result.problem != null) return SubmissionCheck(false, result.problem, retry = true)
    val proof = result.rows.mapNotNull { it.submissionProof() }.maxOrNull()
    return when {
        proof != null -> SubmissionCheck(true, if (proof.isEmpty()) "已交" else "$proof 已交")
        result.rows.isEmpty() -> SubmissionCheck(false, "暂无提交记录", empty = true)
        result.rows.all { it.isDraft() } -> SubmissionCheck(false, "仅保存草稿")
        else -> SubmissionCheck(false, "提交状态待确认")
    }
}

internal class WorkHistory(val work: List<Record>) {
    val checks = mutableStateMapOf<String, SubmissionCheck>()
    var batch by mutableStateOf(work.take(3))
}

// Keep progress above the lazy list so scrolling cannot restart requests.
@Composable
internal fun rememberWorkHistory(data: CampusData, work: List<Record>, reload: Int): WorkHistory {
    val history = remember(data, work, reload) { WorkHistory(work) }
    // Each submission lookup also resolves the owner. Bound the number of reads
    // and stop on an error instead of sending requests for the rest of the class.
    LaunchedEffect(history, history.batch) {
        for (row in history.batch) {
            val key = row.sourceId ?: continue
            val result = data.checkSubmission(key.toLong())
            history.checks[key] = result
            if (result.retry) break
        }
        history.batch = emptyList()
    }
    return history
}

@Composable
internal fun HomeworkHistory(history: WorkHistory, todoIds: Set<String>, select: (Record) -> Unit) {
    val work = history.work
    val checks = history.checks
    val ordered = work.filterNot { it.sourceId in todoIds && checks[it.sourceId]?.empty == true }
        .sortedByDescending { checks[it.sourceId.orEmpty()]?.confirmed == true }
    val remaining = work.filter { it.sourceId.orEmpty() !in checks }
    val look = LocalLook.current
    val success = if (look.dark) Color(0xff65e3bd) else Color(0xff006854)
    Column(Modifier.fillMaxWidth().skinPanel(strong = true).padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("已交作业", Modifier.weight(1f), color = profileInk, fontWeight = FontWeight.Bold)
            val verified = checks.values.count { it.confirmed }
            val checked = checks.values.count { !it.retry }
            Text("已确认 $verified 项 · 已核对 $checked/${work.size}", color = profileMuted, fontSize = 12.sp)
        }
        if (history.batch.isNotEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth(), color = look.accent, trackColor = look.mist)
        if (work.isEmpty()) Text("这门课暂无作业活动", color = profileMuted, fontSize = 13.sp)
        else if (ordered.isEmpty()) Text("暂无提交记录", color = profileMuted, fontSize = 13.sp)
        var unconfirmed = false
        ordered.forEach { row ->
            val check = checks[row.sourceId.orEmpty()] ?: return@forEach
            if (!check.confirmed && !unconfirmed) {
                Text("其他提交记录", color = profileMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                unconfirmed = true
            }
            Row(Modifier.fillMaxWidth().clickable { select(row) }.padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(row.title, color = profileInk, fontWeight = FontWeight.Medium)
                    Text(check.label, color = if (check.confirmed) success else profileMuted, fontSize = 13.sp)
                }
                if (check.retry) LauncherTextButton({ history.batch = listOf(row) }, enabled = history.batch.isEmpty()) { Text("重试") }
                else Icon(Icons.Rounded.ChevronRight, null, tint = profileMuted, modifier = Modifier.size(18.dp))
            }
        }
        if (remaining.isNotEmpty() && history.batch.isEmpty()) LauncherTextButton({ history.batch = remaining.take(3) }, Modifier.fillMaxWidth()) {
            Text("继续核对 · 剩余 ${remaining.size} 项")
        }
    }
}
