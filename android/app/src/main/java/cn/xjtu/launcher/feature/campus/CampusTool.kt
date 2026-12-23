package cn.xjtu.launcher.feature.campus

import cn.xjtu.launcher.diagnostics.Fault
import android.content.Intent
import android.net.Uri
import android.widget.Toast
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

@Composable
internal fun CampusTool(service: Service, ink: Color, tools: CampusTools, back: () -> Unit) {
    var reload by remember { mutableIntStateOf(0) }
    if (service == Service.Library) {
        SeatLookup(tools, reload, ink, back) { reload++ }
        return
    }
    Column(Modifier.fillMaxSize().padding(16.dp, 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CampusHeader(service, ink, back) { reload++ }
        when (service) {
            Service.Rooms -> RoomLookup(tools, reload)
            Service.Notices -> {
                val channels = listOf(Choice("dean", "教务处"), Choice("student", "学生处"),
                    Choice("graduate", "研究生院"), Choice("network", "网信中心"))
                val channel = FilterBar(channels)
                ToolResults(tools, ToolQuery("notices", mapOf("channel" to channel)), reload, "校园公告")
            }
            Service.Wallet -> ToolResults(tools, ToolQuery("wallet"), reload, "本月流水")
            else -> error("Unknown tool")
        }
    }
}

@Composable
internal fun FilterBar(options: List<Choice>, preferred: String? = null): String {
    var selected by rememberSaveable { mutableStateOf(preferred) }
    val initial = options.indexOfFirst { it.id == selected }.coerceAtLeast(0)
    val current = options[initial].id
    val scroll = androidx.compose.foundation.lazy.rememberLazyListState(initial)
    LazyRow(Modifier.fillMaxWidth().skinPanel(print = false), state = scroll, contentPadding = PaddingValues(horizontal = 5.dp)) {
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
    LaunchedEffect(reload, retry) {
        loading = true
        val force = previous != reload || retry > 0
        previous = reload
        page = tools.load(query, force)
        when (page?.error) {
            "Parse" -> Fault.CampusParse.report()
            "Network", "Unavailable", "Http", "Unexpected", "Stale" -> Fault.Campus.report()
        }
        loading = false
    }
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = LocalLook.current.accent, trackColor = LocalLook.current.mist)
    val current = page ?: return
    val error = current.error
    if (error != null) {
        val message = when (error) {
            "Stale" -> Fault.Campus.message() + " 仍显示上次结果。"
            "PartialWallet" -> "部分校园卡数据暂不可用"
            "Unsupported" -> "当前教务身份暂不支持此查询"
            "UnsupportedRoute" -> "当前线路不可用，请切换登录线路"
            "Parse" -> Fault.CampusParse.message()
            "Superseded", "SessionExpired", "CredentialsRequired" -> "请重新登录后查询"
            "Network" -> Fault.Campus.message()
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
internal fun ToolResults(tools: CampusTools, query: ToolQuery, reload: Int, title: String, selectSeat: ((String) -> Unit)? = null) {
    ToolLoad(tools, query, reload) { page ->
        val context = LocalContext.current
        var detail by remember { mutableStateOf<ToolRow?>(null) }
        LauncherCard {
            LazyColumn(Modifier.fillMaxWidth()) {
                if (page.summary.isNotBlank()) item {
                    Column(Modifier.fillMaxWidth().skinPanel(strong = true).padding(18.dp)) {
                        val caption = when (query.kind) {
                            "wallet" -> "可用余额"
                            "rooms" -> "空闲教室"
                            else -> "当前分区"
                        }
                        Text(caption, color = profileMuted)
                        Text(page.summary, color = LocalLook.current.accent, style = LocalLook.current.title)
                        if (page.note.isNotBlank()) Text(page.note, color = profileMuted, fontSize = 13.sp)
                    }
                }
                item { Text(title, Modifier.padding(16.dp, 10.dp), fontWeight = FontWeight.Bold) }
                if (page.rows.isEmpty() && page.error == null) item {
                    Text("暂无$title", Modifier.padding(16.dp), color = profileMuted)
                }
                items(page.rows) { row ->
                    val action = if (selectSeat != null) Modifier.clickable(enabled = page.error == null) {
                        selectSeat(row.title)
                    } else Modifier.clickable {
                        if (row.url == null) detail = row
                        else {
                            val uri = Uri.parse(row.url)
                            val allowed = uri.scheme == "https" && uri.host in setOf("dean.xjtu.edu.cn",
                                "gs.xjtu.edu.cn", "xsc.xjtu.edu.cn", "nic.xjtu.edu.cn")
                            if (!allowed || runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }.isFailure)
                                Toast.makeText(context, "无法打开公告原文", Toast.LENGTH_SHORT).show()
                        }
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = profileMuted.copy(alpha = .12f))
                    Row(Modifier.fillMaxWidth().clip(rowShape).then(action).padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(row.title, fontWeight = FontWeight.SemiBold)
                            if (row.detail.isNotBlank()) Text(row.detail, fontSize = 13.sp, color = profileMuted)
                        }
                        if (row.value.isNotBlank()) Text(row.value, color = LocalLook.current.accent)
                        Icon(Icons.Rounded.ChevronRight, null, tint = profileMuted.copy(alpha = .65f))
                    }
                }
            }
        }
        detail?.let { row ->
            LauncherSheet(row.title, { detail = null }) {
                Text(row.detail)
                if (row.value.isNotBlank()) Text(row.value, color = LocalLook.current.accent, fontWeight = FontWeight.Bold)
            }
        }
    }
}
