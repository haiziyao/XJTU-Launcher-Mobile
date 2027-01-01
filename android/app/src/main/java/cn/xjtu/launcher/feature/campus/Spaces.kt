package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.LauncherCard
import cn.xjtu.launcher.design.components.LauncherTextButton
import cn.xjtu.launcher.guides.guideTarget
import java.security.MessageDigest
import java.time.LocalDate

internal fun roomKey(owner: String): String? = owner.takeIf { it.isNotEmpty() }?.let {
    MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString("") { byte -> "%02x".format(byte) }
}

internal fun ToolPage.roomPair(saved: Pair<String, String>?): Pair<String, String>? {
    if (saved != null) {
        val (c, b) = saved
        return saved.takeIf { choices.any { it.id == c } &&
            buildings.any { it.id == b && (it.campus == null || it.campus == c) } }
    }
    val campus = choices.find { it.name == "兴庆校区" || it.name == "兴庆" } ?: return null
    val building = buildings.find { it.name.replace(" ", "") == "主楼A" &&
        (it.campus == null || it.campus == campus.id) } ?: return null
    return campus.id to building.id
}

@Composable
private fun RoomChoices(label: String, choices: List<Choice>, selected: String?, choose: (String) -> Unit) {
    val split = landscape
    val look = LocalLook.current
    if (!split) Text(label, Modifier.padding(start = 6.dp, top = 3.dp), fontSize = 12.sp, color = profileMuted)
    val index = choices.indexOfFirst { it.id == selected }
    val scroll = rememberLazyListState(index.coerceAtLeast(0))
    LaunchedEffect(choices, selected) {
        if (index >= 0 && scroll.layoutInfo.visibleItemsInfo.none { it.index == index }) scroll.scrollToItem(index)
        if (index < 0 && choices.isNotEmpty()) scroll.scrollToItem(0)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (split) Text(label, Modifier.padding(end = 8.dp), fontSize = 13.sp, color = profileMuted)
        val track = look.mist.copy(alpha = if (look.glass) .72f else 1f)
        LazyRow(Modifier.weight(1f).background(track, rowShape),
            state = scroll, contentPadding = PaddingValues(horizontal = 4.dp)) {
            items(choices) { option -> CampusFilter(option.name, selected == option.id) { choose(option.id) } }
        }
    }
}

@Composable
internal fun RoomLookup(
    tools: CampusTools, reload: Int, today: LocalDate = campusNow().campusTime().toLocalDate()
) {
    ToolLoad(tools, ToolQuery("roomOptions"), reload) { options ->
        if (options.choices.isEmpty() || options.buildings.isEmpty()) {
            LauncherCard { Text("暂无教室选项", Modifier.padding(16.dp), color = profileInk) }
            return@ToolLoad
        }
        val owner = LocalAccountKey.current
        val key = remember(owner) { roomKey(owner) }
        val prefs = LocalContext.current.getSharedPreferences("room-locations", 0)
        val saved = remember(tools, key) {
            tools.roomLocation ?: key?.let { prefs.getString(it, null) }?.split('|')?.takeIf { it.size == 2 }?.let { it[0] to it[1] }
        }
        val initial = remember(options, saved) { options.roomPair(saved) }
        var campus by remember(tools, owner) { mutableStateOf(initial?.first ?: options.choices.first().id) }
        var building by remember(tools, owner) { mutableStateOf(initial?.second) }
        val buildings = options.buildings.filter { it.campus == null || it.campus == campus }
        val location = buildings.find { it.id == building && options.choices.any { choice -> choice.id == campus } }
        LaunchedEffect(options) {
            if (options.choices.none { it.id == campus }) campus = options.choices.first().id
            if (location == null) building = null
            if (saved != null && initial == null && key != null) {
                tools.roomLocation = null
                prefs.edit().remove(key).apply()
            }
        }
        val dates = List(7) { index ->
            val date = today.plusDays(index.toLong())
            val prefix = when (index) { 0 -> "今天 "; 1 -> "明天 "; else -> "" }
            Choice(date.toString(), "$prefix${date.monthValue}/${date.dayOfMonth}")
        }
        // Midnight shifts the seven-day window. Preserve an explicit date and period while valid.
        var picked by remember { mutableStateOf<LocalDate?>(null) }
        val selectedDay = picked?.takeIf { it in today..today.plusDays(6) }
        if (picked != null && selectedDay == null) SideEffect { picked = null }
        val plan = rememberTeachingDay(today)
        val afterLastPeriod = plan != null && plan.starts.isNotEmpty() && plan.roomStart == null
        val day = selectedDay ?: if (afterLastPeriod) today.plusDays(1) else today
        var manual by remember(day) { mutableStateOf<Int?>(null) }
        val start = manual ?: if (day == today) plan?.roomStart else 1
        val ended = afterLastPeriod && start == null && day == today
        val pairs = (1..15 step 2).map { Choice(it.toString(), "第 $it–${it + 1} 节") }
        val hint = when {
            manual != null -> "已按你的选择查询。"
            selectedDay == null && afterLastPeriod -> "今日常规课时已结束，已查看明天第 1–2 节。"
            day != today -> "未来日期从第 1–2 节开始。"
            plan == null -> "正在读取作息…"
            ended -> "今日常规课时已结束。"
            start == null -> "请选择节次。"
            else -> "按当前作息推荐第 $start–${start + 1} 节。"
        }
        @Composable fun Filters() {
            val split = landscape
            Column(Modifier.fillMaxWidth().guideTarget("spaces.rooms.filters.1").skinPanel(strong = true).verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = if (split) 6.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (split) 1.dp else 3.dp)) {
                RoomChoices("日期", dates, day.toString()) { picked = LocalDate.parse(it) }
                RoomChoices("节次", pairs, start?.toString()) { picked = day; manual = it.toInt() }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(hint, Modifier.weight(1f).padding(start = 6.dp), color = profileMuted, fontSize = 12.sp, lineHeight = 16.sp)
                    if (selectedDay != null) LauncherTextButton({ picked = null; manual = null }) {
                        Text(if (ended) "查明天" else "按当前时间")
                    }
                }
                RoomChoices("校区", options.choices, campus) {
                    if (it != campus) { campus = it; building = null }
                }
                if (buildings.isNotEmpty()) RoomChoices("楼宇", buildings, location?.id) { building = it }
                else Text("该校区暂无可用楼宇", color = profileMuted)
            }
        }
        @Composable fun Results() {
            if (location == null || start == null) {
                LauncherCard {
                    Text(when {
                        ended -> "今天的课时已结束，也可以手动选择其他节次。"
                        location == null -> "请选择楼宇"
                        else -> hint
                    }, Modifier.padding(16.dp), color = profileMuted)
                }
            } else {
                val query = ToolQuery("rooms", mapOf("date" to day.toString(), "campus" to campus,
                    "building" to location.id, "start" to start.toString()))
                ToolResults(tools, query, reload, "${location.name} · 第 $start–${start + 1} 节",
                    loaded = { result ->
                        // Without a dictionary link only returned rooms can verify the pair.
                        if (location.campus == campus || result.rows.isNotEmpty()) {
                            tools.roomLocation = campus to location.id
                            if (key != null) prefs.edit().putString(key, "$campus|${location.id}").apply()
                        }
                    })
            }
        }
        if (landscape) SplitPanes(first = { Filters() }, second = { Results() })
        else BoxWithConstraints(Modifier.fillMaxSize()) {
            val limit = maxHeight * .60f
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.heightIn(max = limit)) { Filters() }
                Box(Modifier.weight(1f)) { Column { Results() } }
            }
        }
    }
}

@Composable
internal fun SeatList(tools: CampusTools, reload: Int, generation: Int, choose: (String, String, String) -> Unit) {
    val context = LocalContext.current
    val look = LocalLook.current
    val prefs = remember(context) { context.getSharedPreferences("seat_preferences", android.content.Context.MODE_PRIVATE) }
    var preferredCampus by remember { mutableStateOf(prefs.getString("preferred_library_campus", "xingqing") ?: "xingqing") }
    var preferredFloor by remember { mutableStateOf(prefs.getString("preferred_library_floor", null)) }

    val campuses = listOf(Choice("xingqing", "兴庆"), Choice("inno", "创新港"), Choice("yanta", "雁塔"))
    val campus = FilterBar(
        campuses,
        preferred = preferredCampus.takeIf { id -> campuses.any { it.id == id } } ?: "xingqing",
        modifier = Modifier.guideTarget("spaces.library.list.1")
    )
    val floors = when (campus) {
        "xingqing" -> 2..4
        "inno" -> 1..2
        else -> 1..4
    }
    val floorChoices = floors.map { Choice("$campus${it}floor", "$it 层") }
    val floor = FilterBar(
        floorChoices,
        preferred = preferredFloor?.takeIf { id -> floorChoices.any { it.id == id } }
    )
    val isPreferred = preferredCampus == campus && preferredFloor == floor
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier
                .background(
                    if (isPreferred) look.accent.copy(alpha = 0.14f) else look.mist.copy(alpha = 0.6f),
                    androidx.compose.foundation.shape.CircleShape
                )
                .clickable {
                    if (isPreferred) {
                        preferredFloor = null
                        prefs.edit().remove("preferred_library_floor").apply()
                    } else {
                        preferredCampus = campus
                        preferredFloor = floor
                        prefs.edit()
                            .putString("preferred_library_campus", campus)
                            .putString("preferred_library_floor", floor)
                            .apply()
                    }
                }
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                if (isPreferred) "★ 已设为默认楼层" else "☆ 设为默认楼层",
                color = if (isPreferred) look.accent else profileMuted,
                fontSize = 12.sp,
                fontWeight = if (isPreferred) FontWeight.Bold else FontWeight.Medium
            )
        }
    }
    ToolLoad(tools, ToolQuery("areas", mapOf("floor" to floor)), reload) { options ->
        if (options.choices.isEmpty()) {
            LauncherCard { Text("该层暂无可查询区域", Modifier.padding(16.dp)) }
        } else {
            val area = FilterBar(options.choices)
            // A confirmed operation invalidates the seat snapshot, not the user's location.
            key(generation) {
                ToolResults(tools, ToolQuery("seats", mapOf("area" to area, "floor" to floor)), reload, "空座编号") { seat ->
                    choose(floor, area, seat)
                }
            }
        }
    }
}
