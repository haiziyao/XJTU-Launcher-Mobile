package cn.xjtu.launcher.feature.campus

import cn.xjtu.launcher.diagnostics.Fault
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.design.components.*
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.guides.guideTarget
import kotlinx.coroutines.launch

@Composable
internal fun CampusTool(
    service: Service, ink: Color, tools: CampusTools, backLabel: String,
    openWeek: (() -> Unit)? = null, openCampusAction: ((String) -> Unit)? = null,
    initialWalletCategory: SpendingCategory? = null,
    back: () -> Unit
) {
    var reload by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    var mapFailed by remember(tools, service) { mutableStateOf(false) }
    if (service == Service.Selection) {
        val owner = LocalAccountKey.current
        key(tools, owner) { CourseSelection(tools, owner, openWeek = openWeek, back = back) }
        return
    }
    if (service == Service.Rooms && !mapFailed && remember(context) {
            context.assets.list("room-plugin")?.contains("index.html") == true
        }) {
        key(tools, LocalAccountKey.current) {
            Column(Modifier.fillMaxSize()) {
                if (!LocalMapVisible.current.value) {
                    Box(Modifier.padding(16.dp, 10.dp)) {
                        CampusHeader(service, ink, back, backLabel) { reload++ }
                    }
                }
                ToolLoad(tools, ToolQuery("roomOptions"), reload) { directory ->
                    if (directory.choices.isEmpty() || directory.buildings.isEmpty() || directory.error != null) {
                        LaunchedEffect(Unit) { mapFailed = true }
                    } else {
                        RoomMap(tools, directory, back) { mapFailed = true }
                    }
                }
            }
        }
        return
    }
    if (service == Service.Library) {
        val installed = remember(context) { context.assets.list("seat-plugin")?.contains("index.html") == true }
        SeatLookup(tools, reload, ink, back, backLabel, installed) { reload++ }
        return
    }
    Column(Modifier.fillMaxSize().padding(16.dp, 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CampusHeader(service, ink, back, backLabel, trailing = {
            if (service == Service.Wallet && openCampusAction != null) WalletMenu(openCampusAction)
            if (service == Service.Rooms && mapFailed) {
                LauncherTextButton({ mapFailed = false }, Modifier.skinPill()) { Text("重试地图") }
            }
        }) { reload++ }
        when (service) {
            Service.Rooms -> RoomLookup(tools, reload)
            Service.Notices -> {
                val channel = FilterBar(noticeChannels, modifier = Modifier.guideTarget("life.notice.1"))
                ToolResults(tools, ToolQuery("notices", mapOf("channel" to channel, "page" to "1")), reload, "校园公告")
            }
            Service.Wallet -> Wallet(tools, reload, ink, initialCategory = initialWalletCategory)
            else -> error("Unknown tool")
        }
    }
}

@Composable
private fun WalletMenu(open: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        LauncherIconButton({ expanded = true }, Modifier.skinPill()) {
            Icon(Icons.Rounded.MoreVert, "校园卡更多操作", tint = profileInk)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("历史流水") },
                leadingIcon = { Icon(Icons.Rounded.History, null) },
                onClick = { expanded = false; open("transactions") }
            )
            DropdownMenuItem(
                text = { Text("加餐券") },
                leadingIcon = { Icon(Icons.Rounded.LocalActivity, null) },
                onClick = { expanded = false; open("coupons") }
            )
        }
    }
}

@Composable
internal fun FilterBar(options: List<Choice>, preferred: String? = null, modifier: Modifier = Modifier): String {
    var selected by rememberSaveable { mutableStateOf(preferred) }
    val initial = options.indexOfFirst { it.id == selected }.coerceAtLeast(0)
    val current = options[initial].id
    val scroll = androidx.compose.foundation.lazy.rememberLazyListState(initial)
    LazyRow(modifier.fillMaxWidth().skinPanel(print = false), state = scroll, contentPadding = PaddingValues(horizontal = 5.dp)) {
        items(options) { choice ->
            CampusFilter(choice.name, choice.id == current) { selected = choice.id }
        }
    }
    return current
}

@Composable
internal fun ToolLoad(
    tools: CampusTools, query: ToolQuery, reload: Int, content: @Composable (ToolPage) -> Unit
) {
    key(tools, query) { ToolContent(tools, query, reload, content) }
}

@Composable
private fun ToolContent(
    tools: CampusTools, query: ToolQuery, reload: Int, content: @Composable (ToolPage) -> Unit
) {
    var page by remember { mutableStateOf(tools.cached(query)) }
    var retry by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var previous by remember { mutableIntStateOf(reload) }
    val seatQuery = query.kind == "areas" || query.kind == "seats"
    val readFault = if (seatQuery) Fault.SeatData else Fault.Campus
    val parseFault = if (seatQuery) Fault.SeatData else Fault.CampusParse
    LaunchedEffect(reload, retry) {
        loading = true
        val force = previous != reload || retry > 0
        previous = reload
        page = tools.load(query, force)
        when (page?.error) {
            "Parse" -> parseFault.report()
            "Network", "Unavailable", "Http", "Unexpected", "Stale" -> readFault.report()
        }
        loading = false
    }
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = LocalLook.current.accent, trackColor = LocalLook.current.mist)
    // Do not offer the previous snapshot for selection during a refresh.
    if (query.kind == "seats" && (loading || previous != reload)) return
    val current = page ?: return
    val error = current.error
    if (error != null) {
        val message = when (error) {
            "Stale" -> readFault.message() + " 仍显示上次结果。"
            "PartialWallet" -> current.wallet?.warning ?: "部分校园卡数据暂不可用"
            "Unsupported" -> "当前教务身份暂不支持此查询"
            "UnsupportedRoute" -> "当前线路不可用，请切换登录线路"
            "Parse" -> parseFault.message()
            "Superseded", "SessionExpired", "CredentialsRequired" -> "请重新登录后查询"
            "Network", "Unavailable", "Http", "Unexpected" -> readFault.message()
            else -> messageFor(error)
        }
        LauncherCard {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(message, Modifier.weight(1f))
                LauncherTextButton({ retry++ }, enabled = !loading) { Text("重试") }
            }
        }
        if (error != "Stale" && error != "PartialWallet") return
    }
    content(current)
}

@Composable
internal fun ToolResults(tools: CampusTools, query: ToolQuery, reload: Int, title: String,
    loaded: ((ToolPage) -> Unit)? = null, selectSeat: ((String) -> Unit)? = null
) {
    ToolLoad(tools, query, reload) { page ->
        LaunchedEffect(query, page) { if (page.error == null) loaded?.invoke(page) }
        var detail by remember { mutableStateOf<ToolRow?>(null) }
        var keyword by remember(query, reload) { mutableStateOf("") }
        val scope = rememberCoroutineScope()
        var extraRows by remember(query, reload) { mutableStateOf(emptyList<ToolRow>()) }
        var nextNoticePage by remember(query, reload) { mutableStateOf<Int?>(null) }
        var loadingMore by remember(query, reload) { mutableStateOf(false) }
        var moreError by remember(query, reload) { mutableStateOf<String?>(null) }
        LaunchedEffect(query, page, reload) {
            if (query.kind == "notices" && page.error == null) {
                extraRows = emptyList()
                nextNoticePage = page.nextPage
                moreError = null
            }
        }
        fun loadEarlierNotices() {
            val target = nextNoticePage ?: return
            if (loadingMore) return
            loadingMore = true
            moreError = null
            scope.launch {
                val more = runCatching {
                    tools.load(query.copy(filters = query.filters + ("page" to target.toString())), true)
                }.getOrNull()
                if (more == null || more.error != null) {
                    moreError = "更早的通知暂时没有加载成功，请稍后重试。"
                } else {
                    extraRows = extraRows + more.rows
                    nextNoticePage = more.nextPage
                }
                loadingMore = false
            }
        }
        val allRows = if (query.kind == "notices") page.rows + extraRows else page.rows
        val rows = remember(allRows, keyword, query.kind) {
            val q = keyword.trim()
            if (query.kind != "notices" || q.isEmpty()) allRows
            else allRows.filter { it.title.contains(q, ignoreCase = true) || it.detail.contains(q, ignoreCase = true) }
        }
        if (query.kind == "notices") {
            TextField(
                value = keyword,
                onValueChange = { keyword = it },
                modifier = Modifier.fillMaxWidth().skinPanel(print = false),
                singleLine = true,
                placeholder = { Text("按标题或分类筛选通知…", fontSize = 14.sp, color = profileMuted) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = profileMuted) },
                trailingIcon = {
                    if (keyword.isNotEmpty()) {
                        LauncherIconButton({ keyword = "" }) {
                            Icon(Icons.Rounded.Close, "清空筛选", tint = profileMuted)
                        }
                    }
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                )
            )
        }
        LauncherCard {
            LazyColumn(Modifier.fillMaxWidth()) {
                if (page.summary.isNotBlank() && query.kind != "rooms") item {
                    Column(Modifier.fillMaxWidth().skinPanel(strong = true).padding(18.dp)) {
                        val caption = when (query.kind) {
                            "rooms" -> "空闲教室"
                            else -> "当前分区"
                        }
                        Text(caption, color = profileMuted)
                        Text(page.summary, color = LocalLook.current.accent, style = LocalLook.current.title)
                        if (page.note.isNotBlank()) Text(page.note, color = profileMuted, fontSize = 13.sp)
                    }
                }
                if (query.kind != "notices") item {
                    Text(if (query.kind == "rooms") "$title · ${page.summary}" else title,
                        Modifier.padding(16.dp, 10.dp), fontWeight = FontWeight.Bold)
                }
                if (rows.isEmpty() && page.error == null) item {
                    Text(if (query.kind == "rooms") "该条件下暂无空闲教室" else "暂无$title", Modifier.padding(16.dp), color = profileMuted)
                }
                itemsIndexed(rows) { index, row ->
                    val unreadable = query.kind == "notices" && noticeQuery(query.filters["channel"], row.url) == null
                    val action = when {
                        unreadable -> Modifier
                        selectSeat != null -> Modifier.clickable(enabled = page.error == null) { selectSeat(row.title) }
                        else -> Modifier.clickable { detail = row }
                    }
                    if (index > 0 || query.kind != "notices") {
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = profileMuted.copy(alpha = .12f))
                    }
                    Row(Modifier.fillMaxWidth().clip(rowShape).then(action).padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(row.title, fontWeight = FontWeight.SemiBold)
                            if (row.detail.isNotBlank()) Text(row.detail, fontSize = 13.sp, color = profileMuted)
                            if (unreadable) Text("原文暂不可用", fontSize = 13.sp, color = profileMuted)
                        }
                        if (row.value.isNotBlank()) Text(row.value, color = LocalLook.current.accent)
                        if (!unreadable) Icon(Icons.Rounded.ChevronRight, null, tint = profileMuted.copy(alpha = .65f))
                    }
                }
                if (query.kind == "rooms") item {
                    Text(page.note, Modifier.padding(14.dp), color = profileMuted, fontSize = 12.sp)
                }
                if (query.kind == "notices" && (nextNoticePage != null || moreError != null)) item {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        moreError?.let { Text(it, color = profileMuted, fontSize = 13.sp) }
                        LauncherOutlinedButton(
                            onClick = ::loadEarlierNotices,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !loadingMore
                        ) {
                            Text(if (loadingMore) "正在加载更早通知…" else "加载更早通知")
                        }
                    }
                }
            }
        }
        detail?.let { row ->
            if (query.kind == "notices") {
                NoticeReader(tools, query, row) { detail = null }
            } else LauncherSheet(row.title, { detail = null }) {
                Text(row.detail)
                if (row.value.isNotBlank()) Text(row.value, color = LocalLook.current.accent, fontWeight = FontWeight.Bold)
            }
        }
    }
}
