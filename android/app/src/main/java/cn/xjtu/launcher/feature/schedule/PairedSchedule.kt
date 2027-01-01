package cn.xjtu.launcher.feature.schedule

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.design.*
import java.time.LocalDate

@Composable
internal fun LiveSummary(live: TeachingDay?, mini: Boolean = false) {
    val text = live?.description ?: return
    val look = LocalLook.current
    val color = if (mini) look.homeLabel(look.accent) else look.accent
    val shape = RoundedCornerShape(14.dp)
    val fill = if (mini && look.glass) Modifier.background(look.accent.copy(.10f), shape)
        else Modifier.skinPanel(shape, print = false)
    Row(Modifier.fillMaxWidth().padding(bottom = 7.dp).then(fill)
        .padding(vertical = 7.dp, horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        if (!live.finished) {
            Spacer(Modifier.size(9.dp).then(if (live.active) Modifier.background(color, CircleShape)
                else Modifier.border(1.5.dp, color, CircleShape)))
            Text(live.flag, fontWeight = FontWeight.Bold, color = color, fontSize = 13.sp)
        }
        Text(text, Modifier.weight(1f), fontSize = 13.sp, lineHeight = 18.sp, color = weekInk,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

// Only the first ten periods form teaching pairs. In particular, 11 never implies 12.
private fun scheduleRows(week: List<Course>, mini: Boolean, chosen: Set<Pair<LocalDate, Int>>) = buildList {
    for (first in 1..9 step 2) add(first..(first + 1))
    val last = maxOf(11, week.maxOfOrNull { it.end } ?: 0, chosen.maxOfOrNull { it.second } ?: 0)
    for (slot in 11..last.coerceAtMost(16)) {
        if (!mini || week.any { slot in it.start..it.end }) add(slot..slot)
    }
}

private fun periodName(first: Int, last: Int) = if (first == last) "第${first}节" else "第${first}至${last}节"

@Composable
private fun liveRoom(flag: String, room: String, width: Dp): String {
    val label = "$flag · $room"
    val style = LocalTextStyle.current.copy(fontSize = 10.sp, lineHeight = 12.sp)
    val textWidth = rememberTextMeasurer().measure(label, style, maxLines = 1).size.width
    // Keep the room number visible first. The outline and fill still distinguish next and current.
    return if (with(LocalDensity.current) { textWidth.toDp() } <= width - 8.dp) label else room
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PairedSchedule(
    monday: LocalDate, selected: LocalDate, week: List<Course>, days: Int, live: TeachingDay?,
    rowHeight: Dp, mini: Boolean, choose: (LocalDate) -> Unit,
    add: ((LocalDate, Int) -> Unit)? = null, open: (List<Course>) -> Unit,
    chosen: Set<Pair<LocalDate, Int>> = emptySet(),
    onHold: ((LocalDate, Int) -> Unit)? = null,
    onToggle: ((LocalDate, Int) -> Unit)? = null,
    guideId: String? = null, vertical: ScrollState? = null
) {
    val groups = remember(week) { week.groupBy { it.date } }
    val rows = scheduleRows(week, mini, chosen)
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val head = if (mini) 34.dp * scale else 28.dp * scale
    val timeWidth = 36.dp * scale
    val look = LocalLook.current
    val accent = look.accent
    val muted = if (mini) look.homeLabel(weekMuted) else weekMuted
    val currentDay = if (mini) look.homeLabel(accent) else accent
    val green = if (look.dark) Color(0xff65e3bd) else Color(0xff006a56)
    val purple = if (look.dark) Color(0xffd1b6ff) else Color(0xff6840aa)
    val warning = if (look.dark) Color(0xffffc16f) else Color(0xff914d00)
    val shape = RoundedCornerShape(if (mini) 9.dp else 12.dp)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxOf(if (mini) 34.dp * scale else 58.dp * scale, (maxWidth - timeWidth) / days)
        val horizontal = rememberScrollState()
        val guide = rememberSlotGuide(guideId, monday, days, rows, groups, chosen,
            vertical, horizontal, head, rowHeight, width)
        Row {
            Column(Modifier.width(timeWidth), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(head), contentAlignment = Alignment.Center) {
                    if (!mini) Text("节", color = weekMuted, fontSize = 11.sp)
                }
                rows.forEach { slots ->
                    Box(Modifier.height(rowHeight), contentAlignment = Alignment.Center) {
                        val label = if (slots.first == slots.last) slots.first.toString() else "${slots.first}–${slots.last}"
                        Text(label, color = muted, fontSize = 11.sp)
                    }
                }
            }
            Row(Modifier.weight(1f).horizontalScroll(horizontal)) {
                repeat(days) { index ->
                    val date = monday.plusDays(index.toLong())
                    Column(Modifier.width(width)) {
                        val current = selected == date
                        val separator = if (width < 39.dp * scale) "\n" else " "
                        Box(Modifier.fillMaxWidth().height(head).clip(shape).clickable(enabled = onToggle == null) { choose(date) },
                            contentAlignment = Alignment.Center) {
                            Text("${weekDays[index]}$separator${date.dayOfMonth}", fontSize = 12.sp,
                                lineHeight = 15.sp, color = if (current) currentDay else muted,
                                textAlign = TextAlign.Center,
                                fontWeight = if (current) FontWeight.Bold else FontWeight.Medium)
                        }
                        rows.forEach { slots ->
                            val items = groups[date].orEmpty().filter { it.start <= slots.last && it.end >= slots.first }
                            val free = slots.filter { slot -> items.none { slot in it.start..it.end } }
                            val first = free.firstOrNull()
                            val checked = free.any { (date to it) in chosen }
                            val picking = first != null && onToggle != null
                            val hold: (() -> Unit)? = if (!picking && first != null && onHold != null) {
                                { onHold(date, first) }
                            } else null
                            val tap: (() -> Unit)? = when {
                                first != null && onToggle != null -> ({ onToggle(date, first) })
                                items.isNotEmpty() -> ({ open(items) })
                                first != null && add != null -> ({ add(date, first) })
                                else -> hold
                            }
                            val cell = Modifier.fillMaxWidth().height(rowHeight).padding(1.5.dp).clip(shape)
                            val action = if (tap == null) Modifier else Modifier.combinedClickable(
                                onLongClickLabel = if (hold != null) "多选${periodName(free.first(), free.last())}" else null,
                                onLongClick = hold, onClick = tap
                            ).semantics {
                                if (picking) this.selected = checked
                            }
                            if (items.isEmpty()) {
                                if (tap == null) Spacer(cell) else {
                                    val desc = if (picking) periodName(slots.first, slots.last) + "选择时段"
                                        else "第${slots.first}节添加课程"
                                    val highlight = if (checked) Modifier.background(look.mist, shape)
                                        .border(1.5.dp, accent, shape) else Modifier
                                    Box(cell.slotGuide(guide, date, slots.first).then(highlight).then(action).semantics {
                                        contentDescription = date.shortDate() + desc
                                    }, contentAlignment = Alignment.Center) {
                                        if (checked) Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = accent)
                                    }
                                }
                            } else {
                                val phase = live?.takeIf { it.matches(items, slots) }
                                val item = phase?.focused?.firstOrNull { it in items } ?: items.first()
                                // Different lessons in the two halves of a row may not overlap.
                                val clash = items.size > 1 && slots.any { slot ->
                                    items.count { slot in it.start..it.end } > 1
                                }
                                val strong = phase?.active == true && !clash && !checked
                                val tone = when {
                                    checked -> accent
                                    clash -> warning
                                    phase != null -> green
                                    !mini -> weekInk
                                    else -> when (Math.floorMod(item.title.hashCode(), 3)) {
                                        0 -> accent
                                        1 -> purple
                                        else -> green
                                    }
                                }
                                val surface = when {
                                    checked -> Modifier.background(look.mist, shape).border(1.5.dp, accent, shape)
                                    strong -> Modifier.skinPill(shape, active = true)
                                    mini || phase != null || clash -> {
                                        val tint = if (mini && look.glass) tone.copy(alpha = .15f)
                                            else lerp(look.surface, tone, .12f).copy(alpha = if (look.glass) .91f else 1f)
                                        val fill = Modifier.background(tint)
                                        if (phase != null || clash) fill.border(1.4.dp, tone, shape) else fill
                                    }
                                    else -> Modifier.background(look.mist.copy(alpha = .65f))
                                }
                                val color = when {
                                    strong -> look.onAccent
                                    mini -> look.homeLabel(tone)
                                    else -> tone
                                }
                                val room = item.room.trim()
                                val detail = when {
                                    checked -> "已选第${first}节"
                                    picking -> "可选第${first}节"
                                    clash -> "冲突×${items.size}"
                                    items.size > 1 -> "共${items.size}门"
                                    !mini && phase != null && room.isNotEmpty() -> liveRoom(phase.flag, room, width)
                                    phase != null -> phase.flag
                                    !mini && rowHeight >= 48.dp * scale -> room
                                    else -> ""
                                }
                                val title = item.title
                                val desc = date.shortDate() + items.joinToString("、") {
                                    periodName(maxOf(it.start, slots.first), minOf(it.end, slots.last)) + "，" + it.title +
                                        if (!mini && it.room.isNotBlank()) "，${it.room}" else ""
                                } + (if (clash) "，时间冲突" else "") + (phase?.let { "，${it.flag}" } ?: "") +
                                    if (picking) "，第${first}节选择时段" else ""
                                Column(cell.then(surface).then(action).semantics { contentDescription = desc },
                                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(title, color = color, fontWeight = FontWeight.SemiBold,
                                        fontSize = if (wideTablet) 14.sp else 12.sp, lineHeight = 15.sp,
                                        maxLines = if (!picking && (mini || rowHeight >= 58.dp * scale)) 2 else 1,
                                        textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
                                    if (detail.isNotBlank()) Text(detail, color = if (picking) accent else if (mini || phase != null || clash) color else weekMuted,
                                        fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1,
                                        overflow = if (!mini && detail == room) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
