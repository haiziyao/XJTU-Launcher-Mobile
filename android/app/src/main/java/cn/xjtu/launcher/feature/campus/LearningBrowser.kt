package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import cn.xjtu.launcher.guides.guideTarget
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import org.json.JSONObject

internal enum class CoursePeriod(val label: String) {
    Current("开课中"), Upcoming("未开始"), Undated("日期待定"), Ended("已结束")
}

internal fun WorkCourse.period(today: LocalDate) = when {
    start != null && end != null && start > end -> CoursePeriod.Undated
    end != null && end < today -> CoursePeriod.Ended
    start != null && start > today -> CoursePeriod.Upcoming
    start != null && end != null -> CoursePeriod.Current
    else -> CoursePeriod.Undated
}

private enum class ActivityPeriod(val label: String) {
    Soon("48 小时内结束"), Upcoming("接下来"), Undated("时间待定"), Ended("已结束")
}

private val timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private const val TWO_DAYS = 48L * 60 * 60 * 1000

private data class LearningActivity(
    val id: Long, val title: String, val type: String?, val closed: Boolean,
    val end: Long?, val date: LocalDate?, val time: String?
) {
    val category = when (type) {
        "homework" -> "作业"
        "lesson" -> "课堂"
        else -> "其他"
    }
    val detail = listOfNotNull(
        if (category == "其他") "活动" else category,
        if (closed) "已关闭" else null,
        time?.let { if (type == "homework") "$it 截止" else "$it 结束" }
    ).joinToString(" · ")

    fun period(now: Long, today: LocalDate) = when {
        closed || (end != null && end <= now) || (date != null && date < today) -> ActivityPeriod.Ended
        end != null && end - now <= TWO_DAYS -> ActivityPeriod.Soon
        date != null -> ActivityPeriod.Upcoming
        else -> ActivityPeriod.Undated
    }
}

private fun learningActivity(row: JSONObject): LearningActivity {
    val raw = row.learningText("end_time") ?: row.learningText("endTime")
    val stamp = raw?.let(::learningTime)
    val day = stamp?.toLocalDate() ?: raw?.let(::learningDay)
    return LearningActivity(
        requireNotNull(row.learningId()), requireNotNull(row.learningText("title")),
        row.learningText("type") ?: row.learningText("kind"), row.optBoolean("is_closed"),
        stamp?.atZone(campusZone)?.toInstant()?.toEpochMilli(), day,
        stamp?.format(timeFormat) ?: day?.toString() ?: raw
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LearningBrowser(
    target: Destination, data: CampusData, ink: Color, back: () -> Unit, open: (String, JSONObject) -> Unit
) {
    val request = target.item.kind
    val intent = target.initial.learningText("_intent") ?: request
    // IDs for activities, files and courses live in different namespaces.
    // Only the two course-scoped lists may consume an incoming course ID.
    val id = target.initial.learningId()?.takeIf { request == "activities" || request == "courseWork" }
    if (id == null) {
        key(data, target) {
            LearningPage(
                "我的课程", if (request == "courses") "思源学堂" else target.item.title,
                ink, back, "思源学堂暂无课程", { data.learningCourses() }
            ) { courses ->
                LearningCourses(courses, ink) { course ->
                    val kind = if (request == "courseWork") "courseWork" else "activities"
                    open(kind, course.destination().put("_intent", intent))
                }
            }
        }
        return
    }

    var course by rememberSaveable(data, target) {
        mutableStateOf(WorkCourse(id, target.initial.learningText("_context").orEmpty(),
            target.initial.learningText("_courseDetail").orEmpty(), code = target.initial.learningText("_courseCode")))
    }
    var todos by rememberSaveable(data, target) { mutableStateOf(request == "courseWork") }
    var choosing by remember(data, target) { mutableStateOf(false) }
    val kind = if (todos) "courseWork" else "activities"
    val currentIntent = if (todos || intent == "courseWork") kind else intent
    val title = course.name.ifBlank { if (todos) "课程待办" else "课程活动" }
    val selected = course
    key(data, target, selected.id, kind) {
        LearningPage(
            title, selected.code ?: selected.detail, ink, back, if (todos) "这门课暂无待办" else "这门课暂无活动",
            { data.learningList(kind, selected.id) { row -> learningActivity(row) } },
            controls = {
                val compact = LocalDensity.current.fontScale > 1.1f
                FlowRow(Modifier.fillMaxWidth().skinPanel(print = false).padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly) {
                    CampusFilter("活动与资料", !todos, compact = compact) { todos = false }
                    CampusFilter("课程待办", todos, compact = compact) { todos = true }
                    LauncherTextButton({ choosing = true }) { Text("换课程") }
                }
            }
        ) { rows ->
            LearningActivities(rows, selected, currentIntent, ink, open)
        }
    }
    if (choosing) WorkCourses(data, selected, { choosing = false }, { next ->
        if (next != null) course = next
        choosing = false
    })
}

@Composable
private fun <T> LearningPage(
    title: String, subtitle: String, ink: Color, back: () -> Unit, empty: String,
    load: suspend () -> LearningList<T>, controls: @Composable () -> Unit = {},
    content: @Composable (List<T>) -> Unit
) {
    val look = LocalLook.current
    var attempt by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<LearningList<T>?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(attempt) {
        loading = true
        result = load()
        loading = false
    }
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = Spacing.page, vertical = Spacing.related),
        verticalArrangement = Arrangement.spacedBy(Spacing.related)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
            LauncherIconButton(back, Modifier.skinPill()) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = profileInk)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    color = ink, maxLines = if (landscape) 1 else 2, overflow = TextOverflow.Ellipsis)
                if (!landscape && subtitle.isNotBlank()) Text(subtitle, color = ink.copy(alpha = .84f), fontSize = 13.sp)
            }
            LauncherIconButton({ attempt++ }, Modifier.skinPill(), enabled = !loading) {
                Icon(Icons.Rounded.Refresh, "刷新", tint = look.accent)
            }
        }
        controls()
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = look.accent, trackColor = look.mist)
        val current = result ?: return@Column
        when {
            current.problem != null -> LauncherCard {
                Row(Modifier.padding(Spacing.content), verticalAlignment = Alignment.CenterVertically) {
                    Text(current.problem, Modifier.weight(1f))
                    LauncherTextButton({ attempt++ }, enabled = !loading) { Text("重试") }
                }
            }
            current.rows.isEmpty() -> LauncherCard { Text(empty, Modifier.padding(Spacing.page)) }
            else -> content(current.rows)
        }
    }
}

@Composable
internal fun LearningCourses(
    courses: List<WorkCourse>, ink: Color, inSheet: Boolean = false,
    active: WorkCourse? = null, footer: (@Composable () -> Unit)? = null, select: (WorkCourse) -> Unit
) {
    val today = campusNow().campusTime().toLocalDate()
    val groups = remember(courses, today) {
        courses.groupBy { it.period(today) }.toSortedMap().mapKeys { it.key.label }
    }
    LearningRows(groups, ink, "门", "搜索课名", groups.keys.toList(), footer = footer,
        matches = { row, text -> row.name.contains(text, true) || row.code?.contains(text, true) == true }) { course, shape, first ->
        val selected = active?.id == course.id
        val guide = if (!inSheet && first) Modifier.guideTarget("campus.operation.courses.1") else Modifier
        Row(Modifier.fillMaxWidth().then(guide).skinPanel(shape, strong = true, print = false)
            .clickable { select(course) }.heightIn(min = 56.dp).padding(Spacing.content),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
            Column(Modifier.weight(1f)) {
                Text(course.name, color = profileInk, fontWeight = FontWeight.SemiBold)
                if (course.detail.isNotBlank()) {
                    val detail = if (LocalDensity.current.fontScale > 1.15f && course.code != null)
                        course.detail.replaceFirst("${course.code} · ", "${course.code}\n") else course.detail
                    Text(detail, color = profileMuted, fontSize = 13.sp)
                }
            }
            Icon(if (selected) Icons.Rounded.Check else Icons.Rounded.ChevronRight,
                if (selected) "已选课程" else null, tint = if (selected) LocalLook.current.accent else profileMuted)
        }
    }
}

@Composable
private fun LearningActivities(
    rows: List<LearningActivity>, course: WorkCourse, intent: String, ink: Color,
    open: (String, JSONObject) -> Unit
) {
    val now = campusNow(remember(rows) { rows.flatMap { row -> row.end?.let { listOf(it - TWO_DAYS, it) }.orEmpty() } })
    val today = now.campusTime().toLocalDate()
    val groups = remember(rows, now) {
        rows.groupBy { it.period(now, today) }.toSortedMap().mapValues { (period, entries) ->
            if (period == ActivityPeriod.Ended) entries.sortedWith(compareByDescending<LearningActivity> { it.date }.thenByDescending { it.end })
            else entries.sortedWith(compareBy<LearningActivity> { it.date }.thenBy { it.end ?: Long.MAX_VALUE })
        }.mapKeys { it.key.label }
    }
    val initialFilter = when (intent) {
        "saveWork", "submitWork", "submissions" -> "作业"
        "replay" -> "课堂"
        else -> ""
    }
    val kinds = remember(rows, initialFilter) {
        listOf("作业", "课堂", "其他").filter { name -> name == initialFilter || rows.any { it.category == name } }
    }
    var actions by remember(rows) { mutableStateOf<LearningActivity?>(null) }
    fun navigate(row: LearningActivity, kind: String) {
        actions = null
        val field = if (kind == "saveWork" || kind == "submitWork") "activity" else "id"
        val context = listOf(course.name, row.title).filter { it.isNotBlank() }.joinToString(" · ")
        open(kind, JSONObject().put(field, row.id).put("_context", context))
    }
    LearningRows(groups, ink, "项", "搜索活动名称", kinds, initialFilter, category = { it.category },
        matches = { row, text -> row.title.contains(text, ignoreCase = true) }) { row, shape, first ->
        val kind = if (intent == "courseWork") "courseWork" else "activities"
        val guide = if (first) Modifier.guideTarget("campus.operation.$kind.1") else Modifier
        val route = when {
            intent == "replay" && row.type == "lesson" -> "replay"
            intent == "submissions" && row.type == "homework" -> "submissions"
            (intent == "saveWork" || intent == "submitWork") && row.type == "homework" -> null
            else -> "activity"
        }
        val action = when (route) {
            "replay" -> "回放信息"
            "submissions" -> "提交记录"
            null -> "作业操作"
            else -> if (intent == "attachment") "查看要求与附件" else "查看活动"
        }
        Row(Modifier.fillMaxWidth().then(guide).skinPanel(shape, strong = true, print = false)
            .clickable(onClickLabel = action) {
                if (route == null) actions = row else navigate(row, route)
            }
            .padding(start = Spacing.content, end = 4.dp).heightIn(min = 60.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                Text(row.title, color = profileInk, fontWeight = FontWeight.SemiBold)
                Text(row.detail, color = if (row.period(now, today) == ActivityPeriod.Soon)
                    LocalLook.current.accent else profileMuted, fontSize = 13.sp)
            }
            if (row.type == "homework") LauncherIconButton({ actions = row }) {
                Icon(Icons.Rounded.MoreHoriz, "${row.title}的更多操作", tint = LocalLook.current.accent)
            } else Icon(Icons.Rounded.ChevronRight, null, Modifier.padding(8.dp), tint = profileMuted)
        }
    }
    actions?.let { row ->
        LauncherSheet(row.title, { actions = null }) {
            if (course.name.isNotBlank()) Text(course.name, color = profileInk, fontWeight = FontWeight.SemiBold)
            Text(row.detail, color = profileMuted)
            LauncherTextButton({ navigate(row, "activity") }, Modifier.fillMaxWidth()) { Text("作业要求与附件") }
            LauncherTextButton({ navigate(row, "submissions") }, Modifier.fillMaxWidth()) { Text("提交记录") }
            // The list omits the resubmission flag. The LMS checks it on prepare.
            if (row.closed) Text("仅在老师开放补交后才可再次提交，请先核对提交记录。", color = profileMuted, fontSize = 13.sp)
            LauncherTextButton({ navigate(row, "saveWork") }, Modifier.fillMaxWidth()) { Text("保存草稿") }
            LauncherTextButton({ navigate(row, "submitWork") }, Modifier.fillMaxWidth()) { Text("提交作业") }
        }
    }
}

// Both the picker and the full page narrow already loaded rows. Typing never
// issues an LMS request. The sheet owns its scroll container, the page is lazy.
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> LearningRows(
    groups: Map<String, List<T>>, ink: Color, unit: String, hint: String, options: List<String>,
    initial: String = "", footer: (@Composable () -> Unit)? = null, category: ((T) -> String)? = null,
    matches: (T, String) -> Boolean,
    content: @Composable (T, Shape, Boolean) -> Unit
) {
    var filter by rememberSaveable { mutableStateOf(initial) }
    var search by rememberSaveable { mutableStateOf<String?>(null) }
    val keyword = search.orEmpty().trim()
    val shown = remember(groups, keyword, filter) {
        groups.mapValues { (section, rows) ->
            rows.filter { row ->
                (filter.isEmpty() || (category?.invoke(row) ?: section) == filter) &&
                    (keyword.isEmpty() || matches(row, keyword))
            }
        }.filterValues { it.isNotEmpty() }
    }
    val focus = LocalFocusManager.current
    val look = LocalLook.current
    var focusSearch by remember { mutableStateOf(false) }
    @Composable fun Filters() {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
            if (options.size > 1 || filter.isNotEmpty()) {
                FlowRow(Modifier.weight(1f).skinPanel(print = false), horizontalArrangement = Arrangement.SpaceEvenly) {
                    (listOf("") + options).forEach { option ->
                        CampusFilter(option.ifEmpty { "全部" }, filter == option, compact = options.size >= 3) { filter = option }
                    }
                }
            } else Text("共 ${groups.values.sumOf { it.size }} $unit", Modifier.weight(1f).padding(start = 8.dp),
                color = ink, fontWeight = FontWeight.Medium)
            LauncherIconButton({
                focusSearch = search == null
                search = if (focusSearch) "" else null
            }, Modifier.skinPill()) {
                Icon(if (search == null) Icons.Rounded.Search else Icons.Rounded.Close,
                    if (search == null) hint else "关闭搜索", tint = look.accent)
            }
        }
        search?.let { text ->
            val requester = remember { FocusRequester() }
            Row(Modifier.fillMaxWidth().skinPanel(print = false).padding(horizontal = 12.dp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(text, { search = it.take(100) }, Modifier.weight(1f).focusRequester(requester),
                    singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = profileInk),
                    cursorBrush = SolidColor(look.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                    decorationBox = { input -> Box { if (text.isEmpty()) Text(hint, color = profileMuted); input() } })
                if (text.isNotEmpty()) LauncherIconButton({ search = "" }) {
                    Icon(Icons.Rounded.Close, "清空关键词", tint = profileMuted)
                }
            }
            LaunchedEffect(focusSearch) {
                if (focusSearch) {
                    requester.requestFocus()
                    focusSearch = false
                }
            }
        }
        if (shown.isEmpty()) LauncherCard {
            Row(Modifier.fillMaxWidth().padding(Spacing.content), verticalAlignment = Alignment.CenterVertically) {
                Text("没有符合条件的结果", Modifier.weight(1f), color = profileMuted)
                LauncherTextButton({ search = null; filter = "" }) { Text("重置筛选") }
            }
        }
    }
    @Composable fun Heading(title: String, count: Int) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), color = ink, fontWeight = FontWeight.Bold)
            Text("$count $unit", color = ink, fontSize = 13.sp)
        }
    }
    val first = shown.keys.firstOrNull()
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item { Column(verticalArrangement = Arrangement.spacedBy(Spacing.related)) { Filters() } }
        shown.forEach { (title, rows) ->
            item { Heading(title, rows.size) }
            itemsIndexed(rows) { index, row -> content(row, groupedShape(index, rows.size), title == first && index == 0) }
        }
        if (footer != null) item { Column { footer() } }
    }
}
