package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.data.Record
import cn.xjtu.launcher.design.*
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExamPlace(event: AgendaEvent, home: Boolean = false) {
    val look = LocalLook.current
    val seatColor = if (look.dark) Color(0xff65e3bd) else Color(0xff006854)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("考场 ${event.detail.ifBlank { "待定" }}", Modifier.align(Alignment.CenterVertically),
            color = look.inkColor, fontSize = 13.sp, lineHeight = 18.sp)
        event.seat?.takeIf { it.isNotBlank() }?.let { seat ->
            Text("座位号 $seat", Modifier.align(Alignment.CenterVertically)
                .background(if (home && look.glass) seatColor.copy(alpha = .12f)
                    else lerp(look.surface, seatColor, .12f), cellShape)
                .padding(horizontal = 8.dp, vertical = 3.dp),
                color = if (home) look.homeLabel(seatColor) else seatColor, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
internal fun EventRow(
    event: AgendaEvent, today: LocalDate, now: Long, emphasized: Boolean,
    home: Boolean = false, onClick: () -> Unit
) {
    val look = LocalLook.current
    val glassPane = home && look.glass
    val accent = if (home) look.homeLabel(look.accent) else look.accent
    val muted = if (home) look.homeLabel(look.mutedColor) else look.mutedColor
    val label = event.remaining(now, today)
    val click = Modifier.fillMaxWidth().clip(rowShape)
        .then(if (look.hasImage && !glassPane) Modifier.background(look.surface.copy(alpha = .62f)) else Modifier)
        .clickable(onClick = onClick).padding(12.dp)
    if (event.exam) {
        Column(click, verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(event.title, Modifier.weight(1f), fontWeight = FontWeight.Bold, color = profileInk)
                val badge = when {
                    !emphasized -> profileMuted.copy(.08f)
                    glassPane -> look.accent.copy(.12f)
                    else -> look.mist
                }
                Text(label, Modifier.background(badge, CircleShape)
                    .padding(horizontal = 9.dp, vertical = 4.dp), fontSize = 12.sp, lineHeight = 16.sp,
                    color = if (emphasized) accent else muted, fontWeight = FontWeight.SemiBold)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Event, null, Modifier.size(16.dp), tint = accent)
                Text(event.whenLabel(), color = accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            ExamPlace(event, home)
        }
    } else {
        BoxWithConstraints(click) {
            val compact = maxWidth < 294.dp * LocalDensity.current.fontScale
            val urgent = event.urgent(now)
            val base = when {
                urgent -> if (look.dark) Color(0xffffc16f) else Color(0xff924305)
                event.endAtMs != null && event.phase(now, today) != EventPhase.Past -> look.accent
                else -> look.mutedColor
            }
            val tone = if (home) look.homeLabel(base) else base
            @Composable fun Title() {
                Text(event.title, color = profileInk, fontWeight = FontWeight.Bold)
                Text(event.detail.ifBlank { "课程未提供" }, color = muted, fontSize = 13.sp)
            }
            @Composable fun Deadline() {
                Text("截止 ${event.whenLabel()}", color = tone, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                if (event.endAtMs != null || event.date < today) Text(label,
                    Modifier.padding(top = 3.dp).background(if (glassPane) base.copy(.11f)
                        else lerp(look.surface, tone, .11f), cellShape)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    fontSize = 12.sp, lineHeight = 17.sp, color = tone, fontWeight = FontWeight.SemiBold)
            }
            if (compact) Column { Title(); Spacer(Modifier.height(4.dp)); Deadline() }
            else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) { Title() }
                Column(horizontalAlignment = Alignment.End) { Deadline() }
            }
        }
    }
}

@Composable
internal fun AcademicAgenda(
    service: Service, rows: List<Record>, ink: Color, detail: (Record) -> Unit
) {
    val exams = service == Service.Exams
    val now = campusNow(remember(rows) { rows.flatMap { it.event?.transitions().orEmpty() } })
    val today = now.campusTime().toLocalDate()
    val groups = remember(rows, now) { rows.agendaOrder(now, today) { it.event }.groupBy { it.event.phase(now, today) } }
    val active = groups[EventPhase.Active].orEmpty()
    val coming = active + groups[EventPhase.Upcoming].orEmpty()
    val unknown = groups[EventPhase.Unknown].orEmpty()
    val past = groups[EventPhase.Past].orEmpty()
    val currentTitle = if (!exams) "即将截止" else if (active.isEmpty()) "待考" else "进行中与待考"
    val pastTitle = if (exams) "已结束" else "已过截止"
    val unit = if (exams) "场" else "项"
    var expanded by rememberSaveable(service) { mutableStateOf(false) }
    var selected by remember(rows) { mutableStateOf<Record?>(null) }
    val horizontal = landscape
    val chosen = selected?.takeUnless { !expanded && it in past } ?: coming.firstOrNull()
        ?: unknown.firstOrNull() ?: past.firstOrNull()?.takeIf { expanded }
    @Composable fun ListColumn() {
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            listOf(currentTitle to coming, "时间待定" to unknown, pastTitle to past).forEach { (title, items) ->
                val history = title == pastTitle
                if (items.isNotEmpty() || title == currentTitle) {
                    item {
                        Row(Modifier.fillMaxWidth().let { if (history) it.skinPanel().clickable { expanded = !expanded } else it }
                            .padding(horizontal = 9.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(title, Modifier.weight(1f), color = if (history) profileInk else ink, fontWeight = FontWeight.Bold)
                            Text("${items.size} $unit", fontSize = 13.sp, color = if (history) profileMuted else ink)
                            if (history) Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                if (expanded) "收起" else "展开", tint = profileMuted)
                        }
                    }
                    if (!history || expanded) itemsIndexed(items) { index, row ->
                        val onClick = { if (horizontal) selected = row else detail(row) }
                        val shape = groupedShape(index, items.size)
                        Box(Modifier.fillMaxWidth().skinPanel(shape, strong = true, print = false)
                            .then(if (horizontal && row === chosen) Modifier.border(1.5.dp, LocalLook.current.accent, shape) else Modifier)) {
                            if (row.event != null) EventRow(row.event, today, now,
                                index == 0 && title == currentTitle || row in active, onClick = onClick)
                            else Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(14.dp)) {
                                Text(row.title, color = profileInk, fontWeight = FontWeight.SemiBold)
                                Text(row.subtitle.ifBlank { if (exams) "日期与考场待通知" else "截止时间待定" }, color = profileMuted, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
            if (!exams) item {
                Text("时间以思源学堂为准。提交结果请在课程内确认。", Modifier.padding(10.dp), fontSize = 12.sp, color = ink)
            }
        }
    }
    if (!horizontal) ListColumn()
    else SplitPanes(left = .53f, first = { ListColumn() }, second = {
        Column(Modifier.fillMaxSize().skinPanel(strong = true).verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (chosen == null) Text("展开$pastTitle 的记录查看详情", color = profileMuted)
            else {
                Text(chosen.title, color = profileInk, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                chosen.event?.let { Text(it.remaining(now, today), color = LocalLook.current.accent, fontWeight = FontWeight.SemiBold) }
                chosen.fields.forEach { (name, value) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(name, color = profileMuted, fontSize = 13.sp)
                        Text(value, Modifier.weight(1f), color = profileInk, fontSize = 14.sp)
                    }
                }
            }
        }
    })
}
