package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import cn.xjtu.launcher.diagnostics.Fault
import cn.xjtu.launcher.feature.schedule.CourseDatePicker
import cn.xjtu.launcher.guides.guideTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class BusStop(val name: String?, val time: String?, val remark: String? = null)

internal data class BusRun(
    val line: String?, val stops: List<BusStop>, val remaining: Int?, val card: JSONObject?
) {
    val direction = if (stops.firstOrNull()?.name != null && stops.lastOrNull()?.name != null)
        "${stops.first().name} → ${stops.last().name}" else line
}

private fun JSONObject.busText(vararg keys: String): String? = keys.firstNotNullOfOrNull { key ->
    (opt(key) as? String)?.trim()?.takeUnless { it.isEmpty() || it == "-" || it.equals("null", true) }
}

private val busClock = Regex("""([01]?\d|2[0-3]):([0-5]\d)(?::00)?""")
private fun String.busTime() = busClock.matchEntire(this)?.let {
    it.groupValues[1].padStart(2, '0') + ":" + it.groupValues[2]
} ?: this

// Only explicit endpoint fields define the direction. Never infer times from travel distances.
private fun JSONObject.busStops(): List<BusStop> {
    val from = busText("departureStation", "startStation", "from")
    val to = busText("arrivalStation", "endStation", "to")
    val via = mutableListOf<BusStop>()
    val rows = optJSONArray("stations") ?: optJSONArray("wayStationTimes")
    if (rows != null) for (i in 0 until rows.length()) {
        val stop = rows.optJSONObject(i) ?: continue
        val name = stop.busText("wayStation", "stationName", "name") ?: continue
        via.add(BusStop(name, stop.busText("wayStationTime", "time")?.busTime(), stop.busText("remark")))
    }
    if (via.isEmpty()) busText("wayStation")?.let { via.add(BusStop(it, null)) }
    // Some station arrays include the endpoints. Only merge an exact boundary match.
    val first = if (from != null && via.firstOrNull()?.name == from) via.removeAt(0) else null
    val last = if (to != null && via.lastOrNull()?.name == to) via.removeAt(via.lastIndex) else null
    val departure = busText("runTime", "departureTime", "departTime", "busTime")?.busTime() ?: first?.time
    val arrival = busText("arrivalTime")?.busTime() ?: last?.time
    if (from == null && to == null && via.isEmpty() && departure == null && arrival == null) return emptyList()
    return listOf(BusStop(from, departure, first?.remark)) + via + BusStop(to, arrival, last?.remark)
}

internal fun busRuns(reply: JSONObject): List<BusRun> {
    val data = reply.optJSONArray("data")
    val cards = reply.optJSONArray("cards")
    val count = data?.length() ?: cards?.length() ?: error("缺少班次列表")
    return List(count) { i ->
        val row = data?.optJSONObject(i)
        val card = cards?.takeIf { it.length() == count }?.optJSONObject(i)
        fun seats(key: String) = row?.opt(key)?.toString()?.toIntOrNull()?.takeIf { it >= 0 }
        val total = seats("seatCount")
        val used = seats("usedSeatCount")
        val left = seats("remain") ?: if (total != null && used != null && used <= total) total - used else null
        BusRun(row?.busText("lineName", "routeName", "runPlanName"), row?.busStops().orEmpty(), left, card)
    }.sortedBy { it.stops.firstOrNull()?.time?.takeIf(busClock::matches) ?: "99:99" }
}

@Composable
internal fun BusLinesPage(
    target: Destination, data: CampusData, ink: Color, back: () -> Unit, open: (String, JSONObject) -> Unit
) {
    val today = campusNow().campusTime().toLocalDate()
    var picked by remember(target) {
        mutableStateOf(runCatching { LocalDate.parse(target.initial.getString("date")) }.getOrNull()
            ?.takeIf { it.year in 1900..2200 })
    }
    val day = picked ?: today
    val tomorrow = today.plusDays(1)
    val dateText = remember(day) { day.format(DateTimeFormatter.ofPattern("M月d日 E", Locale.CHINA)) }
    var calendar by remember { mutableStateOf(false) }
    var retry by remember(day) { mutableIntStateOf(0) }
    var result by remember(target, data, day) { mutableStateOf<List<BusRun>?>(null) }
    var error by remember(target, data, day) { mutableStateOf<String?>(null) }
    var direction by remember(target, data) { mutableStateOf(target.initial.busText("direction")) }
    val directions = remember(result) { result.orEmpty().mapNotNull { it.direction }.distinct() }
    val shown = remember(direction, result) { result.orEmpty().filter { direction == null || it.direction == direction } }
    val loading = result == null && error == null
    val look = LocalLook.current

    fun choose(date: LocalDate?) {
        picked = date
        if (date == null) target.initial.remove("date") else target.initial.put("date", date.toString())
        calendar = false
    }
    fun filterBy(label: String?) {
        direction = label
        // Only the date goes to the service. Keep the local filter when returning from bookings.
        if (label == null) target.initial.remove("direction") else target.initial.put("direction", label)
    }
    LaunchedEffect(target, data, day, retry) {
        error = null
        result = null
        try {
            val reply = data.operation("busLines", JSONObject().put("date", day.toString()), retry > 0)
            ensureActive()
            if (reply.optString("status") == "ok") result = busRuns(reply)
            else error = operationProblem(reply)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { error = Fault.CampusParse.report() }
    }
    if (calendar) CourseDatePicker(day, { calendar = false }) { choose(it) }
    Column(Modifier.fillMaxSize().padding(horizontal = Spacing.page)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LauncherIconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回校园", tint = ink) }
            Text(target.item.title, Modifier.weight(1f), color = ink, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            LauncherIconButton({ retry++ }, enabled = !loading) { Icon(Icons.Rounded.Refresh, "刷新", tint = ink) }
        }
        key(day) {
            LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = Spacing.content),
                verticalArrangement = Arrangement.spacedBy(Spacing.content)) {
                item {
                    LauncherCard {
                        Column(Modifier.padding(horizontal = Spacing.content, vertical = Spacing.related)) {
                            Row(Modifier.fillMaxWidth().guideTarget("life.bus.1").horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically) {
                                CampusFilter("今天", day == today) { choose(null) }
                                CampusFilter("明天", day == tomorrow) { choose(tomorrow) }
                                LauncherTextButton({ calendar = true }) {
                                    Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("日历")
                                }
                            }
                            if (directions.size > 1 || (direction != null && directions.isNotEmpty())) {
                                val selected = directions.indexOfFirst { it == direction } + 1
                                val scroll = rememberLazyListState(selected)
                                LaunchedEffect(directions, selected) {
                                    val layout = scroll.layoutInfo
                                    val chip = layout.visibleItemsInfo.firstOrNull { it.index == selected }
                                    if (chip == null || chip.offset < layout.viewportStartOffset ||
                                        chip.offset + chip.size > layout.viewportEndOffset) scroll.scrollToItem(selected)
                                }
                                LazyRow(Modifier.fillMaxWidth().guideTarget("life.bus.2"), state = scroll) {
                                    item { CampusFilter("全部线路", direction == null) { filterBy(null) } }
                                    items(directions) { label ->
                                        CampusFilter(label, direction == label) { filterBy(label) }
                                    }
                                }
                            }
                            Text(dateText + if (result != null) "  ·  ${shown.size} 班" else "",
                                Modifier.padding(horizontal = 10.dp, vertical = 6.dp), color = profileMuted, fontSize = 14.sp)
                        }
                    }
                }
                if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth(), color = look.accent, trackColor = look.mist) }
                error?.let { message ->
                    item {
                        LauncherCard {
                            Column(Modifier.padding(Spacing.page)) {
                                Text(message)
                                LauncherTextButton({ retry++ }) { Text("重试") }
                            }
                        }
                    }
                }
                if (result != null && shown.isEmpty()) item {
                    LauncherCard {
                        Column(Modifier.padding(Spacing.page)) {
                            if (result.isNullOrEmpty()) Text("当天暂无校车班次，可以换一天查看。")
                            else {
                                Text("当天未列出「$direction」的班次。")
                                LauncherTextButton({ filterBy(null) }) { Text("查看全部线路") }
                            }
                        }
                    }
                }
                items(shown) { run -> BusRunCard(run, open) }
                item { RelatedServices(target.item, mapOf("date" to day.toString()), open) }
            }
        }
    }
}

@Composable
private fun BusRunCard(run: BusRun, open: (String, JSONObject) -> Unit) {
    val accent = LocalLook.current.accent
    val original = run.card?.takeIf { it.busText("title", "text") != null || (it.optJSONArray("links")?.length() ?: 0) > 0 }
    if (run.stops.isEmpty() && original != null) {
        OperationResultCard(original, open)
        return
    }
    var details by remember(run) { mutableStateOf(false) }
    LauncherCard {
        Column(Modifier.padding(Spacing.page)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
                Icon(Icons.Rounded.DirectionsBus, null, Modifier.size(19.dp), tint = accent)
                Text(run.line ?: "校车班次", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                run.remaining?.let { Text("余 ${it} 座", fontSize = 13.sp, color = profileMuted) }
            }
            if (run.stops.isEmpty()) {
                Text("未提供站点和时间", Modifier.padding(top = Spacing.related), color = profileMuted, fontSize = 14.sp)
            } else if (details) {
                Text("线路示意 · 按校方站序", Modifier.padding(vertical = Spacing.related), color = profileMuted, fontSize = 12.sp)
            }
            run.stops.forEachIndexed { index, stop ->
                val first = index == 0
                val last = index == run.stops.lastIndex
                if (!details && !first && !last) return@forEachIndexed
                Row(Modifier.fillMaxWidth().heightIn(min = 42.dp).drawBehind {
                    val x = 8.dp.toPx()
                    val y = size.height / 2
                    drawLine(accent.copy(alpha = .46f), Offset(x, if (first) y else 0f),
                        Offset(x, if (last) y else size.height), strokeWidth = 2.dp.toPx())
                    drawCircle(accent, (if (first || last) 5.dp else 3.dp).toPx(), Offset(x, y))
                }.padding(start = 23.dp, top = 5.dp, bottom = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.related), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (first) "出发" else if (last) "到达" else "途经", color = profileMuted, fontSize = 13.sp)
                    Column(Modifier.weight(1f)) {
                        Text(stop.name ?: "站名未提供", fontWeight = if (first || last) FontWeight.Medium else FontWeight.Normal)
                        if (details) stop.remark?.let { Text(it, color = profileMuted, fontSize = 12.sp) }
                    }
                    if (stop.time != null) Text(stop.time, Modifier.widthIn(max = 100.dp), color = accent,
                        fontSize = if (first) 20.sp else 16.sp, fontWeight = FontWeight.SemiBold)
                    else if (first || last) Text("时间未提供", Modifier.widthIn(max = 100.dp), fontSize = 12.sp, color = profileMuted)
                }
            }
            if (original != null || run.stops.size > 2 || run.stops.any { it.remark != null }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LauncherTextButton({ details = !details }) { Text(if (details) "收起详情" else "班次详情") }
                    if (!details && run.stops.size > 2) {
                        Text("含途经站", color = profileMuted, fontSize = 13.sp)
                    }
                }
                if (details && original != null) OperationCardContent(original, open)
            }
        }
    }
}

// The portal returns 20 pending bookings per page. A total alone does not prove an empty list.
internal data class BusBookingResults(
    val current: Int, val total: Long, val records: List<JSONObject>?, val more: Boolean
)

internal fun busBookingResults(reply: JSONObject, requested: Int): BusBookingResults {
    val body = reply.getJSONObject("data")
    val current = body.optInt("current", requested)
    val total = body.getLong("total")
    require(current in 1..10000 && total >= 0)
    val rows = if (body.isNull("records")) null else body.getJSONArray("records")
    val count = rows?.length() ?: 0
    val cards = reply.getJSONArray("cards").objects()
    // The generic presenter prepends its page/total summary. Keep every actionable card.
    val records = if (cards.size == count + 1 && cards.first().optJSONArray("links")?.length() == 0)
        cards.drop(1) else cards
    require(records.size >= count)
    val more = current == requested && current < 10000 && count > 0 && current * 20L < total
    return BusBookingResults(current, total, records.takeUnless { rows == null && it.isEmpty() }, more)
}

@Composable
internal fun BusBookingsPage(
    target: Destination, data: CampusData, ink: Color, back: () -> Unit, open: (String, JSONObject) -> Unit
) = key(target, data) {
    var page by remember { mutableIntStateOf(target.initial.optInt("page", 1).coerceIn(1, 10000)) }
    var refresh by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<BusBookingResults?>(null) }
    var problem by remember(page, refresh) { mutableStateOf<String?>(null) }
    var loading by remember(page, refresh) { mutableStateOf(true) }
    val current = result?.current ?: page
    val look = LocalLook.current
    LaunchedEffect(page, refresh) {
        try {
            val reply = data.operation("busBookings", JSONObject().put("page", page), force = refresh > 0)
            ensureActive()
            if (reply.optString("status") == "ok") {
                val loaded = busBookingResults(reply, page)
                target.initial.put("page", loaded.current)
                result = loaded
            } else {
                // Only transient transport failures may leave the last verified page visible.
                val transient = when (reply.optString("code")) {
                    "Http" -> reply.optInt("httpStatus") in 500..599
                    "Network" -> true
                    else -> false
                }
                if (!transient) result = null
                problem = operationProblem(reply)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: org.json.JSONException) { result = null; problem = Fault.CampusParse.report() }
        catch (_: IllegalArgumentException) { result = null; problem = Fault.CampusParse.report() }
        catch (_: Exception) { result = null; problem = messageFor("Unavailable") }
        finally { loading = false }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = Spacing.page)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LauncherIconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = ink) }
            Text(target.item.title, Modifier.weight(1f), color = ink, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            LauncherIconButton({ page = current; refresh++ }, enabled = !loading) {
                Icon(Icons.Rounded.Refresh, "刷新", tint = ink)
            }
        }
        key(current) {
            LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = Spacing.content),
                verticalArrangement = Arrangement.spacedBy(Spacing.content)) {
                result?.let { loaded ->
                    if (loaded.total > 0) item {
                        Text("待乘车预约 · 共 ${loaded.total} 条", Modifier.padding(horizontal = Spacing.related),
                            color = ink, fontWeight = FontWeight.SemiBold)
                    }
                    if (loaded.records.isNullOrEmpty()) item {
                        val message = when {
                            loaded.total == 0L -> "暂无待乘车预约"
                            loaded.records == null -> "学校仅返回了预约总数，暂时无法查看明细。"
                            else -> "本页没有预约记录"
                        }
                        LauncherCard { Text(message, Modifier.padding(Spacing.page)) }
                    }
                    items(loaded.records.orEmpty()) { card -> OperationResultCard(card, open) }
                }
                if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth(), color = look.accent, trackColor = look.mist) }
                problem?.let { message ->
                    item {
                        LauncherCard {
                            Column(Modifier.padding(Spacing.page)) {
                                Text(message)
                                if (result != null) {
                                    Text("仍显示第 ${current} 页上次读取的记录。", color = profileMuted)
                                }
                                LauncherTextButton({ refresh++ }) {
                                    Text(if (result != null && page != current) "重试第 ${page} 页" else "重试")
                                }
                            }
                        }
                    }
                }
                if (current > 1 || result?.more == true) item {
                    LauncherCard {
                        Row(Modifier.fillMaxWidth().guideTarget("life.bookings.1"),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                            LauncherTextButton({ page = current - 1 },
                                enabled = !loading && current > 1 && current - 1 != page) { Text("上一页") }
                            Text("第 ${current} 页", fontSize = 14.sp)
                            LauncherTextButton({ page = current + 1 },
                                enabled = !loading && result?.more == true && current + 1 != page) { Text("下一页") }
                        }
                    }
                }
                item { RelatedServices(target.item, emptyMap(), open) }
            }
        }
    }
}
