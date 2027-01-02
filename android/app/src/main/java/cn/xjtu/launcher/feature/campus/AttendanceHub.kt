package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import cn.xjtu.launcher.diagnostics.Fault
import cn.xjtu.launcher.guides.guideTarget
import cn.xjtu.launcher.feature.schedule.CourseDatePicker
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

private data class AttendancePeriod(val from: LocalDate, val to: LocalDate) {
    fun params() = JSONObject().put("from", from.toString()).put("to", to.toString())
    fun caption(): String {
        val format = DateTimeFormatter.ofPattern(if (from.year == to.year && to.year == campusToday().year) "M月d日" else "yyyy年M月d日")
        return if (from == to) from.format(format) else from.format(format) + " 至 " + to.format(format)
    }
}

private fun attendanceDate(value: String) = runCatching { LocalDate.parse(value) }.getOrNull()
    ?.takeIf { it.year in 1900..2200 }

private data class AttendancePage(
    val cards: List<JSONObject>, val rows: List<AttendancePreview>?, val days: List<LocalDate?>,
    val more: Boolean, val problem: String? = null, val total: Long? = null
)

private data class AttendanceRequest(val period: AttendancePeriod, val page: Int, val reload: Int)

private suspend fun loadAttendance(data: CampusData, kind: String, period: AttendancePeriod, page: Int): AttendancePage {
    fun failed(message: String) = AttendancePage(emptyList(), null, emptyList(), false, message)
    return try {
        val reply = data.operation(kind, period.params().put("page", page))
        if (reply.optString("status") != "ok") return failed(operationProblem(reply))
        val raw = reply.optJSONObject("data")
        val cards = attendanceCards(raw, reply.getJSONArray("cards").objects())
        val rows = attendancePreviews(kind, raw, cards)
        val entries = raw?.optJSONArray("rows")
        val days = if (entries == null || rows == null || kind != "attendance") emptyList() else
            List(entries.length()) { attendanceDate(entries.getJSONObject(it).optString("date")) }
        val total = raw?.optLong("total", -1) ?: -1L
        val size = raw?.optLong("page_size", 0) ?: 0L
        val more = when {
            page >= 10000 -> false
            total >= 0 && size > 0 -> page * size < total
            entries != null -> entries.length() > 0
            else -> cards.isNotEmpty()
        }
        AttendancePage(cards, rows, days, more, total = total.takeIf { it >= 0L })
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        failed(Fault.CampusParse.report())
    }
}

// A semester overview is only useful when it includes every page of the range.
// The school API is paged by 50; attendance is small enough to fetch all pages
// once and compute one consistent total (punches keep their explicit paging).
private suspend fun loadAllAttendance(
    data: CampusData, kind: String, period: AttendancePeriod
): AttendancePage {
    val first = loadAttendance(data, kind, period, 1)
    if (kind != "attendance" || first.problem != null || !first.more) return first
    val firstRows = first.rows ?: return first
    val cards = first.cards.toMutableList()
    val rows = firstRows.toMutableList()
    val days = first.days.toMutableList()
    var total = first.total
    var page = 1
    var more = first.more
    var problem: String? = null
    while (more && page < 40) {
        page++
        val next = loadAttendance(data, kind, period, page)
        if (next.problem != null) {
            problem = next.problem
            more = false
            break
        }
        val nextRows = next.rows
        if (nextRows == null || nextRows.size != next.cards.size) {
            problem = "部分考勤记录无法核对，当前仅显示已读取的页面。"
            more = false
            break
        }
        if (next.cards.isEmpty()) {
            more = false
            break
        }
        cards += next.cards
        rows += nextRows
        days += next.days
        total = next.total ?: total
        more = next.more
    }
    return AttendancePage(cards, rows, days, more, problem, total)
}

@Composable
internal fun AttendanceHub(
    target: Destination, data: CampusData, ink: Color, back: () -> Unit,
    termStart: LocalDate? = null, open: (String, JSONObject) -> Unit
) {
    val op = target.item
    val punches = op.kind == "punches"
    val look = LocalLook.current
    fun initial(name: String) = target.initial.optString(name,
        op.fields.firstOrNull { it.optString("key") == name }?.optString("initial").orEmpty())
    var period by remember(target) {
        val last = attendanceDate(initial("to")) ?: campusToday()
        val passedFrom = target.initial.optString("from").takeIf { it.isNotBlank() }?.let(::attendanceDate)
        val first = passedFrom?.takeIf { it <= last }
            ?: termStart?.takeIf { it <= last }
            ?: attendanceDate(initial("from"))?.takeIf { it <= last }
            ?: last.minusDays(6)
        mutableStateOf(AttendancePeriod(first, last))
    }
    var page by remember(target) { mutableIntStateOf(initial("page").toIntOrNull()?.takeIf { it in 1..10000 } ?: 1) }
    var edit by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var result by remember(data, target, period, page) { mutableStateOf<AttendancePage?>(null) }
    var loading by remember(data, target, period, page) { mutableStateOf(true) }
    var flagged by remember(data, target, period) { mutableStateOf(target.initial.optBoolean("flagged")) }
    val request = AttendanceRequest(period, page, reload)
    val semesterView = termStart != null && period.from == termStart
    LaunchedEffect(data, target, request) {
        // A restored scroll position belongs only to the page that opened the detail view.
        target.initial.remove("index")
        target.initial.remove("offset")
        loading = true
        result = if (op.kind == "attendance" && request.page == 1 && semesterView) {
            loadAllAttendance(data, op.kind, request.period)
        } else {
            loadAttendance(data, op.kind, request.period, request.page)
        }
        loading = false
    }
    val list = rememberSaveable(target, period, page, saver = LazyListState.Saver) {
        LazyListState(target.initial.optInt("index"), target.initial.optInt("offset"))
    }
    fun details(range: AttendancePeriod) {
        // Keep the course query and list position on this destination only. Punches start on page 1.
        target.initial.put("from", period.from.toString()).put("to", period.to.toString()).put("page", page)
            .put("index", list.firstVisibleItemIndex).put("offset", list.firstVisibleItemScrollOffset).put("flagged", flagged)
        open("punches", range.params())
    }
    Column(Modifier.fillMaxSize().padding(16.dp, 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LauncherIconButton(back, Modifier.skinPill()) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, if (punches) "返回" else "返回校园", tint = profileInk)
            }
            Text(op.title, Modifier.weight(1f), color = ink, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            LauncherIconButton({ reload++ }, Modifier.skinPill(), enabled = !loading) {
                Icon(Icons.Rounded.Refresh, "刷新", tint = look.accent)
            }
        }
        Row(Modifier.fillMaxWidth().skinPanel(strong = true).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            val dateGuide = if (punches) Modifier.guideTarget("academic.punches.1")
                else Modifier.guideTarget("academic.attendance.1")
            Row(Modifier.weight(1f).then(dateGuide).clickable(onClickLabel = "选择日期") { edit = true }.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(Icons.Rounded.DateRange, "选择日期", Modifier.size(19.dp), tint = look.accent)
                val periodCaption = if (!punches && termStart != null && period.from == termStart) {
                    "本学期 · ${period.caption()}"
                } else period.caption()
                Text(periodCaption, color = profileInk, fontWeight = FontWeight.Medium, fontSize = 14.sp)
            }
            if (!punches) LauncherTextButton({ details(period) }, Modifier.guideTarget("academic.records.1")) {
                Text("查看打卡明细", color = look.accent)
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = look.accent, trackColor = look.mist)
        val current = result ?: return@Column
        val rows = current.rows
        var focus by remember(current) { mutableIntStateOf(-1) }
        val day = current.days.getOrNull(focus)
        var dayRetry by remember(current, day) { mutableIntStateOf(0) }
        var sameDay by remember(current, day, dayRetry) { mutableStateOf<AttendancePage?>(null) }
        LaunchedEffect(data, current, day, dayRetry) {
            if (day != null) sameDay = loadAttendance(data, "punches", AttendancePeriod(day, day), 1)
        }
        val count = rows?.count { it.flagged } ?: 0
        val normalCount = rows?.count { it.status == "出勤" || it.status == "正常" } ?: 0
        val otherCount = rows?.let { (it.size - count - normalCount).coerceAtLeast(0) } ?: 0
        var groupByCourse by rememberSaveable(target, period) { mutableStateOf(false) }
        var expandedCourse by remember(current, groupByCourse) { mutableStateOf<String?>(null) }
        // Keep the filter actionable even if this page has no flagged records.
        val onlyIssues = flagged && !rows.isNullOrEmpty()
        val indices = current.cards.indices
            .filter { i -> !onlyIssues || rows?.getOrNull(i)?.flagged == true }
            .sortedBy { i -> if (rows?.getOrNull(i)?.flagged == true) 0 else 1 }
        val courseGroups = remember(rows, indices, groupByCourse) {
            if (!groupByCourse || rows == null) emptyList()
            else indices.groupBy { rows[it].title }
                .entries
                .map { (course, idxs) ->
                    val issues = idxs.count { rows[it].flagged }
                    val ok = idxs.count { rows[it].status == "出勤" || rows[it].status == "正常" }
                    Triple(course, idxs, ok to issues)
                }
                .sortedWith(compareByDescending<Triple<String, List<Int>, Pair<Int, Int>>> { it.third.second }
                    .thenByDescending { it.second.size })
        }
        LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (punches) item {
                Text("打卡记录仅供核对，出勤结果以课程考勤为准。", color = ink, fontSize = 13.sp)
            }
            if (current.problem != null) item {
                LauncherCard {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(current.problem, Modifier.weight(1f))
                        LauncherTextButton({ reload++ }, enabled = !loading) { Text("重试") }
                    }
                }
            } else if (current.cards.isEmpty()) item {
                LauncherCard { Text(if (punches) "本页暂无打卡记录" else "本页暂无课程考勤记录", Modifier.padding(16.dp)) }
            }
            if (!punches && rows != null && rows.isNotEmpty()) item {
                LauncherCard {
                    Column(
                        Modifier.fillMaxWidth().skinPanel(strong = true).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.FactCheck, null, tint = look.accent, modifier = Modifier.size(20.dp))
                            Text(
                                if (termStart != null && period.from == termStart) "本学期考勤总览" else "所选时段考勤总览",
                                color = profileInk, fontWeight = FontWeight.Bold, fontSize = 16.sp
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AttendanceStat("总记录", "${rows.size} 条", look.accent, Modifier.weight(1f))
                            AttendanceStat("正常", "$normalCount 条", Color(0xFF129A77), Modifier.weight(1f))
                            AttendanceStat("异常", "$count 条", if (count > 0) MaterialTheme.colorScheme.error else profileMuted, Modifier.weight(1f))
                            if (otherCount > 0) AttendanceStat("其他", "$otherCount 条", profileMuted, Modifier.weight(1f))
                        }
                        if (count > 0) {
                            Text("异常考勤已置顶，可点「只看异常」单独查看。", color = profileMuted, fontSize = 12.sp)
                        } else if (rows.isNotEmpty()) {
                            Text("当前学期全勤，暂无异常考勤记录。", color = Color(0xFF129A77), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                        if (rows.size > 1) {
                            Row(
                                Modifier.fillMaxWidth().skinPanel(androidx.compose.foundation.shape.CircleShape, print = false).padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                listOf(false to "按时间明细", true to "按课程汇总").forEach { (grouped, label) ->
                                    val active = groupByCourse == grouped
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .clip(androidx.compose.foundation.shape.CircleShape)
                                            .then(if (active) Modifier.background(look.accent, androidx.compose.foundation.shape.CircleShape) else Modifier)
                                            .clickable { groupByCourse = grouped }
                                            .padding(vertical = 7.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            label,
                                            color = if (active) look.onAccent else profileInk.copy(alpha = 0.8f),
                                            fontSize = 12.sp,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (count > 0 || onlyIssues) item {
                Row(Modifier.fillMaxWidth().skinPanel().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when {
                            punches -> "本页 $count 条无效打卡"
                            semesterView -> "共 $count 条异常考勤"
                            else -> "本页 $count 条异常考勤"
                        },
                        Modifier.weight(1f), color = profileInk, fontWeight = FontWeight.SemiBold)
                    LauncherTextButton({ flagged = !flagged }) { Text(if (onlyIssues) "显示全部" else "只看异常") }
                }
            }
            if (groupByCourse && !punches && rows != null) {
                items(courseGroups, key = { it.first }) { (courseName, idxs, stats) ->
                    val (okCount, issueCount) = stats
                    val isExpanded = expandedCourse == courseName
                    val badgeColor = if (issueCount > 0) MaterialTheme.colorScheme.error else Color(0xFF129A77)
                    LauncherCard {
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { expandedCourse = if (isExpanded) null else courseName }
                                    .padding(horizontal = 14.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(courseName, color = profileInk, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    Text("共 ${idxs.size} 次课 · 正常 $okCount 次", color = profileMuted, fontSize = 12.sp)
                                }
                                Box(
                                    Modifier
                                        .clip(androidx.compose.foundation.shape.CircleShape)
                                        .background(badgeColor.copy(alpha = 0.14f))
                                        .padding(horizontal = 9.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        if (issueCount > 0) "异常 $issueCount 次" else "全勤",
                                        color = badgeColor,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Icon(
                                    if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    null,
                                    tint = profileMuted
                                )
                            }
                            if (isExpanded) {
                                HorizontalDivider(color = profileMuted.copy(alpha = 0.12f))
                                idxs.forEachIndexed { pos, idx ->
                                    if (pos > 0) HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = profileMuted.copy(alpha = 0.08f))
                                    val preview = rows[idx]
                                    val card = current.cards[idx]
                                    AttendanceResult(preview) {
                                        OperationCardContent(card, open)
                                    }
                                }
                            }
                        }
                    }
                }
            } else items(indices, key = { it }) { index ->
                val card = current.cards[index]
                val preview = rows?.get(index)
                LauncherCard {
                    if (preview == null) OperationCardContent(card, open)
                    else AttendanceResult(preview) {
                        current.days.getOrNull(index)?.let { date ->
                            LauncherTextButton({ focus = if (focus == index) -1 else index }, Modifier.fillMaxWidth()) {
                                Text(if (focus == index) "收起当日打卡" else "核对当日打卡 · ${date.monthValue}月${date.dayOfMonth}日")
                            }
                            if (focus == index) {
                                SameDayPunches(sameDay, { dayRetry++ }) { details(AttendancePeriod(date, date)) }
                            }
                        }
                        OperationCardContent(card, open)
                    }
                }
            }
            if (current.cards.isNotEmpty() && current.total != null) item {
                Text("共 ${current.total} 条记录", Modifier.padding(8.dp), color = ink, fontSize = 13.sp)
            }
            if (page > 1 || current.more) item {
                Row(Modifier.fillMaxWidth().skinPanel(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly) {
                    LauncherTextButton({ page-- }, enabled = page > 1 && !loading) { Text("上一页") }
                    Text("第 $page 页", color = profileInk)
                    LauncherTextButton({ page++ }, enabled = current.more && !loading) { Text("下一页") }
                }
            }
        }
    }
    if (edit) AttendanceDates(period, termStart, { edit = false }) { next ->
        edit = false
        if (next == period) {
            if (!loading) reload++
        } else {
            target.initial.remove("flagged")
            period = next
            page = 1
        }
    }
}

// A calendar day can contain several classes. Show every punch on that day without
// assigning a device event to a particular course or revising its official status.
@Composable
private fun SameDayPunches(page: AttendancePage?, retry: () -> Unit, all: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        val entries = page?.rows
        when {
            page == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            page.problem != null -> {
                Text(page.problem, color = profileMuted)
                LauncherTextButton(retry) { Text("重试") }
            }
            entries == null && page.cards.isNotEmpty() -> LauncherTextButton(all) { Text("查看当天原始明细") }
            entries.isNullOrEmpty() -> Text("当日暂无打卡记录", color = profileMuted)
            else -> {
                Text("同日打卡仅供核对，出勤结果以课程考勤为准。", color = profileMuted, fontSize = 12.sp)
                entries.forEach { entry ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(entry.title, color = profileInk, fontWeight = FontWeight.Medium)
                            Text(entry.place, color = profileMuted, fontSize = 13.sp)
                        }
                        Text(entry.status.orEmpty(), color = if (entry.flagged) MaterialTheme.colorScheme.error else profileMuted)
                    }
                }
                LauncherTextButton(all) { Text(if (page.more) "查看当天全部打卡" else "查看当天原始明细") }
            }
        }
    }
}

@Composable
private fun AttendanceDates(
    initial: AttendancePeriod, termStart: LocalDate?, close: () -> Unit,
    apply: (AttendancePeriod) -> Unit
) {
    var from by remember { mutableStateOf(initial.from) }
    var to by remember { mutableStateOf(initial.to) }
    var pick by remember { mutableStateOf<String?>(null) }
    LauncherSheet("选择日期", close) {
        val today = campusToday()
        val quick = buildList {
            if (termStart != null && termStart <= today) add("本学期" to (termStart to today))
            add("今天" to (today to today))
            add("近 7 天" to (today.minusDays(6) to today))
            add("近 30 天" to (today.minusDays(29) to today))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            quick.forEach { (label, range) ->
                LauncherTextButton(
                    { from = range.first; to = range.second },
                    modifier = Modifier.weight(1f)
                ) { Text(label, fontSize = 12.sp, maxLines = 1) }
            }
        }
        val format = DateTimeFormatter.ofPattern("yyyy年M月d日")
        listOf("开始日期" to from, "结束日期" to to).forEach { (label, day) ->
            Row(Modifier.fillMaxWidth().skinPanel().clickable { pick = label }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), color = profileMuted)
                Text(day.format(format), color = profileInk, fontWeight = FontWeight.Medium)
                Icon(Icons.Rounded.ChevronRight, null, tint = profileMuted)
            }
        }
        if (from > to) Text("结束日期不能早于开始日期", color = MaterialTheme.colorScheme.error)
        LauncherButton({ apply(AttendancePeriod(from, to)) }, Modifier.fillMaxWidth(), enabled = from <= to) { Text("查询") }
    }
    pick?.let { label ->
        CourseDatePicker(if (label == "开始日期") from else to, { pick = null }) {
            if (label == "开始日期") from = it else to = it
            pick = null
        }
    }
}

@Composable
private fun AttendanceStat(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(10.dp)).background(color.copy(alpha = 0.10f))
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(label, color = profileMuted, fontSize = 11.sp, maxLines = 1)
        Text(value, color = color, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
    }
}
