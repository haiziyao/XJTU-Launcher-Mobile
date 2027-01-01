package cn.xjtu.launcher.feature.community

import cn.xjtu.launcher.diagnostics.Fault
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.LauncherIconButton
import cn.xjtu.launcher.design.components.LauncherTextButton
import cn.xjtu.launcher.guides.guideTarget
import java.time.LocalTime
import kotlinx.coroutines.launch

private fun greeting() = when (LocalTime.now().hour) {
    in 0..4 -> "夜深了"
    in 5..10 -> "早上好"
    in 11..13 -> "中午好"
    in 14..17 -> "下午好"
    else -> "晚上好"
}

@Composable
private fun Modifier.tap(action: () -> Unit) = clickable(
    interactionSource = null, indication = PressFeedback(LocalLook.current.accent), onClick = action
)

@Composable
private fun Door(title: String, caption: String, icon: ImageVector, color: Color, modifier: Modifier, open: () -> Unit) {
    Column(modifier.skinPanel(strong = true).tap(open).padding(15.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.background(color.copy(.10f), RoundedCornerShape(14.dp))
                .padding(10.dp).size(24.dp), tint = color)
            Spacer(Modifier.weight(1f))
            Icon(Icons.Rounded.NorthEast, null, Modifier.size(18.dp), tint = profileMuted)
        }
        Spacer(Modifier.height(10.dp))
        Text(title, color = profileInk, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(caption, color = profileMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun FeedGroup(title: String, more: String, open: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val look = LocalLook.current
    val fg = if (look.hasImage) look.foreground else profileInk
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = Spacing.content), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = fg)
        Row(Modifier.tap(open).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(more, fontSize = 13.sp, color = if (look.hasImage) fg else look.accent)
            Icon(Icons.Rounded.ChevronRight, null, tint = fg, modifier = Modifier.size(18.dp))
        }
    }
    Column(Modifier.fillMaxWidth().skinPanel().animateContentSize(tween(220)), content = content)
}

@Composable
private fun PreviewRow(item: FeedItem, chat: Boolean, open: () -> Unit) {
    val accent = LocalLook.current.accent
    Row(Modifier.fillMaxWidth().tap(open).padding(horizontal = Spacing.page, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (chat) {
            val name = item.author.ifBlank { item.title }
            Box(Modifier.size(38.dp).background(accent.copy(.13f), CircleShape), Alignment.Center) {
                Text(name.take(name.offsetByCodePoints(0, 1)), color = accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!chat && item.author.isNotBlank()) Text(item.author, color = accent, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.title, Modifier.weight(1f), color = profileInk, fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = if (chat) 1 else 2, overflow = TextOverflow.Ellipsis)
                if (item.time.isNotBlank()) Text(item.time, color = profileMuted, fontSize = 11.sp)
            }
            val text = if (chat && item.author.isNotEmpty()) item.author + "：" + item.preview else item.preview
            if (text.isNotBlank()) Text(text, color = profileMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (!chat) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = profileMuted)
    }
}

@Composable
internal fun CommunityHome(
    feed: CommunityFeed, scroll: ScrollState, refresh: () -> Unit,
    chat: (String) -> Unit, life: (String) -> Unit
) {
    val look = LocalLook.current
    val fg = if (look.hasImage) look.foreground else profileInk
    val wide = landscape
    Column(Modifier.fillMaxSize().then(if (wide) Modifier else Modifier.verticalScroll(scroll))
        .padding(horizontal = Spacing.page, vertical = if (wide) 6.dp else 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("社区", color = fg, style = if (wide) MaterialTheme.typography.titleLarge else look.title, fontWeight = FontWeight.Bold)
                if (!wide) Text(greeting() + "，交大同学", color = fg, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            LauncherIconButton(refresh, Modifier.guideTarget("community.feed.1").skinPanel(CircleShape, print = false)) {
                Icon(Icons.Rounded.Refresh, "刷新社区", tint = look.accent)
            }
            Spacer(Modifier.width(8.dp))
            LauncherIconButton({ life("saved") }, Modifier.guideTarget("community.feed.2").skinPanel(CircleShape, print = false)) {
                Icon(Icons.Outlined.BookmarkBorder, "我的收藏", tint = look.accent)
            }
        }
        if (wide) {
            SplitPanes(left = .5f, first = {
                Column(Modifier.fillMaxWidth().verticalScroll(scroll)) {
                    FeedGroup("聊天室", "进入聊天", { chat("lobby") }) {
                        PreviewList(feed.chat, true, chat)
                    }
                }
            }, second = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    FeedGroup("OpenLife", "全部文章", { life("") }) {
                        PreviewList(feed.life, false, life)
                    }
                }
            })
            return@Column
        }
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.content)) {
            Door("聊天室", "3 个频道", Icons.Outlined.Forum, look.accent, Modifier.weight(1f)) { chat("lobby") }
            Door("OpenLife", "访谈与自述", Icons.AutoMirrored.Outlined.MenuBook,
                if (look.dark) Color(0xff65e3bd) else Color(0xff087c71), Modifier.weight(1f)) { life("") }
        }
        FeedGroup("正在聊", "进入聊天", { chat("lobby") }) {
            PreviewList(feed.chat, true, chat)
        }
        FeedGroup("今日阅读", "全部文章", { life("") }) {
            PreviewList(feed.life, false, life)
        }
    }
}

@Composable
private fun PreviewList(section: FeedSection, chat: Boolean, open: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val timing = section.timing
    val readable = section.items.any { it.readable }
    val settled = !section.busy
    val read = section.lastRead
    LaunchedEffect(section, read.calls) {
        if (section.claimFailure()) Fault.Feed.report()
    }
    Column(Modifier.fillMaxWidth().drawWithContent {
        drawContent()
        timing?.drawn(readable, settled)
    }) {
        if (section.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = LocalLook.current.accent)
        section.items.forEachIndexed { index, item ->
            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = profileInk.copy(.08f))
            PreviewRow(item, chat) { open(item.id) }
        }
        if (section.failed || read.alternate || section.items.isEmpty()) {
            val caption = when {
                read.issue == FeedIssue.Session -> "请前往「我的」重新登录校园账号。"
                read.issue == FeedIssue.Verification -> "需要验证身份，请先在「我的」确认登录状态。"
                read.issue == FeedIssue.Partial && chat -> Fault.Feed.message() + " ${read.missing} 个频道未更新。"
                read.stage == FeedStage.Access -> Fault.Feed.message() + " 请检查登录状态和访问权限。"
                section.failed && read.retained > 0 -> Fault.Feed.message() + " 仍显示上次内容。"
                section.failed -> Fault.Feed.message()
                read.alternate -> "完整目录暂不可用，仅显示访谈与自述。"
                section.busy -> if (chat) "正在读取频道…" else "正在读取文章…"
                else -> if (chat) "暂无聊天消息" else "暂无文章"
            }
            val retry = (section.failed || read.alternate) && settled &&
                read.issue != FeedIssue.Session && read.issue != FeedIssue.Verification
            var expanded by remember(timing, read.calls) { mutableStateOf(false) }
            val details = timing?.takeIf { retry && it.read == read }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (retry) "$caption 点此重试。" else caption, Modifier.weight(1f).then(if (retry) Modifier.tap {
                    scope.launch { section.update(true) }
                } else Modifier).padding(18.dp), fontSize = 13.sp, color = profileMuted)
                if (details != null) LauncherTextButton({ expanded = !expanded }, Modifier.padding(end = 4.dp)) {
                    Text(if (expanded) "收起" else "诊断", color = LocalLook.current.accent, fontSize = 13.sp)
                    Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        null, Modifier.size(18.dp), tint = LocalLook.current.accent)
                }
            }
            if (expanded && details != null) {
                Text(details.localDetails(chat), Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp),
                    color = profileMuted, fontSize = 13.sp)
            }
        }
    }
}

// Never accept a response, exception, URL or account here. These details stay in this section.
private fun FeedTiming.localDetails(chat: Boolean): String {
    val result = read ?: return ""
    val phase = when (result.issue) {
        FeedIssue.Request -> "请求未通过校验"
        FeedIssue.Bridge -> "未收到有效的本地响应"
        FeedIssue.Response -> "摘要格式异常"
        FeedIssue.Unavailable -> "摘要读取失败"
        FeedIssue.Stale -> "刷新失败，返回上次结果"
        FeedIssue.Partial -> "部分频道读取失败"
        FeedIssue.Session, FeedIssue.Verification -> return ""
        null -> if (result.alternate) "目录未更新，已显示备用推荐" else return ""
    }
    return buildString {
        append(if (chat) "聊天" else "阅读").append(" · ").append(phase)
        when (result.stage) {
            FeedStage.Directory -> append("\n站点目录不可用")
            FeedStage.Transport -> append("\n转发失败")
            FeedStage.Timeout -> append("\n等待响应超时")
            FeedStage.Http -> {
                append("\n站点返回异常")
                result.http?.let { append(" · HTTP $it") }
            }
            FeedStage.Body -> append("\n响应读取失败或超出大小限制")
            FeedStage.Format -> append("\n响应格式不符合要求")
            FeedStage.Access -> append("\n站点要求跳转或拒绝访问")
            null -> Unit
        }
        completedMs?.let { append("\n本次等待 $it 毫秒") }
        firstReadableDrawMs?.let {
            append(if (it < (completedMs ?: 0L)) " · 旧摘要绘制 " else " · 首条绘制 ")
            append("$it 毫秒")
        }
        when (source) {
            FeedSource.Cache -> append("\n命中本地缓存 · 上次读取 ${result.bridgeMs} 毫秒")
            FeedSource.Shared -> append("\n复用进行中的请求 · 读取 ${result.bridgeMs} 毫秒")
            else -> Unit
        }
        if (result.retained > 0) append("\n沿用 ${result.retained} 条旧摘要")
        else if (source != FeedSource.Cache) append("\n未沿用旧摘要")
    }
}
