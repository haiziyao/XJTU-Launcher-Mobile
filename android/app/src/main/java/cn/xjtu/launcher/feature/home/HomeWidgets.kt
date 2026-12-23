package cn.xjtu.launcher.feature.home

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.AgendaEvent
import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import java.time.LocalDate

private val widgets = with(Icons.Rounded) {
    listOf("日历" to CalendarToday, "微课表" to CalendarViewWeek, "待办" to CheckBox, "考试" to School)
}
@Composable
internal fun QuickDock(pins: List<String>, open: (String) -> Unit) {
    val tone = lerp(ink, blue, .43f)
    BoxWithConstraints(Modifier.padding(horizontal = 15.dp).fillMaxWidth().skinPanel(cardShape, strong = true)) {
        val searchSize = 48.dp
        val inset = if (maxWidth < 320.dp) 5.dp else 8.dp
        val available = maxWidth - inset * 2 - searchSize
        val minWidth = with(androidx.compose.ui.platform.LocalDensity.current) {
            maxOf(56.dp, 11.sp.toDp() * 4 + 4.dp)
        }
        val itemWidth = available / (available / minWidth).toInt().coerceIn(1, if (maxWidth < 370.dp) 4 else 5)
        Row(Modifier.padding(start = inset, end = inset + searchSize, top = 5.dp, bottom = 5.dp)
            .fillMaxWidth().horizontalScroll(rememberScrollState())) {
            pins.forEach { id ->
                val (_, name, icon) = shortcutCatalog.first { it.id == id }
                Column(Modifier.width(itemWidth).clip(cellShape).clickable { open(id) }.padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(icon, null, Modifier.size(22.dp), tone)
                    Text(name, fontSize = 11.sp, lineHeight = 16.sp, color = tone,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        LauncherIconButton({ open("搜索") }, Modifier.align(Alignment.CenterEnd).padding(end = inset)
            .size(searchSize).skinPanel(CircleShape, strong = true, print = false)) {
            Icon(Icons.Rounded.Search, "搜索", tint = blue)
        }
    }
}

@Composable
internal fun WidgetTabs(tab: Int, enabledTabs: List<Int>, compact: Boolean, choose: (Int) -> Unit, manage: () -> Unit) {
    val tabHeight = if (compact) 42.dp else 48.dp
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BoxWithConstraints(Modifier.weight(1f)) {
            val width = maxWidth / enabledTabs.size
            val left by animateDpAsState(width * enabledTabs.indexOf(tab).coerceAtLeast(0),
                spring(.82f, 510f), label = "切换组件")
            val labelWidth = with(androidx.compose.ui.platform.LocalDensity.current) { 46.sp.toDp() }
            val showLabel = width >= labelWidth
            val showIcon = !showLabel || width >= labelWidth + 22.dp
            Box(Modifier.offset(x = left).width(width).height(tabHeight)
                .background(paper, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)))
            Row(Modifier.fillMaxWidth()) {
                enabledTabs.forEach { index ->
                    val (title, icon) = widgets[index]
                    val tint = if (index == tab) blue else secondary
                    Row(Modifier.weight(1f).height(tabHeight).clip(RoundedCornerShape(18.dp))
                        .selectable(selected = index == tab, role = Role.Tab) { choose(index) },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        if (showIcon) Icon(icon, if (showLabel) null else title, Modifier.size(16.dp), tint)
                        if (showIcon && showLabel) Spacer(Modifier.width(4.dp))
                        if (showLabel) Text(title, color = tint, fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
        LauncherIconButton(manage, Modifier.size(tabHeight)) { Icon(Icons.Rounded.Add, "选择首页组件", tint = blue) }
    }
}

@Composable
internal fun WidgetPicker(enabledTabs: List<Int>, close: () -> Unit, choose: (List<Int>) -> Unit) {
    var draft by remember { mutableStateOf(enabledTabs.toSet()) }
    LauncherSheet("选择首页组件", close) { dismiss ->
        Text("可多选，至少保留一项", color = secondary, fontSize = 13.sp)
        widgets.forEachIndexed { index, (title, icon) ->
            val checked = index in draft
            val enabled = !checked || draft.size > 1
            Row(Modifier.fillMaxWidth().skinPanel(print = false)
                .toggleable(value = checked, enabled = enabled, role = Role.Checkbox) {
                    draft = if (it) draft + index else draft - index
                }.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = blue)
                Text(title, Modifier.weight(1f).padding(start = 12.dp), color = ink)
                Checkbox(checked, onCheckedChange = null, enabled = enabled,
                    colors = CheckboxDefaults.colors(checkedColor = blue, disabledCheckedColor = blue.copy(alpha = .6f)))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LauncherTextButton(dismiss, Modifier.weight(1f)) { Text("取消") }
            LauncherButton({ choose(draft.sorted()); dismiss() }, Modifier.weight(1f)) { Text("完成") }
        }
    }
}

@Composable
internal fun AgendaBubble(
    day: LocalDate, courses: List<Course>, events: List<AgendaEvent>, status: String?,
    close: () -> Unit, openWeek: () -> Unit, tabsBottom: Int = 0
) {
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val position = remember(density, tabsBottom) { AgendaPosition(density, tabsBottom) }
    val fill = if (LocalLook.current.glass) LocalLook.current.dialogSurface else Color.White
    val width = (config.screenWidthDp.dp - 28.dp).coerceIn(1.dp, 252.dp)
    val limit = (config.screenHeightDp.dp / 2 - 56.dp).coerceIn(48.dp, 310.dp)
    Popup(popupPositionProvider = position, onDismissRequest = close,
        properties = PopupProperties(focusable = true)) {
        Box(Modifier.width(width).drawBehind {
            val tip = position.placement.tip.toFloat()
            val below = position.placement.below
            val arrow = 8.dp.toPx()
            val base = if (below) arrow + 1f else size.height - arrow - 1f
            drawPath(Path().apply {
                moveTo(tip, if (below) 0f else size.height)
                lineTo(tip - arrow, base)
                lineTo(tip + arrow, base)
                close()
            }, fill)
        }.padding(vertical = 8.dp)) {
            Surface(shape = RoundedCornerShape(18.dp), color = fill, shadowElevation = 5.dp) {
                Column(Modifier.fillMaxWidth().heightIn(max = limit).verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(day.label(), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = ink)
                    if (status != null) Text(status, fontSize = 12.sp, color = secondary)
                    else if (courses.isEmpty() && events.isEmpty()) Text("当天暂无安排", color = secondary)
                    courses.forEach { course ->
                        Row(Modifier.fillMaxWidth().clip(cellShape).clickable { close(); openWeek() }.padding(vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("${course.start}–${course.end} 节", color = secondary, fontSize = 12.sp)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(course.title, color = blue, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(course.room.ifBlank { "地点待定" }, color = secondary, fontSize = 12.sp)
                            }
                        }
                    }
                    events.forEach { event ->
                        Text(event.title, fontWeight = FontWeight.SemiBold, color = if (event.exam) examColor else ink)
                        Text(listOf(event.time, event.detail).filter { it.isNotBlank() }.joinToString(" · "),
                            color = secondary, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
internal fun MiniSchedule(date: LocalDate, courses: List<Course>, status: String?, panelHeight: Dp, openWeek: () -> Unit) {
    val monday = date.minusDays(date.dayOfWeek.value - 1L)
    val week = courses.filter { it.date in monday..monday.plusDays(6) }.sortedBy { it.start }
    val days = if (week.any { it.date.dayOfWeek.value > 5 } || date.dayOfWeek.value > 5) 7 else 5
    val rows = maxOf(5, ((week.maxOfOrNull { it.end } ?: 0) + 1) / 2)
    val tint = lerp(Color.White, LocalLook.current.petal, .16f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("${monday.monthValue}月${monday.dayOfMonth}日起", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = ink)
        LauncherTextButton(openWeek) { Text("完整课表 ›", color = blue) }
    }
    if (status != null) Text(status, color = secondary, fontSize = 12.sp)
    Column(Modifier.padding(bottom = 8.dp)) {
        val timeWidth = with(LocalDensity.current) { maxOf(36.dp, 32.sp.toDp()) }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stacked = (maxWidth - timeWidth) / days < with(LocalDensity.current) { 32.sp.toDp() }
            Row {
                Spacer(Modifier.width(timeWidth))
                repeat(days) { i ->
                    val day = monday.plusDays(i.toLong())
                    val separator = if (stacked) "\n" else " "
                    Text("${weekdays[i]}$separator${day.dayOfMonth}", Modifier.weight(1f), textAlign = TextAlign.Center,
                        lineHeight = 16.sp,
                        color = if (day == date) blue else secondary, fontSize = 12.sp)
                }
            }
        }
        repeat(rows) { row ->
            val first = row * 2 + 1
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$first–${first+1}", Modifier.width(timeWidth), fontSize = 11.sp, color = secondary)
                repeat(days) { i ->
                    val day = monday.plusDays(i.toLong())
                    val items = week.filter { it.date == day && it.start <= first + 1 && it.end >= first }
                    var show by remember(day, first) { mutableStateOf(false) }
                    val active = items.isNotEmpty() && day == date && items.first() == week.firstOrNull { it.date == day }
                    Box(Modifier.weight(1f).height(((panelHeight - 80.dp) / 5).coerceIn(46.dp, 58.dp)).padding(2.dp), contentAlignment = Alignment.Center) {
                        if (items.isNotEmpty()) {
                            val surface = if (active) Modifier.skinPill(cellShape, active = true)
                                else Modifier.clip(cellShape).background(Brush.linearGradient(listOf(Color(0xfff7f9fc), tint)))
                            Box(Modifier.fillMaxSize().then(surface).clickable { show = true }, contentAlignment = Alignment.Center) {
                                Text(items.first().title, textAlign = TextAlign.Center, fontSize = 12.sp, lineHeight = 15.sp,
                                    color = if (active) Color.White else ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                            if (show) AgendaBubble(day, items, emptyList(), null, { show = false }, openWeek)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun EventPanel(exams: Boolean, events: List<AgendaEvent>, today: LocalDate, status: String?, show: (LocalDate) -> Unit) {
    val pending = events.filter { it.exam == exams && (!exams || it.date >= today) }.sortedWith(compareBy({ it.date }, { it.time }))
    Column(Modifier.fillMaxWidth().padding(8.dp)) {
        Text(if (exams) "近期考试" else "近期作业", fontWeight = FontWeight.Bold, color = ink)
        if (status != null) Text(status, color = secondary)
        else if (pending.isEmpty()) Text("暂无记录", Modifier.padding(vertical = 16.dp), color = secondary)
        pending.forEach { item ->
            val days = item.date.toEpochDay() - today.toEpochDay()
            val tone = deadlineColor(days)
            val due = when (days) {
                0L -> "今天"
                1L -> "明天"
                else -> "${item.date.monthValue}月${item.date.dayOfMonth}日"
            }
            Row(Modifier.fillMaxWidth().clip(cellShape).clickable { show(item.date) }
                .heightIn(min = 42.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(item.title, Modifier.weight(1f), color = ink, fontSize = 14.sp,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Spacer(Modifier.width(6.dp))
                Text((due + " " + (if (exams) item.time else item.time.take(5))).trim(), color = tone, fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            HorizontalDivider(color = LocalLook.current.mist)
        }
    }
}

internal fun deadlineColor(days: Long) = when {
    days <= 3 -> Color(0xffc93342)
    days <= 7 -> Color(0xffa66c00)
    else -> ink
}
