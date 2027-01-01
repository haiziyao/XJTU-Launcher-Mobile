package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

@Composable
internal fun AttendanceHub(
    target: Destination, data: CampusData, ink: Color, back: () -> Unit,
    open: (String, JSONObject) -> Unit
) {
    val op = target.item
    val punches = op.kind == "punches"
    val look = LocalLook.current
    fun initial(name: String) = target.initial.optString(name,
        op.fields.firstOrNull { it.optString("key") == name }?.optString("initial").orEmpty())
    var period by remember(target) {
        val last = attendanceDate(initial("to")) ?: campusToday()
        val first = attendanceDate(initial("from"))?.takeIf { it <= last } ?: last.minusDays(6)
        mutableStateOf(AttendancePeriod(first, last))
    }
    var page by remember(target) { mutableIntStateOf(initial("page").toIntOrNull()?.takeIf { it in 1..10000 } ?: 1) }
    var edit by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var result by remember(data, target, period, page) { mutableStateOf<AttendancePage?>(null) }
    var loading by remember(data, target, period, page) { mutableStateOf(true) }
    var flagged by remember(data, target, period) { mutableStateOf(target.initial.optBoolean("flagged")) }
    val request = AttendanceRequest(period, page, reload)
    LaunchedEffect(data, target, request) {
        // A restored scroll position belongs only to the page that opened the detail view.
        target.initial.remove("index")
        target.initial.remove("offset")
        loading = true
        result = loadAttendance(data, op.kind, request.period, request.page)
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
                Text(period.caption(), color = profileInk, fontWeight = FontWeight.Medium, fontSize = 14.sp)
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
        // Keep the filter actionable even if this page has no flagged records.
        val onlyIssues = flagged && !rows.isNullOrEmpty()
        val indices = current.cards.indices.filter { i -> !onlyIssues || rows?.get(i)?.flagged == true }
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
            if (count > 0 || onlyIssues) item {
                Row(Modifier.fillMaxWidth().skinPanel().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (punches) "本页 $count 条无效打卡" else "本页 $count 条异常考勤",
                        Modifier.weight(1f), color = profileInk, fontWeight = FontWeight.SemiBold)
                    LauncherTextButton({ flagged = !flagged }) { Text(if (onlyIssues) "显示全部" else "只看异常") }
                }
            }
            items(indices, key = { it }) { index ->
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
    if (edit) AttendanceDates(period, { edit = false }) { next ->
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
private fun AttendanceDates(initial: AttendancePeriod, close: () -> Unit, apply: (AttendancePeriod) -> Unit) {
    var from by remember { mutableStateOf(initial.from) }
    var to by remember { mutableStateOf(initial.to) }
    var pick by remember { mutableStateOf<String?>(null) }
    LauncherSheet("选择日期", close) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf(1 to "今天", 7 to "近 7 天", 30 to "近 30 天").forEach { (count, label) ->
                LauncherTextButton({ to = campusToday(); from = to.minusDays(count - 1L) }) { Text(label) }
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
