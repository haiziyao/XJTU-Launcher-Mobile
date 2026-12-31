package cn.xjtu.launcher.feature.home

import cn.xjtu.launcher.design.*
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.feature.campus.EventRow
import cn.xjtu.launcher.guides.LocalGuideActive
import cn.xjtu.launcher.guides.guideTarget
import cn.xjtu.launcher.design.components.LauncherIconButton
import cn.xjtu.launcher.design.components.LauncherTextButton
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.delay

internal val ink: Color @Composable get() = LocalLook.current.inkColor
internal val taskColor: Color @Composable get() = if (LocalLook.current.dark) Color(0xffffc16f) else Color(0xffe8a344)
internal val examColor: Color @Composable get() = if (LocalLook.current.dark) Color(0xffff9da6) else Color(0xffe46262)
internal val secondary: Color @Composable get() = LocalLook.current.run { homeLabel(mutedColor) }
internal val blue: Color @Composable get() = LocalLook.current.run { homeLabel(accent) }
internal val paper: Color @androidx.compose.runtime.Composable get() = LocalLook.current.panel
internal val cardShape = RoundedCornerShape(24.dp)
internal const val weekdays = "一二三四五六日"

@Composable
private fun Modifier.weekBadge(alpha: Float): Modifier {
    val look = LocalLook.current
    return if (look.glass) homePanel(CircleShape, strong = false, print = false)
        else background(look.surface.copy(alpha), CircleShape)
}

internal fun LocalDate.label() = "${monthValue}月${dayOfMonth}日 星期${weekdays[dayOfWeek.value - 1]}"

// Each opening owns its timeout. A manual tap can replace an automatic card for the same date.
private class DayCard(val day: LocalDate, val automatic: Boolean = false)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Today(
    date: LocalDate,
    select: (LocalDate) -> Unit,
    courses: List<Course>,
    wallpaper: Boolean = true,
    today: LocalDate = LocalDate.now(ZoneId.of("Asia/Shanghai")),
    termStart: LocalDate? = null,
    changeWallpaper: (() -> Unit)? = null,
    status: String? = null,
    refresh: (() -> Unit)? = null,
    events: List<AgendaEvent> = emptyList(),
    agendaStatus: String? = null,
    pendingExams: Int = 0,
    pendingTasks: Int = 0,
    pins: List<String> = pinnedIds(null),
    shortcut: ((String) -> Unit)? = null,
    initialAgenda: LocalDate? = null,
    openWeek: () -> Unit,
) {
    val heading = if (wallpaper) LocalLook.current.foreground else ink
    val eventsByDay = remember(events) { events.groupBy { it.date } }
    val byDate = remember(courses) { courses.sortedBy { it.start }.groupBy { it.date } }
    var mark by rememberSaveable { mutableIntStateOf(0) }
    val week = termStart?.takeUnless { it > today }?.let { ChronoUnit.WEEKS.between(it, today) + 1 }
    var manage by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("home", 0) }
    var enabledTabs by remember(prefs) {
        val saved = prefs.getStringSet("widgetTabs", null).orEmpty()
            .mapNotNull { it.toIntOrNull() }.filter { it in 0..3 }.sorted()
        mutableStateOf(saved.ifEmpty {
            if (prefs.contains("examsTab")) listOf(0, 1, if (prefs.getBoolean("examsTab", false)) 3 else 2)
            else listOf(0, 1, 2, 3)
        })
    }
    var selectedTab by rememberSaveable { mutableIntStateOf(enabledTabs.first()) }
    // Browsing never selects a date or fetches another timetable week.
    var browsing by remember(today) { mutableStateOf<YearMonth?>(null) }
    var bubble by remember(today) {
        mutableStateOf(when {
            initialAgenda != null -> DayCard(initialAgenda)
            selectedTab == 0 && 0 in enabledTabs -> DayCard(today, automatic = true)
            else -> null
        })
    }
    fun showDay(day: LocalDate) {
        browsing = null
        bubble = DayCard(day)
        // Without a calendar cell the header anchors the card over the current widget.
        if (0 in enabledTabs) selectedTab = 0
        select(day)
    }
    fun browseMonth(month: YearMonth) {
        // Returning to the selected month ends browsing without fetching a different timetable week.
        browsing = month.takeUnless { it == YearMonth.from(date) }
        bubble = null
    }
    if (landscape) {
        val live = rememberTeachingDay(date, courses)
        val daily = byDate[date].orEmpty()
        val now = campusNow(remember(events) { events.flatMap { it.transitions() } })
        val ordered = remember(events, now, today) { events.agendaOrder(now, today) { it } }
        val entries = ordered.filter { it.date == date }
        val upcoming = if (wideTablet) ordered.filter {
            it.date != date && it.phase(now, today) != EventPhase.Past
        }.take(4) else emptyList()
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("今天", color = heading, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { select(today); browsing = null })
                Text(today.label(), Modifier.weight(1f), color = heading, fontSize = 13.sp, maxLines = 1)
                if (week != null && LocalDensity.current.fontScale <= 1.4f) {
                    Text("第 $week 周", Modifier.weekBadge(.85f)
                        .padding(horizontal = 9.dp, vertical = 2.dp), color = blue, fontSize = 12.sp)
                }
                if (refresh != null) LauncherIconButton(refresh, Modifier.homePanel(CircleShape, strong = false, print = false)) {
                    Icon(Icons.Rounded.Refresh, "刷新日程", tint = ink)
                }
                if (changeWallpaper != null) LauncherIconButton(changeWallpaper, Modifier.homePanel(CircleShape, strong = false, print = false)) {
                    Icon(Icons.Rounded.Image, "切换壁纸", tint = ink)
                }
            }
            SplitPanes(Modifier.padding(top = 5.dp), left = .5f, first = {
                BoxWithConstraints(Modifier.fillMaxSize().homePanel(cardShape)) {
                    val month = browsing ?: YearMonth.from(date)
                    val rows = (month.atDay(1).dayOfWeek.value - 1 + month.lengthOfMonth() + 6) / 7
                    // Give the dates priority over the legend on short windows.
                    val withLegend = (maxHeight - 132.dp) / rows
                    val cell = if (withLegend < 38.dp) ((maxHeight - 80.dp) / rows).coerceIn(28.dp, 38.dp)
                        else withLegend.coerceAtMost(134.dp)
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp)) {
                        CalendarPanel(date, { browsing = null; bubble = null; select(it) }, today, cell, true,
                            browsing, ::browseMonth, null, {}, byDate, eventsByDay, mark,
                            status ?: agendaStatus, { mark = (mark + 1) % 3 }, openWeek)
                    }
                }
            }, second = {
                Column(Modifier.weight(1f).fillMaxWidth().homePanel(cardShape)
                    .verticalScroll(key(date) { rememberScrollState() }).padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${date.monthValue} 月 ${date.dayOfMonth} 日", Modifier.weight(1f),
                            color = ink, fontWeight = FontWeight.Bold)
                        LauncherTextButton(openWeek) { Text("完整课表 ›", color = blue) }
                    }
                    (status ?: agendaStatus)?.let { Text(it, color = secondary, fontSize = 12.sp) }
                    if (daily.isEmpty() && entries.isEmpty() && status == null && agendaStatus == null) {
                        Text("当天暂无安排", color = secondary)
                    }
                    daily.forEach { course ->
                        val focused = course in live?.focused.orEmpty()
                        Row(Modifier.fillMaxWidth().clip(cellShape).clickable(onClick = openWeek).padding(vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(19.dp), tint = blue)
                            Column(Modifier.weight(1f)) {
                                Text(course.title, color = ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text("第 ${course.start}–${course.end} 节 · ${course.room.ifBlank { "地点待定" }}",
                                    color = secondary, fontSize = 12.sp)
                            }
                            val label = if (focused) live?.flag else live?.startLabel(course.start)
                            if (label != null) Text(label, color = if (focused) blue else secondary, fontSize = 12.sp)
                        }
                        HorizontalDivider(color = LocalLook.current.mist)
                    }
                    entries.forEach { item ->
                        EventRow(item, today, now, emphasized = true, home = true) {
                            shortcut?.invoke(if (item.exam) "考试" else "思源学堂")
                        }
                    }
                    if (upcoming.isNotEmpty()) {
                        HorizontalDivider(color = LocalLook.current.mist)
                        Text("近期安排", Modifier.padding(top = 8.dp), color = ink, fontWeight = FontWeight.Bold)
                        upcoming.forEach { item ->
                            EventRow(item, today, now, emphasized = false, home = true) {
                                browsing = null
                                select(item.date)
                            }
                        }
                    }
                    Spacer(Modifier.height(5.dp))
                }
                if (shortcut != null) {
                    Spacer(Modifier.height(7.dp))
                    QuickDock(pins, shortcut)
                }
            })
        }
        return
    }
    val tab = selectedTab.takeIf { it in enabledTabs } ?: enabledTabs.first()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val resumeToday by rememberUpdatedState {
        if (!manage && bubble == null && 0 in enabledTabs) {
            selectedTab = 0
            browsing = null
            if (date != today) select(today)
            bubble = DayCard(today, automatic = true)
        }
    }
    DisposableEffect(lifecycle, today) {
        // A transient loss of focus (including a dialog) is not a new home visit.
        var stopped = false
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                stopped = true
                if (bubble?.automatic == true) bubble = null
            } else if (event == Lifecycle.Event.ON_RESUME && stopped) {
                stopped = false
                resumeToday()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // Wait for the selected date to match its grid cell. Data refreshes update the card in place.
    val automatic = bubble?.takeIf { it.automatic && tab == 0 && date == it.day && browsing == null }
    LaunchedEffect(automatic) {
        if (automatic != null) {
            delay(3_000)
            if (bubble === automatic) bubble = null
        }
    }
    BackHandler(enabled = automatic != null) { bubble = null }
    val look = LocalLook.current
    val density = LocalDensity.current
    var gap by remember { mutableIntStateOf(0) }
    var dock by remember { mutableIntStateOf(0) }
    val guideActive = LocalGuideActive.current
    fun rotationPaused() = guideActive || bubble != null || manage || (tab == 0 && browsing != null)
    BoxWithConstraints(Modifier.fillMaxSize().widgetRotation(tab, enabledTabs, paused = rotationPaused()) { next ->
        // A tap, foreground event or picker change may precede cancellation of this frame's timer.
        if (!rotationPaused() && tab == selectedTab && next in enabledTabs &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) selectedTab = next
    }) {
        val compact = maxHeight < 640.dp || maxWidth < 356.dp
        val rowHeight = (maxHeight * .066f).coerceIn(38.dp, 48.dp)
        val minimumHeight = rowHeight * 5 + if (compact) 114.dp else 134.dp
        // A sixth week or wrapped legend must not move the wallpaper on tab changes.
        var calendarHeight by remember(constraints, density, date, mark, enabledTabs) { mutableIntStateOf(0) }
        val panelHeight = maxOf(minimumHeight, with(density) { calendarHeight.toDp() })
        // Extend the landscape under both panels, outside the scroll viewport.
        if (look.season >= 0 && !look.hasImage) {
            SeasonScene(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .height(with(density) { (gap + dock).toDp() } + 74.dp), home = true)
        }
        Column(Modifier.fillMaxSize().padding(vertical = if (compact) 6.dp else 12.dp)) {
            // Keep the shortcut dock reachable when a six-row month or large type needs scrolling.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)) {
                    Row(Modifier.padding(horizontal = Spacing.page), verticalAlignment = Alignment.CenterVertically) {
                        BoxWithConstraints(Modifier.weight(1f).padding(end = 6.dp)) {
                            val measure = rememberTextMeasurer()
                            val dateStyle = look.body.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
                            val badgeStyle = look.body.copy(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold)
                            val badge = week?.let { "第 $it 周" }
                            val label = today.label()
                            val moveWeek = badge != null && (compact || with(density) {
                                measure.measure(label, dateStyle).size.width +
                                    measure.measure(badge, badgeStyle).size.width + 26.dp.roundToPx() > constraints.maxWidth
                            })
                            @Composable fun WeekLabel() {
                                if (badge != null) Text(badge, Modifier.padding(start = 7.dp)
                                    .weekBadge(.9f).padding(horizontal = 8.dp, vertical = 2.dp),
                                    color = blue, style = badgeStyle, maxLines = 1, softWrap = false)
                            }
                            Column {
                                FlowRow(verticalArrangement = Arrangement.Center) {
                                    Text("今天", Modifier.align(Alignment.CenterVertically)
                                        .then(if (0 in enabledTabs) Modifier.guideTarget("home.calendar.1") else Modifier)
                                        .clickable(enabled = 0 in enabledTabs, onClickLabel = "查看今日日程") { showDay(today) },
                                        color = heading, style = look.title)
                                    if (moveWeek) Box(Modifier.align(Alignment.CenterVertically)) { WeekLabel() }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(label, color = heading, style = dateStyle)
                                    // With the calendar widget hidden there is no date cell to anchor the same card.
                                    if (0 !in enabledTabs) bubble?.day?.let { day ->
                                        AgendaBubble(day, byDate[day].orEmpty(), eventsByDay[day].orEmpty(),
                                            status ?: agendaStatus, { bubble = null }, openWeek)
                                    }
                                    if (!moveWeek) WeekLabel()
                                }
                            }
                        }
                        if (refresh != null) {
                            LauncherIconButton(onClick = refresh, modifier = Modifier.homePanel(CircleShape, strong = false, print = false)) {
                                Icon(Icons.Rounded.Refresh, "刷新日程", tint = ink)
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                        if (changeWallpaper != null) {
                            LauncherIconButton(onClick = changeWallpaper, modifier = Modifier.homePanel(CircleShape, strong = false, print = false)) {
                                Icon(Icons.Rounded.Image, "切换壁纸", tint = ink)
                            }
                        }
                    }
                    Spacer(Modifier.height(if (compact) Spacing.related else Spacing.page))
                    Column(Modifier.padding(horizontal = Spacing.page).fillMaxWidth().homePanel(cardShape)) {
                        WidgetTabs(tab, enabledTabs, compact, {
                            if (it != tab) {
                                bubble = null
                                browsing = null
                                if (it == 0) select(today)
                                selectedTab = it
                            }
                        }) { bubble = null; manage = true }
                        AnimatedContent(tab, modifier = Modifier.fillMaxWidth().clipToBounds(), label = "首页组件", transitionSpec = {
                            val direction = if (targetState > initialState) 1 else -1
                            (slideInHorizontally(tween(230)) { direction * it } + fadeIn())
                                .togetherWith(slideOutHorizontally(tween(230)) { -direction * it } + fadeOut())
                        }) { index ->
                            val panel = if (index == 0) Modifier.heightIn(min = minimumHeight)
                                .onSizeChanged { calendarHeight = it.height }
                                else Modifier.height(panelHeight).verticalScroll(rememberScrollState())
                            Column(panel.fillMaxWidth().padding(horizontal = 12.dp)) {
                                if (index == 0) CalendarPanel(date, ::showDay, today, rowHeight, compact,
                                    browsing, ::browseMonth, bubble?.day, { bubble = null },
                                    byDate, eventsByDay, mark, status ?: agendaStatus, { mark = (mark + 1) % 3 }, openWeek,
                                    automatic = automatic != null)
                                else if (index == 1) MiniSchedule(date, courses, status, panelHeight, select, openWeek)
                                else EventPanel(index == 3, events, today, agendaStatus,
                                    if (index == 3) pendingExams else pendingTasks,
                                    shortcut?.let { action -> { action(if (index == 3) "考试" else "思源学堂") } },
                                    show = ::showDay)
                            }
                        }
                    }
                    Spacer(Modifier.fillMaxWidth().weight(1f).onSizeChanged { gap = it.height })
                }
            }
            if (shortcut != null) {
                Spacer(Modifier.height(10.dp))
                Box(Modifier.onSizeChanged { dock = it.height }) { QuickDock(pins, shortcut) }
            }
        }
    }
    if (manage) WidgetPicker(enabledTabs, { manage = false }) { updated ->
        if (0 !in updated) browsing = null
        selectedTab = tab.takeIf { it in updated } ?: updated.first()
        enabledTabs = updated
        prefs.edit().putStringSet("widgetTabs", updated.map { it.toString() }.toSet()).remove("examsTab").apply()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CalendarPanel(
    date: LocalDate, select: (LocalDate) -> Unit, today: LocalDate,
    rowHeight: Dp, compact: Boolean,
    browsing: YearMonth?, move: (YearMonth) -> Unit, bubble: LocalDate?, dismiss: () -> Unit,
    byDate: Map<LocalDate, List<Course>>, eventsByDay: Map<LocalDate, List<AgendaEvent>>,
    mark: Int, status: String?, changeMark: () -> Unit, openWeek: () -> Unit, automatic: Boolean = false
) {
    val month = browsing ?: YearMonth.from(date)
    val picked = if (browsing == null) date else today.takeIf { YearMonth.from(it) == month }
    fun browse(delta: Long) = move(month.plusMonths(delta))
    var tabsBottom by remember { mutableIntStateOf(0) }
    Row(Modifier.onGloballyPositioned { tabsBottom = it.positionInWindow().y.toInt() },
        verticalAlignment = Alignment.CenterVertically) {
        FlowRow(Modifier.weight(1f).padding(start = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically) {
            Text("${month.monthValue}月", fontSize = if (compact) 18.sp else 21.sp,
                color = ink, fontWeight = FontWeight.Bold)
            Text(month.year.toString(), fontSize = if (compact) 12.sp else 14.sp, color = secondary)
        }
        if (picked != today || date != today) {
            Text("今天", Modifier.clip(CircleShape).clickable { select(today) }.padding(vertical = 10.dp),
                color = blue, fontSize = 13.sp)
        }
        LauncherIconButton(onClick = { browse(-1) }) {
            Icon(Icons.Rounded.ChevronLeft, "上个月", tint = ink)
        }
        LauncherIconButton(onClick = { browse(1) }) {
            Icon(Icons.Rounded.ChevronRight, "下个月", tint = ink)
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = if (compact) 3.dp else 6.dp)) {
        weekdays.forEachIndexed { i, title ->
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(title.toString(), color = if (picked?.dayOfWeek?.value == i + 1) blue else secondary, fontSize = 12.sp)
            }
        }
    }
    AnimatedContent(
        targetState = month,
        modifier = Modifier.fillMaxWidth().clipToBounds().pointerInput(month) {
            var distance = 0f
            detectHorizontalDragGestures(
                onDragStart = { distance = 0f },
                onDragEnd = {
                    if (kotlin.math.abs(distance) > 46.dp.toPx()) {
                        browse(if (distance < 0) 1L else -1L)
                    }
                },
            ) { _, dx -> distance += dx }
        },
        transitionSpec = {
            val sign = if (targetState > initialState) 1 else -1
            slideInHorizontally(tween(250)) { sign * it }
                .togetherWith(slideOutHorizontally(tween(250)) { -sign * it })
        },
        label = "month",
    ) { monthDate ->
        MonthGrid(monthDate, picked, today, rowHeight, tabsBottom, select, bubble, dismiss, byDate, eventsByDay, mark,
            status, openWeek, automatic)
    }
    HorizontalDivider(Modifier.padding(top = 7.dp), color = secondary.copy(alpha = .15f))
    FlowRow(Modifier.fillMaxWidth().padding(start = 6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).background(blue, CircleShape))
            Text(if (mark == 1) "当天日程数" else "课程", Modifier.padding(start = 5.dp),
                color = secondary, fontSize = 12.sp)
            if (mark != 1) {
                Box(Modifier.padding(start = 10.dp).size(5.dp).rotate(45f).background(taskColor))
                Text("作业", Modifier.padding(start = 5.dp), color = secondary, fontSize = 12.sp)
                Box(Modifier.padding(start = 10.dp).size(9.dp).border(1.dp, examColor, RoundedCornerShape(3.dp)))
                Text("考试", Modifier.padding(start = 5.dp), color = secondary, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.weight(1f))
        LauncherTextButton(onClick = changeMark) {
            Text(listOf("微点", "角标", "底纹")[mark], color = secondary, fontSize = 12.sp)
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Rounded.Refresh, "切换日历标注", Modifier.size(15.dp), tint = secondary)
        }
    }
}
