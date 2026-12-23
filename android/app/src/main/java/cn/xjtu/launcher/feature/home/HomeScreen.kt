package cn.xjtu.launcher.feature.home

import cn.xjtu.launcher.design.*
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
import cn.xjtu.launcher.data.AgendaEvent
import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.design.components.LauncherIconButton
import cn.xjtu.launcher.design.components.LauncherTextButton
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal val ink = Color(0xff161c26)
internal val taskColor = Color(0xffe8a344)
internal val examColor = Color(0xffe46262)
internal val secondary = Color(0xff515c70)
internal val blue: Color @Composable get() = LocalLook.current.accent
internal val paper: Color @androidx.compose.runtime.Composable get() = LocalLook.current.panel
internal val cardShape = RoundedCornerShape(24.dp)
internal const val weekdays = "一二三四五六日"

internal fun LocalDate.label() = "${monthValue}月${dayOfMonth}日 星期${weekdays[dayOfWeek.value - 1]}"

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
    pins: List<String> = pinnedIds(null),
    shortcut: ((String) -> Unit)? = null,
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
        mutableStateOf(saved.ifEmpty { listOf(0, 1, if (prefs.getBoolean("examsTab", false)) 3 else 2) })
    }
    var selectedTab by rememberSaveable { mutableIntStateOf(enabledTabs.first()) }
    val tab = selectedTab.takeIf { it in enabledTabs } ?: enabledTabs.first()
    val look = LocalLook.current
    val density = LocalDensity.current
    var gap by remember { mutableIntStateOf(0) }
    var dock by remember { mutableIntStateOf(0) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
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
                    Row(Modifier.padding(horizontal = if (compact) 14.dp else 19.dp), verticalAlignment = Alignment.CenterVertically) {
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
                                    .background(Color.White.copy(.9f), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
                                    color = blue, style = badgeStyle, maxLines = 1, softWrap = false)
                            }
                            Column {
                                FlowRow(verticalArrangement = Arrangement.Center) {
                                    Text("今天", Modifier.align(Alignment.CenterVertically), color = heading, style = look.title)
                                    if (moveWeek) Box(Modifier.align(Alignment.CenterVertically)) { WeekLabel() }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(label, color = heading, style = dateStyle)
                                    if (!moveWeek) WeekLabel()
                                }
                            }
                        }
                        if (refresh != null) {
                            LauncherIconButton(onClick = refresh, modifier = Modifier.skinPanel(CircleShape, print = false)) {
                                Icon(Icons.Rounded.Refresh, "刷新日程", tint = ink)
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                        if (changeWallpaper != null) {
                            LauncherIconButton(onClick = changeWallpaper, modifier = Modifier.skinPanel(CircleShape, print = false)) {
                                Icon(Icons.Rounded.Image, "切换壁纸", tint = ink)
                            }
                        }
                    }
                    Spacer(Modifier.height(if (compact) 9.dp else 15.dp))
                    Column(Modifier.padding(horizontal = 15.dp).fillMaxWidth().skinPanel(cardShape, strong = true)) {
                        WidgetTabs(tab, enabledTabs, compact, { selectedTab = it }) { manage = true }
                        AnimatedContent(tab, modifier = Modifier.fillMaxWidth().clipToBounds(), label = "首页组件", transitionSpec = {
                            val direction = if (targetState > initialState) 1 else -1
                            (slideInHorizontally(tween(230)) { direction * it } + fadeIn())
                                .togetherWith(slideOutHorizontally(tween(230)) { -direction * it } + fadeOut())
                        }) { index ->
                            val panel = if (index == 0) Modifier.heightIn(min = minimumHeight)
                                .onSizeChanged { calendarHeight = it.height }
                                else Modifier.height(panelHeight).verticalScroll(rememberScrollState())
                            Column(panel.fillMaxWidth().padding(horizontal = 12.dp)) {
                                if (index == 0) CalendarPanel(date, select, today, rowHeight, compact, byDate, eventsByDay, mark, status,
                                    { mark = (mark + 1) % 3 }, openWeek)
                                else if (index == 1) MiniSchedule(date, courses, status, panelHeight, openWeek)
                                else EventPanel(index == 3, events, today, status) {
                                    select(it)
                                    if (0 in enabledTabs) selectedTab = 0 else openWeek()
                                }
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
    byDate: Map<LocalDate, List<Course>>, eventsByDay: Map<LocalDate, List<AgendaEvent>>,
    mark: Int, status: String?, changeMark: () -> Unit, openWeek: () -> Unit
) {
    // Browsing is local. Only a date tap should select a week or cause a fetch.
    var month by remember(date, today) { mutableStateOf(YearMonth.from(date)) }
    var picked by remember(date, today) { mutableStateOf<LocalDate?>(date) }
    fun browse(delta: Long) {
        month = month.plusMonths(delta)
        picked = today.takeIf { YearMonth.from(it) == month }
    }
    fun choose(day: LocalDate) {
        month = YearMonth.from(day)
        picked = day
        select(day)
    }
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
            Text("今天", Modifier.clip(CircleShape).clickable { choose(today) }.padding(vertical = 10.dp),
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
        MonthGrid(monthDate, picked, today, rowHeight, tabsBottom, ::choose, byDate, eventsByDay, mark, status, openWeek)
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
