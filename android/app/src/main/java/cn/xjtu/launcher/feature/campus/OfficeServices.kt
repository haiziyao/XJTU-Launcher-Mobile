package cn.xjtu.launcher.feature.campus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.data.messageFor
import cn.xjtu.launcher.data.campusToday
import cn.xjtu.launcher.feature.schedule.CourseDatePicker
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import cn.xjtu.launcher.diagnostics.Fault
import cn.xjtu.launcher.guides.guideTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject

internal val officeQueries = mapOf(
    "tasks" to "待办", "agenda" to "日程", "taskCounts" to "统计", "overdue" to "提醒",
    "messages" to "收件箱", "history" to "历史消息", "unread" to "未读数",
    "myServices" to "找服务", "categories" to "看分类", "reservations" to "查预约",
    "leavePreview" to "请假条件", "leaveHistory" to "我的记录", "leaveWindow" to "开放时间"
)

private data class OfficeQuery(
    val kind: String, val page: Int = 1, val filter: String = "", val type: String = "personal"
) {
    val filterKey get() = when (kind) {
        "myServices" -> "keyword"
        "leaveHistory" -> "status"
        else -> null
    }

    fun parameters(paged: Boolean) = JSONObject().also { params ->
        if (paged) params.put("page", page)
        if (kind == "leavePreview") params.put("type", type)
        if (filter.isNotBlank()) filterKey?.let { params.put(it, filter) }
    }
}

private data class OfficePage(
    val cards: List<JSONObject> = emptyList(), val more: Boolean = false,
    val problem: String? = null, val count: Long? = null,
    val leaveStatuses: List<String> = emptyList(), val emptyRecords: Boolean = false
)

private val officeLabels = mapOf(
    "leaveId" to "请假记录编号", "leaveType" to "请假类型", "leaveStatus" to "审批状态",
    "beginTime" to "开始时间", "startTime" to "开始时间", "endTime" to "结束时间",
    "messageId" to "消息编号", "msgId" to "消息编号", "read" to "已读", "todos" to "门户待办",
    "apps" to "按应用统计", "other" to "其他待办", "count" to "数量"
)

private fun officeCard(card: JSONObject, kind: String): JSONObject {
    val text = card.optString("text").lines().mapNotNull { line ->
        val key = line.substringBefore("  ")
        val value = line.substringAfter("  ", "").trim()
        if (kind in setOf("categories", "myServices") && (key == "编号" || key == "id") &&
            (value.length >= 16 || value.all { it.isLetterOrDigit() && it.code < 128 })
        ) {
            return@mapNotNull null
        }
        val label = if ((key == "count" || key == "数量") && kind == "unread") "未读消息" else officeLabels[key]
        if (label == null || "  " !in line) line else label + line.removePrefix(key)
    }.joinToString("\n")
    return JSONObject().put("title", card.optString("title")).put("text", text)
        .put("links", card.getJSONArray("links"))
}

// Keep the human-readable selection in navigation only. Do not copy a message
// body, a leave reason or a record ID into the title or mutate the bridge reply.
private fun officeLink(card: JSONObject, kind: String, params: JSONObject): JSONObject {
    if (kind !in setOf("openMessage", "withdrawLeave", "cancelLeave")) return params
    val title = card.optString("title").trim().takeIf { it.isNotEmpty() }
    val context = if (kind == "openMessage") title ?: "校园消息" else {
        val lines = card.optString("text").lines()
        fun value(label: String) = lines.firstOrNull { it.startsWith("$label  ") }
            ?.substringAfter("  ")?.trim()?.takeIf { it.isNotEmpty() }
        listOfNotNull(title ?: value("假别") ?: value("请假类型") ?: "请假记录", value("开始时间"), value("审批状态"))
            .distinct().joinToString(" · ")
    }
    return JSONObject(params.toString()).put("_context", context)
}

// Offer only status labels the service has actually returned, never a guessed
// translation of a numeric state. Send the selected string back unchanged.
private fun leaveStatus(value: Any?) = (value as? String)?.takeIf {
    it != "全部" && it == it.trim() && it.any(Char::isLetter) && it.none(Char::isISOControl)
}

// Link only an unambiguous leave record to its own confirmation form. Numeric status
// codes, nested summaries and generic IDs have no documented meaning here.
private fun attachLeaveAction(card: JSONObject, row: JSONObject, writes: Set<String>) {
    // The current bridge supplies the link. Only older cards need this fallback.
    if (card.getJSONArray("links").length() != 0) return
    val raw = row.opt("leaveId")
    if (raw !is Number && raw !is String) return
    if (raw is Number && (raw.toString().toLongOrNull() ?: 0L) <= 0L) return
    val id = raw.toString().trim().takeIf { it.isNotEmpty() && !it.any(Char::isISOControl) } ?: return
    val status = row.optString("leaveStatus")
    val kind = when (status) {
        "待审批", "待审核", "审批中" -> "withdrawLeave"
        "待销假" -> "cancelLeave"
        else -> return
    }
    val lines = card.optString("text").lines()
    if (kind !in writes || "请假记录编号  $id" !in lines || "审批状态  $status" !in lines) return
    val label = if (kind == "withdrawLeave") "核对撤回申请" else "核对销假"
    val link = JSONObject().put("kind", kind).put("label", label)
        .put("params", JSONObject().put("record", id))
    card.put("links", JSONArray().put(link))
}

private suspend fun officePage(
    data: CampusData, query: OfficeQuery, paged: Boolean, writes: Set<String>
): OfficePage {
    return try {
        val reply = data.operation(query.kind, query.parameters(paged))
        if (reply.optString("status") != "ok") return OfficePage(problem = operationProblem(reply))
        val body = reply.optJSONObject("data")
        val rows = reply.optJSONArray("data") ?: listOf("records", "items", "rows", "dataList", "list")
            .firstNotNullOfOrNull { body?.optJSONArray(it) }
        val cards = reply.getJSONArray("cards").objects().map { officeCard(it, query.kind) }
        val statuses = linkedSetOf<String>()
        if (query.kind == "leaveHistory" && rows != null) {
            val offset = cards.size - rows.length()
            repeat(rows.length()) { i ->
                val row = rows.optJSONObject(i) ?: return@repeat
                leaveStatus(row.opt("leaveStatus"))?.let { statuses.add(it) }
                if (offset in 0..1) attachLeaveAction(cards[i + offset], row, writes)
            }
        }
        val pages = body?.optLong("pages", -1) ?: -1L
        val total = body?.optLong("total", -1) ?: -1L
        val size = body?.optLong("pageSize", -1) ?: -1L
        val more = paged && query.page < 10000 && when {
            rows?.length() == 0 -> false
            pages >= 0 -> query.page < pages
            total >= 0 && size > 0 -> query.page * size < total
            else -> cards.isNotEmpty()
        }
        val count = when (query.kind) {
            "unread" -> body?.optLong("count", -1)
            "taskCounts" -> body?.optLong("todos", -1)
            else -> null
        }
        OfficePage(cards, more, count = count?.takeIf { it >= 0 }, leaveStatuses = statuses.toList(),
            emptyRecords = query.kind == "leaveHistory" && rows?.length() == 0)
    } catch (e: CancellationException) {
        throw e
    } catch (_: org.json.JSONException) {
        OfficePage(problem = Fault.CampusParse.report())
    } catch (_: Exception) {
        OfficePage(problem = messageFor("Unavailable"))
    }
}

@Composable
internal fun OfficeServices(
    target: Destination, data: CampusData, ink: Color, back: () -> Unit,
    open: (String, JSONObject) -> Unit
) {
    val menu = LocalServiceMenu.current
    val look = LocalLook.current
    val group = serviceGroups.first { target.item.kind in it.kinds }
    val available = remember(menu, target) {
        (menu + target.item).filter { it.group == target.item.group && it.kind in group.kinds }.associateBy { it.kind }
    }
    val views = group.kinds.filter { it in officeQueries && available[it]?.write == false }
    val start = target.initial
    var leaveStatuses by remember(target, data) {
        val saved = start.optJSONArray("_leaveStatuses")
        val labels = (0 until (saved?.length() ?: 0)).mapNotNull { leaveStatus(saved?.opt(it)) }
        mutableStateOf((labels + listOfNotNull(leaveStatus(start.opt("status")))).distinct())
    }
    var query by remember(target) {
        val kind = start.optString("_officeView").takeIf { it in views } ?: target.item.kind
        val filter = OfficeQuery(kind).filterKey?.let { start.optString(it) }.orEmpty()
        mutableStateOf(OfficeQuery(kind, start.optInt("page", 1).coerceIn(1, 10000),
            filter, if (start.optString("type") == "sick") "sick" else "personal"))
    }
    val current = available.getValue(query.kind)
    val paged = current.fields.any { it.optString("key") == "page" }
    var reload by remember(target) { mutableIntStateOf(0) }
    var result by remember(target, query) { mutableStateOf<OfficePage?>(null) }
    var loading by remember(target, query) { mutableStateOf(true) }
    val summaryKind = when (group.kinds.first()) {
        "tasks" -> "taskCounts"
        "messages" -> "unread"
        else -> null
    }?.takeIf { it in views }
    var summary by remember(target, data, reload) { mutableStateOf<OfficePage?>(null) }
    val list = rememberLazyListState()
    val focus = LocalFocusManager.current
    var searching by remember(target, query.kind) { mutableStateOf(false) }
    fun dismissSearch() {
        focus.clearFocus()
        searching = false
    }
    BackHandler(searching) { dismissSearch() }
    fun select(next: OfficeQuery) {
        dismissSearch()
        if (query == next) reload++ else query = next
    }
    fun selectView(kind: String) {
        query.filterKey?.let { start.put(it, query.filter) }
        val filter = OfficeQuery(kind).filterKey?.let { start.optString(it) }.orEmpty()
        select(OfficeQuery(kind, filter = filter, type = query.type))
    }
    // Only the local history entry holds browsing state. The next service receives its own fields.
    fun follow(kind: String, params: JSONObject) {
        start.put("_officeView", query.kind).put("page", query.page).put("type", query.type)
            .put("_row", list.firstVisibleItemIndex).put("_offset", list.firstVisibleItemScrollOffset)
        query.filterKey?.let { start.put(it, query.filter) }
        if (leaveStatuses.isNotEmpty()) start.put("_leaveStatuses", JSONArray(leaveStatuses))
        open(kind, params)
    }
    LaunchedEffect(target, data, query, reload) {
        loading = true
        val index = start.optInt("_row")
        val offset = start.optInt("_offset")
        start.remove("_row")
        start.remove("_offset")
        if (index == 0) list.scrollToItem(0)
        val cached = summary?.takeIf { it.problem == null && query.kind == summaryKind }
        val loaded = cached ?: officePage(data, query, paged, available.filterValues { it.write }.keys)
        ensureActive()
        if (query.kind == summaryKind) summary = loaded
        if (loaded.leaveStatuses.isNotEmpty()) leaveStatuses = (leaveStatuses + loaded.leaveStatuses).distinct()
        result = loaded
        loading = false
        if (index > 0 || offset > 0) list.scrollToItem(index, offset)
    }
    // Load counters only after the requested list succeeds. A failed or partial
    // count never hides the list or turns into a fabricated zero.
    val listReady = result != null && result?.problem == null && query.kind in setOf("tasks", "messages", "history")
    LaunchedEffect(target, data, summaryKind, reload, listReady) {
        if (summaryKind == null || !listReady) return@LaunchedEffect
        if (summary != null) return@LaunchedEffect
        val loaded = officePage(data, OfficeQuery(summaryKind), false, emptySet())
        ensureActive()
        summary = loaded
    }
    // Only the open tab participates. Filter and leave controls have their own anchors.
    val viewGuide = when (query.kind) {
        "tasks" -> Modifier.guideTarget("services.tasks.1")
        "agenda" -> Modifier.guideTarget("services.agenda.1")
        "taskCounts" -> Modifier.guideTarget("services.taskCounts.1")
        "overdue" -> Modifier.guideTarget("services.overdue.1")
        "messages" -> Modifier.guideTarget("services.messages.1")
        "history" -> Modifier.guideTarget("services.history.1")
        "unread" -> Modifier.guideTarget("services.unread.1")
        "categories" -> Modifier.guideTarget("services.categories.1")
        "reservations" -> Modifier.guideTarget("services.reservations.1")
        "leaveWindow" -> Modifier.guideTarget("services.leaveWindow.1")
        else -> Modifier
    }
    Column(Modifier.fillMaxSize().padding(horizontal = Spacing.page).imePadding(),
        verticalArrangement = Arrangement.spacedBy(Spacing.related)) {
        Row(Modifier.fillMaxWidth().padding(top = Spacing.related), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
            LauncherIconButton({ if (searching) dismissSearch() else back() }, Modifier.skinPill()) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, if (searching) "关闭搜索" else "返回", tint = profileInk)
            }
            if (searching) {
                OfficeSearch(query.filter) { keyword -> select(query.copy(page = 1, filter = keyword)) }
            } else {
                Text(group.title, Modifier.weight(1f).then(if (views.size == 1) viewGuide else Modifier),
                    color = ink, fontWeight = FontWeight.Bold, fontSize = 21.sp)
                if (query.kind == "myServices") LauncherIconButton({ searching = true },
                    Modifier.skinPill().guideTarget("services.myServices.1")) {
                    Icon(Icons.Rounded.Search, "搜索服务", tint = profileInk)
                }
                LauncherIconButton({ reload++ }, Modifier.skinPill(), enabled = !loading) {
                    Icon(Icons.Rounded.Refresh, "刷新", tint = look.accent)
                }
            }
        }
        if (views.size > 1) Row(Modifier.fillMaxWidth().skinPanel(strong = true).padding(4.dp).selectableGroup()) {
            views.forEach { kind ->
                val selected = kind == query.kind
                Box(Modifier.weight(1f).then(if (selected) viewGuide else Modifier)
                    .clip(rowShape).background(if (selected) look.accent else Color.Transparent)
                    .selectable(selected, role = Role.Tab) { if (!selected) selectView(kind) }
                    .heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                    val name = officeQueries.getValue(kind)
                    val count = summary?.count
                    val label = when {
                        count == null -> name
                        kind == "unread" -> "未读 $count"
                        kind == "tasks" -> "待办 $count"
                        else -> name
                    }
                    Text(label, color = if (selected) look.onAccent else profileInk, fontSize = 14.sp)
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = Spacing.section),
            verticalArrangement = Arrangement.spacedBy(Spacing.related)) {
            if (query.kind == "leaveHistory" && leaveStatuses.isNotEmpty()) item {
                LeaveStatusFilter(leaveStatuses, query.filter) { filter -> select(query.copy(page = 1, filter = filter)) }
            }
            if (query.kind == "leavePreview") item {
                LauncherCard {
                    Column(Modifier.padding(horizontal = Spacing.page, vertical = Spacing.related)) {
                        Row(Modifier.guideTarget("services.leavePreview.1"),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
                            for ((value, label) in listOf("personal" to "事假", "sick" to "病假"))
                                LauncherFilterChip(query.type == value, { select(query.copy(type = value)) }, { Text(label) })
                        }
                        Text("有证明材料时先上传，上传成功后可在回执中继续填写申请。", color = profileMuted, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
                            if (available["uploadLeave"]?.write == true) LauncherOutlinedButton({
                                follow("uploadLeave", JSONObject().put("_leaveType", query.type)
                                    .put("_context", if (query.type == "sick") "病假证明" else "事假证明"))
                            }) { Text("上传证明") }
                            if (available["applyLeave"]?.write == true) LauncherButton({
                                follow("applyLeave", JSONObject().put("type", query.type))
                            }) { Text("填写申请") }
                        }
                    }
                }
            }
            if (query.kind == "myServices" && query.filter.isNotBlank()) item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("与「${query.filter}」相关的服务", Modifier.weight(1f), color = ink,
                        fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    LauncherTextButton({ select(query.copy(page = 1, filter = "")) }) { Text("清除筛选") }
                }
            } else item {
                Text(when (query.kind) {
                    "overdue" -> "门户逾期提醒设置 · 仅供查看"
                    "messages", "history" -> current.title + " · 确认打开后可能标为已读"
                    "leaveHistory" -> "核对记录状态后再撤回申请或销假"
                    else -> current.title
                }, color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
            if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth(), color = look.accent, trackColor = look.mist) }
            val page = result
            if (page?.problem != null) item {
                LauncherCard {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(page.problem, Modifier.weight(1f))
                        LauncherTextButton({ reload++ }, enabled = !loading) { Text("重试") }
                    }
                }
            } else if (page != null && (page.cards.isEmpty() || page.emptyRecords)) item {
                LauncherCard {
                    Text(when {
                        query.kind == "leaveHistory" && query.page > 1 -> "本页没有请假记录，请返回上一页。"
                        query.kind == "leaveHistory" && query.filter.isNotBlank() -> "没有符合条件的请假记录，点「全部」清除筛选。"
                        query.kind == "leaveHistory" && "leavePreview" in views -> "暂无请假记录，可先在「请假条件」查看申请要求。"
                        query.kind == "myServices" && query.filter.isNotBlank() -> "没有匹配的服务，可以换个关键词或清除筛选。"
                        query.kind == "myServices" && "categories" in views -> "暂无可用服务，可在「看分类」浏览服务目录。"
                        query.kind == "messages" -> "收件箱暂无消息"
                        query.kind == "unread" -> "学校未返回未读消息数"
                        query.kind == "taskCounts" -> "学校未返回待办统计"
                        query.kind == "leaveWindow" -> "学校暂未提供请假开放时间"
                        query.kind == "overdue" -> "暂未查到逾期提醒设置"
                        query.kind == "reservations" -> "暂未查到办事预约"
                        query.filter.isBlank() -> "暂无" + current.title
                        else -> "没有符合条件的记录"
                    }, Modifier.padding(Spacing.page))
                }
            }
            items(page?.cards.orEmpty()) { card ->
                OperationResultCard(card) { kind, params -> follow(kind, officeLink(card, kind, params)) }
            }
            if (paged && (query.page > 1 || page?.more == true)) item {
                LauncherCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly) {
                        LauncherTextButton({ select(query.copy(page = query.page - 1)) }, enabled = !loading && query.page > 1) {
                            Text("上一页")
                        }
                        Text("第 ${query.page} 页", fontSize = 14.sp)
                        LauncherTextButton({ select(query.copy(page = query.page + 1)) }, enabled = !loading && page?.more == true) {
                            Text("下一页")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LeaveStatusFilter(labels: List<String>, selected: String, apply: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().guideTarget("services.leaveHistory.1"),
        horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
        LauncherFilterChip(selected.isEmpty(), { if (selected.isNotEmpty()) apply("") }, { Text("全部") })
        val scroll = rememberLazyListState(labels.indexOf(selected).coerceAtLeast(0))
        LazyRow(Modifier.weight(1f), state = scroll, horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
            items(labels, key = { it }) { label ->
                LauncherFilterChip(label == selected, { if (label != selected) apply(label) }, { Text(label) })
            }
        }
    }
}

@Composable
private fun RowScope.OfficeSearch(initial: String, apply: (String) -> Unit) {
    var text by remember(initial) { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    TextField(text, { text = it }, Modifier.weight(1f).skinPanel(print = false).focusRequester(focus),
        placeholder = { Text("搜索服务名称") }, singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { apply(text.trim()) }),
        trailingIcon = {
            if (text.isNotEmpty()) LauncherIconButton({ text = "" }) { Icon(Icons.Rounded.Close, "清空输入") }
        },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent
        ))
    LauncherIconButton({ apply(text.trim()) }, Modifier.skinPill()) {
        Icon(Icons.Rounded.Search, "搜索", tint = LocalLook.current.accent)
    }
    LaunchedEffect(focus) { focus.requestFocus() }
}

private val leaveTime = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(ResolverStyle.STRICT)

private fun parseLeaveTime(value: String?) = runCatching {
    LocalDateTime.parse(value.orEmpty().trim(), leaveTime)
}.getOrNull()

internal fun validateLeavePeriod(params: JSONObject) {
    val start = parseLeaveTime(params.optString("start"))
    val end = parseLeaveTime(params.optString("end"))
    require(start != null && end != null) { "请通过日历选择时间，或按年-月-日 时:分填写" }
    require(end > start) { "请假结束时间应晚于开始时间" }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LeaveDateField(key: String, values: Map<String, String>, enabled: Boolean, set: (String) -> Unit) {
    val value = values[key].orEmpty()
    val label = if (key == "start") "开始时间" else "结束时间"
    var calendar by remember { mutableStateOf(false) }
    var date by remember { mutableStateOf<LocalDate?>(null) }
    val initial = parseLeaveTime(value)
        ?: (if (key == "end") parseLeaveTime(values["start"])?.plusHours(1) else null)
        ?: campusToday().atTime(8, 0)
    OutlinedTextField(value, set, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
        label = { Text(label) }, placeholder = { Text("年-月-日 时:分") }, shape = rowShape,
        trailingIcon = {
            LauncherIconButton({ calendar = true }, enabled = enabled) {
                Icon(Icons.Rounded.DateRange, "选择" + label)
            }
        })
    if (calendar) CourseDatePicker(initial.toLocalDate().takeIf { it.year in 1900..2200 } ?: campusToday(),
        { calendar = false }) { day -> calendar = false; date = day }
    date?.let { day ->
        val clock = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { date = null }, containerColor = LocalLook.current.dialogSurface,
            title = { Text(label + " · " + day, fontSize = 18.sp) },
            text = { TimeInput(state = clock) },
            confirmButton = {
                LauncherTextButton({
                    set(day.atTime(clock.hour, clock.minute).format(leaveTime))
                    date = null
                }) { Text("确定") }
            },
            dismissButton = { LauncherTextButton({ date = null }) { Text("取消") } }
        )
    }
}
