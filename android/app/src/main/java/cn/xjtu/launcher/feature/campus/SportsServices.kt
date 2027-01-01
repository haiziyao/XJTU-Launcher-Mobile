package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.data.campusToday
import cn.xjtu.launcher.data.messageFor
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import cn.xjtu.launcher.feature.schedule.CourseDatePicker
import cn.xjtu.launcher.guides.guideTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.time.LocalDate

private val sportsPages = setOf(
    "venueOrders", "fitnessNotices", "runningRecords", "sportsEvents", "myEvents"
)

internal val Operation.sportsList: Boolean
    get() = !write && (kind in sportsPages || kind == "venueAvailability" || kind == "runningTerms")

// Only the venue endpoints specify a page size. Running count is a score counter, not a row total.
internal fun hasNextSportsPage(kind: String, page: Int, rows: Int): Boolean =
    page in 1 until (if (kind == "runningRecords") 200 else 10000) && rows >= when (kind) {
        "venueProjects" -> 8
        "venueOrders" -> 20
        else -> 1
    }

private const val contextTitle = "_sportsTitle"

@Composable
private fun VenueDay(day: LocalDate, enabled: Boolean, select: (LocalDate) -> Unit) {
    val today = campusToday()
    var choosing by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().guideTarget("services.venueAvailability.1").horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LauncherFilterChip(day == today, { select(today) }, { Text("今天") }, enabled)
        LauncherFilterChip(day == today.plusDays(1), { select(today.plusDays(1)) }, { Text("明天") }, enabled)
        LauncherTextButton({ choosing = true }, enabled = enabled) { Text("选择日期") }
    }
    if (choosing) CourseDatePicker(day, { choosing = false }) { choosing = false; select(it) }
}

@Composable
internal fun SportsListPage(
    target: Destination, data: CampusData, ink: Color, back: () -> Unit,
    open: (String, JSONObject) -> Unit
) = key(target, data) {
    // Entering from search or the related services menu has no selected project or term.
    val initial = target.initial
    val kind = when {
        target.item.kind == "runningRecords" && initial.optString("term").isBlank() -> "runningTerms"
        else -> target.item.kind
    }
    val projected = kind != target.item.kind
    val heading = when {
        !projected -> target.item.title
        else -> "选择校园跑学期"
    }
    val service = LocalServiceMenu.current.firstOrNull { it.kind == kind } ?: target.item
    val isVenue = kind == "venueAvailability"
    val paged = kind in sportsPages
    var day by remember {
        mutableStateOf(runCatching { LocalDate.parse(initial.optString("date")) }.getOrElse { campusToday() })
    }
    var current by remember {
        mutableIntStateOf(initial.optInt("page", 1).coerceIn(1, if (kind == "runningRecords") 200 else 10000))
    }
    var requested by remember { mutableIntStateOf(current) }
    var request by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var problem by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var canAdvance by remember { mutableStateOf(false) }
    var cards by remember { mutableStateOf<List<JSONObject>?>(null) }
    val scroll = rememberLazyListState()
    fun load(page: Int) {
        if (loading) return
        requested = page
        request++
        loading = true
    }
    LaunchedEffect(request) {
        val params = JSONObject()
        if (paged) params.put("page", requested)
        if (kind == "runningRecords") params.put("term", initial.getString("term"))
        if (isVenue) params.put("project", initial.getLong("project")).put("date", day.toString())
        problem = null
        try {
            val reply = data.operation(kind, params, force = request > 0)
            ensureActive()
            if (reply.optString("status") != "ok") {
                problem = operationProblem(reply)
                return@LaunchedEffect
            }
            val results = reply.getJSONArray("cards").objects()
            val payload = reply.optJSONObject("data")
            val count = reply.optJSONArray("data")?.length()
                ?: payload?.optJSONArray("records")?.length() ?: results.size
            // Some lists have no total and return either an empty page or the last page again.
            if (requested > current && (count == 0 || results.map { it.toString() } == cards?.map { it.toString() })) {
                canAdvance = false
                notice = "已到最后一页"
                return@LaunchedEffect
            }
            current = requested
            if (paged) initial.put("page", current)
            canAdvance = paged && hasNextSportsPage(kind, current, count)
            notice = when {
                isVenue && payload?.isNull("available") == true -> "可预约时段未能读取，当前仅显示锁定记录。"
                isVenue && payload?.isNull("locked") == true -> "锁定记录未能读取，当前仅显示可用时段。"
                isVenue && results.isEmpty() -> "这一天没有场地记录，可换个日期查看。"
                kind == "runningRecords" && count == 0 -> "本页没有跑步记录"
                results.isEmpty() -> service.emptyResult()
                else -> null
            }
            cards = results
            scroll.scrollToItem(0)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            problem = messageFor("Unavailable")
        } finally {
            loading = false
        }
    }
    val title = initial.optString(contextTitle)
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LauncherIconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = ink) }
            val headingGuide = when (kind) {
                "venueOrders" -> Modifier.guideTarget("services.venueOrders.1")
                "runningTerms" -> Modifier.guideTarget("services.runningTerms.1")
                "sportsEvents" -> Modifier.guideTarget("services.sportsEvents.1")
                "myEvents" -> Modifier.guideTarget("services.myEvents.1")
                else -> Modifier
            }
            Text(heading, Modifier.weight(1f).then(headingGuide), color = ink, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            LauncherIconButton({ load(current) },
                if (kind == "fitnessNotices") Modifier.guideTarget("services.fitnessNotices.1") else Modifier,
                enabled = !loading) {
                Icon(Icons.Rounded.Refresh, "刷新", tint = ink)
            }
        }
        LazyColumn(Modifier.fillMaxWidth().imePadding(), state = scroll,
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.content)) {
            if (isVenue || kind == "runningRecords") item {
                LauncherCard {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                        if (title.isNotBlank()) Text(title, fontWeight = FontWeight.SemiBold)
                        if (isVenue) {
                            Text(day.toString(), color = profileMuted, fontSize = 14.sp)
                            VenueDay(day, !loading) { date ->
                                if (day != date && !loading) {
                                    day = date
                                    initial.put("date", date.toString())
                                    // An old slot must never remain actionable under a new date.
                                    cards = null
                                    notice = null
                                    load(1)
                                }
                            }
                        }
                        LauncherTextButton({
                            open(if (isVenue) "venueProjects" else "runningTerms", JSONObject())
                        }, if (isVenue) Modifier else Modifier.guideTarget("services.runningRecords.1")) {
                            Text(if (isVenue) "换个场馆" else "更换学期")
                        }
                    }
                }
            }
            if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            problem?.let { error -> item {
                LauncherCard {
                    Column(Modifier.padding(14.dp)) {
                        Text(error)
                        LauncherTextButton({ load(requested) }, enabled = !loading) { Text("重试") }
                    }
                }
            } }
            notice?.let { message -> item { LauncherCard { Text(message, Modifier.padding(14.dp)) } } }
            items(cards.orEmpty()) { card ->
                OperationResultCard(card) { next, fields ->
                    // Context is for the Android header only. Operation.parameters sends declared keys only.
                    val label = card.optString("title").ifBlank { card.optString("text").lineSequence().firstOrNull().orEmpty() }
                    val context = if (isVenue) listOf(title, day.toString(), label).filter { it.isNotBlank() }.joinToString(" · ") else label
                    open(next, JSONObject(fields.toString()).put(contextTitle, context))
                }
            }
            if (paged && (current > 1 || canAdvance || notice == "已到最后一页")) item {
                LauncherCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly) {
                        LauncherTextButton({ load(current - 1) }, enabled = !loading && current > 1) { Text("上一页") }
                        Text("第 ${current} 页", color = profileMuted, fontSize = 14.sp)
                        LauncherTextButton({ load(current + 1) }, enabled = !loading && canAdvance) { Text("下一页") }
                    }
                }
            }
            item { RelatedServices(service, mapOf("term" to initial.optString("term")), open, runningTermLabel = title) }
        }
    }
}

// Only card parameters declared by the operation are passed to the bridge. This caption
// stays with the destination so that confirming an event or a test shows the selected record.
internal fun sportsLinks(
    item: Operation, reply: JSONObject, params: JSONObject, cards: List<JSONObject>
): List<JSONObject> {
    val items = if (item.kind == "fitnessReport") reply.optJSONObject("data")?.optJSONArray("items") else null
    for (card in cards) {
        val links = card.optJSONArray("links") ?: continue
        val title = card.optString("title")
        if (items != null && title.isNotBlank() && links.length() == 0 && !params.isNull("year")) {
            val detail = (0 until items.length()).mapNotNull { items.optJSONObject(it) }
                .singleOrNull { it.optString("name") == title }
            val number = detail?.optInt("number") ?: 0
            if (number in 1..7) {
                links.put(JSONObject().put("kind", "fitnessItem").put("label", "查看单项详情")
                    .put("params", JSONObject().put("year", params.getString("year")).put("item", number)))
            }
        }
        val caption = listOf(params.optString("year"), params.optString("date"), title)
            .filter { it.isNotBlank() }.distinct().joinToString(" · ")
        if (caption.isNotBlank()) for (i in 0 until links.length()) {
            links.optJSONObject(i)?.optJSONObject("params")?.put(contextTitle, caption)
        }
    }
    return cards
}
