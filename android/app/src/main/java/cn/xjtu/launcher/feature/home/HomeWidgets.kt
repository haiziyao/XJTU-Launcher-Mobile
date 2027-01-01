package cn.xjtu.launcher.feature.home

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import cn.xjtu.launcher.feature.schedule.LiveSummary
import cn.xjtu.launcher.feature.schedule.PairedSchedule
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.feature.campus.EventRow
import cn.xjtu.launcher.feature.campus.ExamPlace
import cn.xjtu.launcher.guides.guideTarget
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import java.time.LocalDate

private val widgets = with(Icons.Rounded) {
    listOf("日历" to CalendarToday, "微课表" to CalendarViewWeek, "待办" to CheckBox, "考试" to School)
}
private const val ROTATE = "rotateWidgets"

@Composable
internal fun Modifier.widgetRotation(
    tab: Int, enabledTabs: List<Int>, paused: Boolean, advance: (Int) -> Unit
): Modifier {
    val context = LocalContext.current
    val window = LocalWindowInfo.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val enabled = remember(context, paused) {
        !paused && context.getSharedPreferences("home", 0).getBoolean(ROTATE, true)
    }
    if (enabledTabs.size < 2) return this
    var touching by remember { mutableStateOf(false) }
    var gesture by remember { mutableIntStateOf(0) }
    val next by rememberUpdatedState(advance)
    val armedGesture = gesture
    if (enabled && !touching && window.isWindowFocused) LaunchedEffect(tab, enabledTabs, armedGesture, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(6_000L)
            val accessibility = context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
            // A quick down/up can complete before recomposition cancels the old timer.
            if (gesture == armedGesture && !touching && window.isWindowFocused && accessibility?.isTouchExplorationEnabled != true) {
                next(enabledTabs[(enabledTabs.indexOf(tab) + 1) % enabledTabs.size])
            }
        }
    }
    // Observe even taps that begin and end within one frame. Never consume the calendar or grid's drag.
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            gesture++
            touching = true
            try {
                while (awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }) Unit
            } finally {
                touching = false
            }
        }
    }
}

@Composable
private fun Modifier.homeHighlight(shape: Shape): Modifier {
    val look = LocalLook.current
    return background(look.accent.copy(alpha = if (look.dark) .17f else .13f), shape)
        .border(1.dp, look.accent.copy(alpha = .45f), shape)
}

@Composable
internal fun QuickDock(pins: List<String>, open: (String) -> Unit) {
    val tone = lerp(ink, blue, .43f)
    val split = landscape
    BoxWithConstraints(Modifier.padding(horizontal = if (split) 0.dp else 15.dp)
        .fillMaxWidth().homePanel(cardShape)) {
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
        val search = Modifier.align(Alignment.CenterEnd).padding(end = inset).size(searchSize)
            .guideTarget("home.shortcuts.1")
        LauncherIconButton({ open("搜索") }, if (LocalLook.current.glass) search.homeHighlight(CircleShape)
            else search.skinPanel(CircleShape, strong = true, print = false)) {
            Icon(Icons.Rounded.Search, "搜索", tint = blue)
        }
    }
}

@Composable
internal fun WidgetTabs(tab: Int, enabledTabs: List<Int>, compact: Boolean, choose: (Int) -> Unit, manage: () -> Unit) {
    val tabHeight = if (compact) 42.dp else 48.dp
    Row(Modifier.fillMaxWidth().guideTarget("home.widgets.1"), verticalAlignment = Alignment.CenterVertically) {
        BoxWithConstraints(Modifier.weight(1f)) {
            val width = maxWidth / enabledTabs.size
            val left by animateDpAsState(width * enabledTabs.indexOf(tab).coerceAtLeast(0),
                spring(.82f, 510f), label = "切换组件")
            // Reserve room for all three characters of 微课表. Drop the optional
            // icon first, then scale the four labels together to fit the actual cell.
            val density = LocalDensity.current
            val labelSize = with(density) {
                minOf(14f, ((width - 8.dp).coerceAtLeast(24.dp) / 3f).toSp().value).sp
            }
            val showIcon = with(density) { width >= labelSize.toDp() * 3 + 28.dp }
            val shape = RoundedCornerShape(16.dp)
            val look = LocalLook.current
            val indicator = Modifier.offset(x = left).width(width).height(tabHeight)
                .padding(horizontal = 2.dp, vertical = 4.dp)
            Box(if (look.glass) indicator.homeHighlight(shape)
                else indicator.background(lerp(look.surface, blue, if (look.dark) .16f else .11f), shape))
            Row(Modifier.fillMaxWidth()) {
                enabledTabs.forEach { index ->
                    val (title, icon) = widgets[index]
                    val tint = if (index == tab) blue else secondary
                    Row(Modifier.weight(1f).height(tabHeight).clip(shape)
                        .selectable(selected = index == tab, role = Role.Tab) { choose(index) },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        if (showIcon) {
                            Icon(icon, null, Modifier.size(16.dp), tint)
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(title, color = tint, fontSize = labelSize, lineHeight = labelSize * 1.35f, letterSpacing = 0.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        LauncherIconButton(manage, Modifier.size(tabHeight)) { Icon(Icons.Rounded.Add, "选择首页组件", tint = blue) }
    }
}

@Composable
internal fun WidgetPicker(enabledTabs: List<Int>, close: () -> Unit, choose: (List<Int>) -> Unit) {
    cn.xjtu.launcher.guides.PauseGuides()
    var draft by remember { mutableStateOf(enabledTabs.toSet()) }
    val prefs = LocalContext.current.getSharedPreferences("home", 0)
    var rotate by remember { mutableStateOf(prefs.getBoolean(ROTATE, true)) }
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
        Row(Modifier.fillMaxWidth().toggleable(rotate, enabled = draft.size > 1,
            role = Role.Switch) { rotate = it }.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("自动轮播", color = ink)
                Text(if (draft.size > 1) "每 6 秒切换，操作时暂停" else "选择至少两个组件后可用",
                    color = secondary, fontSize = 12.sp)
            }
            Switch(checked = rotate, onCheckedChange = null, enabled = draft.size > 1)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LauncherTextButton(dismiss, Modifier.weight(1f)) { Text("取消") }
            LauncherButton({
                prefs.edit().putBoolean(ROTATE, rotate).apply()
                choose(draft.sorted())
                dismiss()
            }, Modifier.weight(1f)) { Text("完成") }
        }
    }
}

@Composable
internal fun AgendaBubble(
    day: LocalDate, courses: List<Course>, events: List<AgendaEvent>, status: String?,
    dismiss: () -> Unit, openWeek: () -> Unit, tabsBottom: Int = 0, automatic: Boolean = false
) {
    cn.xjtu.launcher.guides.PauseGuides()
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val position = remember(density, tabsBottom) { AgendaPosition(density, tabsBottom) }
    val look = LocalLook.current
    val fill = if (look.glass) look.dialogSurface else look.surface
    val width = (config.screenWidthDp.dp - 28.dp).coerceIn(1.dp, 252.dp)
    val limit = (config.screenHeightDp.dp / 2 - 56.dp).coerceIn(48.dp, 310.dp)
    Popup(popupPositionProvider = position, onDismissRequest = dismiss,
        properties = PopupProperties(focusable = !automatic, dismissOnClickOutside = !automatic)) {
        Box(Modifier.width(width).drawBehind {
            val tip = position.placement.tip.toFloat()
            val below = position.placement.below
            val arrow = 8.dp.toPx()
            val base = if (below) arrow + 1f else size.height - arrow - 1f
            drawPath(Path().apply {
                moveTo(tip, if (below) 0f else size.height)
                lineTo(tip - arrow, base)
                lineTo(tip + arrow, base)
                // Close the triangle path. Dismissing the card here would hide it on its first draw.
                this.close()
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
                        Row(Modifier.fillMaxWidth().clip(cellShape).clickable { dismiss(); openWeek() }.padding(vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("${course.start}–${course.end} 节", color = secondary, fontSize = 12.sp)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(course.title, color = blue, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(course.room.ifBlank { "地点待定" }, color = secondary, fontSize = 12.sp)
                            }
                        }
                    }
                    events.forEach { event ->
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(event.title, fontWeight = FontWeight.SemiBold, color = ink)
                            if (event.exam) {
                                Text(event.time.ifBlank { "时间待定" }, color = blue, fontSize = 13.sp)
                                ExamPlace(event, home = true)
                            } else {
                                Text(listOf(event.time.ifBlank { "时间待定" }, event.detail)
                                    .filter { it.isNotBlank() }.joinToString(" · "), color = secondary, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun MiniSchedule(date: LocalDate, courses: List<Course>, status: String?, panelHeight: Dp, openWeek: () -> Unit) =
    MiniSchedule(date, courses, status, panelHeight, {}, openWeek)

@Composable
internal fun MiniSchedule(
    date: LocalDate, courses: List<Course>, status: String?, panelHeight: Dp,
    select: (LocalDate) -> Unit, openWeek: () -> Unit
) {
    val monday = date.minusDays(date.dayOfWeek.value - 1L)
    val week = courses.filter { it.date in monday..monday.plusDays(6) }.sortedBy { it.start }
    val days = if (week.any { it.date.dayOfWeek.value > 5 } || date.dayOfWeek.value > 5) 7 else 5
    val live = rememberTeachingDay(date, courses)
    var selected by remember(week) { mutableStateOf<List<Course>>(emptyList()) }
    fun openDate(day: LocalDate) {
        if (day != date) select(day)
        openWeek()
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("${monday.monthValue}月${monday.dayOfMonth}日起", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = ink)
        LauncherTextButton(openWeek) { Text("完整课表 ›", color = blue) }
    }
    if (status != null) Text(status, color = secondary, fontSize = 12.sp)
    // Previewing a course does not change the selected day. Capture it before dismissal clears the list.
    selected.firstOrNull()?.date?.let { day ->
        AgendaBubble(day, selected, emptyList(), null, { selected = emptyList() }, { openDate(day) })
    }
    val height = maxOf(((panelHeight - 122.dp) / rowsFor(week)).coerceIn(46.dp, 60.dp),
        46.dp * LocalDensity.current.fontScale)
    PairedSchedule(monday, date, week, days, live, height, true, ::openDate, open = { selected = it })
    Spacer(Modifier.height(6.dp))
    LiveSummary(live, mini = true)
}

private fun rowsFor(week: List<Course>) = 5 + (11..16).count { n -> week.any { n in it.start..it.end } }

@Composable
internal fun EventPanel(
    exams: Boolean, events: List<AgendaEvent>, today: LocalDate, status: String?, unknown: Int,
    openAll: (() -> Unit)?, show: (LocalDate) -> Unit
) {
    val items = remember(events, exams) { events.filter { it.exam == exams } }
    val now = campusNow(remember(items) { items.flatMap { it.transitions() } })
    val pending = items.filter { it.phase(now, today) != EventPhase.Past }.agendaOrder(now, today) { it }
    val title = if (exams) "考试" else "作业"
    Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("近期$title", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = ink)
            if (openAll != null) LauncherTextButton(openAll) { Text("全部$title ›", color = blue) }
        }
        if (status != null) Text(status, color = secondary)
        else if (pending.isEmpty() && unknown == 0) Text("暂无近期$title", Modifier.padding(vertical = 16.dp), color = secondary)
        pending.forEachIndexed { index, item ->
            EventRow(item, today, now, index == 0 || item.phase(now, today) == EventPhase.Active, home = true) { show(item.date) }
            HorizontalDivider(color = if (LocalLook.current.glass) ink.copy(alpha = .12f) else LocalLook.current.mist)
        }
        if (unknown > 0 && openAll != null) LauncherTextButton(openAll) {
            Text(if (exams) "另有 $unknown 场考试待定 ›" else "另有 $unknown 项截止时间待定 ›", color = blue)
        }
    }
}
