package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.data.Record
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import cn.xjtu.launcher.diagnostics.Fault
import cn.xjtu.launcher.guides.guideTarget
import org.json.JSONObject

private enum class WorkSection(val label: String) {
    Soon("48 小时内截止"), Later("接下来"), Unscheduled("截止时间待定"), Past("已过截止")
}

@Composable
internal fun HomeworkHub(
    data: CampusData, ink: Color, backLabel: String, back: () -> Unit, open: (String, JSONObject) -> Unit
) {
    val service = Service.Homework
    val rows = data.rows(service.kind)
    val look = LocalLook.current
    var reload by remember(data) { mutableIntStateOf(0) }
    var loading by remember(data) { mutableStateOf(true) }
    var problem by remember(data) { mutableStateOf<String?>(null) }
    var selected by remember(data, rows) { mutableStateOf<Record?>(null) }
    var resources by remember(data) { mutableStateOf(false) }
    var chooseCourse by remember(data) { mutableStateOf(false) }
    var course by rememberSaveable(data) { mutableStateOf<WorkCourse?>(null) }
    var courseRetry by remember(data, course) { mutableIntStateOf(0) }
    val activeCourse = course
    var work by remember(data, course, courseRetry, reload) { mutableStateOf<CourseWork?>(null) }
    LaunchedEffect(data, course, courseRetry, reload) {
        if (activeCourse != null) work = data.loadCourseWork(activeCourse)
    }
    var expanded by rememberSaveable(data, course) { mutableStateOf(false) }

    LaunchedEffect(data, reload) {
        loading = true
        problem = null
        problem = when (val code = data.load(service.kind, interactive = true, force = reload > 0)) {
            null -> null
            "Unsupported" -> "该身份暂不支持查询作业"
            "UnsupportedRoute" -> "当前访问通道不支持该服务，请切换登录线路"
            "Parse" -> Fault.CampusParse.report()
            "Superseded", "CredentialsRequired", "SessionExpired" -> "请前往「我的」登录后重试"
            "Network", "Unavailable", "Http", "Unexpected" -> Fault.Campus.report()
            else -> messageFor(code)
        }
        loading = false
    }

    // The all-course todo feed has no course id. Join using activity ids, never course names.
    val activityIds = remember(work) { work?.rows.orEmpty().mapNotNull { it.sourceId }.toSet() }
    val history = rememberWorkHistory(data, work?.rows.orEmpty(), reload)
    val confirmed = history.checks.filterValues { it.confirmed }.keys
    val filtered = remember(rows, activeCourse, activityIds, confirmed) {
        if (activeCourse == null) rows else rows.filter {
            val id = it.sourceId.orEmpty()
            id in activityIds && id !in confirmed
        }
    }
    val now = campusNow(remember(rows) { rows.flatMap { it.event?.transitions().orEmpty() } })
    val today = now.campusTime().toLocalDate()
    val groups = remember(filtered, now) {
        filtered.agendaOrder(now, today) { it.event }.groupBy { row ->
            val event = row.event
            when {
                event.phase(now, today) == EventPhase.Past -> WorkSection.Past
                event?.endAtMs == null -> WorkSection.Unscheduled
                event.urgent(now) -> WorkSection.Soon
                else -> WorkSection.Later
            }
        }
    }
    Column(Modifier.fillMaxSize().padding(16.dp, 10.dp)) {
        CampusHeader(service, ink, back, backLabel, enabled = !loading) { reload++ }
        Spacer(Modifier.height(10.dp))
        if (loading || (activeCourse != null && work == null)) LinearProgressIndicator(Modifier.fillMaxWidth(), color = look.accent, trackColor = look.mist)
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(activeCourse?.name ?: "待交作业", Modifier.weight(1f), color = ink, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    val courseGuide = if (activeCourse == null) Modifier.guideTarget("academic.homework.1") else Modifier
                    LauncherTextButton({ chooseCourse = true }, courseGuide) { Text(if (activeCourse == null) "我的课程" else "换课程", color = ink) }
                    LauncherIconButton({ resources = true }, Modifier.guideTarget("academic.resources.1")) {
                        Icon(Icons.Rounded.MoreHoriz, "学习资源", tint = ink)
                    }
                }
            }
            if (activeCourse != null) item {
                Column(Modifier.fillMaxWidth().skinPanel(strong = true).padding(horizontal = 8.dp)) {
                    Row(Modifier.fillMaxWidth().guideTarget("academic.course.1"), horizontalArrangement = Arrangement.SpaceEvenly) {
                        LauncherTextButton({ course = null }, Modifier.weight(1f)) { Text("全部课程") }
                        LauncherTextButton({ open("activities", activeCourse.destination()) }, Modifier.weight(1.2f)) { Text("活动与资料") }
                        LauncherTextButton({ open("courseWork", activeCourse.destination()) }, Modifier.weight(1f)) { Text("课程待办") }
                    }
                    if (activeCourse.detail.isNotBlank()) Text(activeCourse.detail, Modifier.padding(8.dp, 4.dp),
                        color = profileMuted, fontSize = 12.sp)
                }
                Text("待交作业", Modifier.padding(8.dp), color = ink, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            if (problem != null) item {
                LauncherCard {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(problem.orEmpty() + if (rows.isEmpty()) "" else "，仍显示上次结果", Modifier.weight(1f))
                        LauncherTextButton({ reload++ }) { Text("重试") }
                    }
                }
            }
            work?.problem?.let { message ->
                item {
                    LauncherCard {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("未能核对本课程的作业。$message", Modifier.weight(1f))
                            LauncherTextButton({ courseRetry++ }) { Text("重试") }
                        }
                    }
                }
            }
            if (!loading && problem == null && (activeCourse == null || work?.let { it.problem == null } == true)
                && groups.keys.all { it == WorkSection.Past }) item {
                LauncherCard { Text("暂无待交作业", Modifier.padding(18.dp), color = profileInk) }
            }
            WorkSection.entries.forEach { section ->
                val work = groups[section].orEmpty()
                if (work.isEmpty()) return@forEach
                val history = section == WorkSection.Past
                item {
                    Row(Modifier.fillMaxWidth().let { if (history) it.skinPanel().clickable { expanded = !expanded } else it }
                        .padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(section.label, Modifier.weight(1f), color = if (history) profileInk else ink, fontWeight = FontWeight.Bold)
                        Text("${work.size} 项", color = if (history) profileMuted else ink, fontSize = 13.sp)
                        if (history) Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            if (expanded) "收起" else "展开", tint = profileMuted)
                    }
                }
                if (!history || expanded) itemsIndexed(work) { index, row ->
                    Box(Modifier.fillMaxWidth().skinPanel(groupedShape(index, work.size), strong = true, print = false)) {
                        if (row.event != null) EventRow(row.event, today, now, section == WorkSection.Soon) { selected = row }
                        else Column(Modifier.fillMaxWidth().clickable { selected = row }.padding(14.dp)) {
                            Text(row.title, color = profileInk, fontWeight = FontWeight.Bold)
                            Text(row.subtitle.ifBlank { "截止时间待定" }, color = profileMuted, fontSize = 13.sp)
                        }
                    }
                }
            }
            if (activeCourse == null) item {
                Row(Modifier.fillMaxWidth().skinPanel(strong = true).clickable { chooseCourse = true }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("已交作业", Modifier.weight(1f), color = profileInk, fontWeight = FontWeight.Bold)
                    Text("按课程核对提交记录", color = look.accent, fontSize = 13.sp)
                    Icon(Icons.Rounded.ChevronRight, null, tint = look.accent)
                }
            } else if (work?.let { it.problem == null } == true) item {
                HomeworkHistory(history, filtered.mapNotNull { it.sourceId }.toSet()) { selected = it }
            }
        }
    }
    if (chooseCourse) WorkCourses(data, activeCourse, { chooseCourse = false }, {
        course = it
        chooseCourse = false
    }) {
        chooseCourse = false
        open("courses", JSONObject())
    }
    if (resources) LauncherSheet("学习资源", { resources = false }) {
        listOf("drive" to "思源网盘", "storage" to "学堂存储", "textbooks" to "教材检索")
            .forEach { (kind, label) ->
                LauncherTextButton({ resources = false; open(kind, JSONObject()) }, Modifier.fillMaxWidth()) { Text(label) }
            }
    }
    selected?.let { row ->
        LauncherSheet("作业详情", { selected = null }) {
            Text(row.title, color = profileInk, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            row.fields.forEach { (name, value) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(name, Modifier.widthIn(min = 84.dp), color = profileMuted)
                    Text(value, Modifier.weight(1f), color = profileInk)
                }
            }
            val raw = row.sourceId ?: row.event?.sourceId
            val id = raw?.toLongOrNull()?.takeIf { it > 0 && it.toString() == raw }
            if (id != null) {
                val courseName = activeCourse?.name ?: row.event?.detail?.takeIf { it.isNotBlank() }
                val context = listOfNotNull(courseName, row.title).joinToString(" · ")
                fun navigate(kind: String, field: String = "id") {
                    selected = null
                    open(kind, JSONObject().put(field, id).put("_context", context))
                }
                Text("若上次提交结果不明确，请先核对提交记录。", color = profileMuted, fontSize = 13.sp)
                LauncherTextButton({ navigate("activity") }, Modifier.fillMaxWidth()) {
                    Text("作业要求与附件")
                }
                LauncherTextButton({ navigate("submissions") }, Modifier.fillMaxWidth()) {
                    Text("提交记录")
                }
                // The LMS may omit the activity type. Only a confirmed homework can open a write form.
                // OperationPage handles attachment upload and requires a separate confirmation for the work.
                if (row.sourceKind == "homework") {
                    Text("可在下一步添加附件。确认前请核对课程、作业和小组归属。", color = profileMuted, fontSize = 13.sp)
                    Row(Modifier.fillMaxWidth()) {
                        LauncherTextButton({ navigate("saveWork", "activity") }, Modifier.weight(1f)) {
                            Text("保存草稿")
                        }
                        LauncherTextButton({ navigate("submitWork", "activity") }, Modifier.weight(1f)) {
                            Text("提交作业")
                        }
                    }
                } else Text("请在「我的课程」中核对活动类型后再提交。", color = profileMuted, fontSize = 13.sp)
            } else Text("请从「我的课程」找到这项作业后查看要求和提交记录。", color = profileMuted, fontSize = 13.sp)
            LauncherTextButton({ selected = null; open("courses", JSONObject()) }, Modifier.fillMaxWidth()) {
                Text("我的课程")
            }
        }
    }
}
