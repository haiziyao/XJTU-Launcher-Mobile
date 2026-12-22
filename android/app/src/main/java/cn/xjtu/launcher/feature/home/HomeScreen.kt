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
import androidx.compose.ui.text.font.FontWeight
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
    Column(Modifier.fillMaxSize().padding(vertical = 12.dp)) {
        // Keep the shortcut dock reachable when a six-row month or large type needs scrolling.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)) {
                Row(Modifier.padding(horizontal = 19.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("今天", color = heading, style = look.title)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(today.label(), color = heading, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            if (week != null) {
                                Spacer(Modifier.width(7.dp))
                                Text("第 ${week} 周", Modifier.background(Color.White.copy(.58f), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
                                    color = blue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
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
                Spacer(Modifier.height(15.dp))
                Column(Modifier.padding(horizontal = 15.dp).fillMaxWidth().skinPanel(cardShape, strong = true)) {
                    WidgetTabs(tab, enabledTabs, { selectedTab = it }) { manage = true }
                    AnimatedContent(tab, modifier = Modifier.fillMaxWidth().height(370.dp).clipToBounds(), label = "首页组件", transitionSpec = {
                        val direction = if (targetState > initialState) 1 else -1
                        (slideInHorizontally(tween(230)) { direction * it } + fadeIn())
                            .togetherWith(slideOutHorizontally(tween(230)) { -direction * it } + fadeOut())
                    }) { index ->
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                            if (index == 0) CalendarPanel(date, select, today, byDate, eventsByDay, mark, status,
                                { mark = (mark + 1) % 3 }, openWeek)
                            else if (index == 1) MiniSchedule(date, courses, status, openWeek)
                            else EventPanel(index == 3, events, today, status) {
                                select(it)
                                if (0 in enabledTabs) selectedTab = 0 else openWeek()
                            }
                        }
                    }
                }
                // Only use the space left by the fixed widget, above the dock.
                if (look.season >= 0 && !look.hasImage) {
                    SeasonScene(Modifier.fillMaxWidth().weight(1f), home = true)
                }
            }
        }
        if (shortcut != null) {
            Spacer(Modifier.height(10.dp))
            QuickDock(pins, shortcut)
        }
    }
    if (manage) WidgetPicker(enabledTabs, { manage = false }) { updated ->
        selectedTab = tab.takeIf { it in updated } ?: updated.first()
        enabledTabs = updated
        prefs.edit().putStringSet("widgetTabs", updated.map { it.toString() }.toSet()).remove("examsTab").apply()
    }
}

@Composable
private fun CalendarPanel(
    date: LocalDate, select: (LocalDate) -> Unit, today: LocalDate,
    byDate: Map<LocalDate, List<Course>>, eventsByDay: Map<LocalDate, List<AgendaEvent>>,
    mark: Int, status: String?, changeMark: () -> Unit, openWeek: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("${date.monthValue}月", Modifier.padding(start = 5.dp),
            fontSize = 21.sp, color = ink, fontWeight = FontWeight.Bold)
        Text(date.year.toString(), Modifier.padding(start = 8.dp), fontSize = 15.sp, color = secondary)
        Spacer(Modifier.weight(1f))
        if (date != today) {
            Text("今天", Modifier.clip(CircleShape).clickable { select(today) }.padding(vertical = 10.dp),
                color = blue, fontSize = 13.sp)
        }
        LauncherIconButton(onClick = { select(date.minusMonths(1)) }) {
            Icon(Icons.Rounded.ChevronLeft, "上个月", tint = ink)
        }
        LauncherIconButton(onClick = { select(date.plusMonths(1)) }) {
            Icon(Icons.Rounded.ChevronRight, "下个月", tint = ink)
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        weekdays.forEachIndexed { i, title ->
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(title.toString(), color = if (date.dayOfWeek.value - 1 == i) blue else secondary, fontSize = 12.sp)
            }
        }
    }
    AnimatedContent(
        targetState = date,
        contentKey = { YearMonth.from(it) },
        modifier = Modifier.fillMaxWidth().clipToBounds().pointerInput(date, select) {
            var distance = 0f
            detectHorizontalDragGestures(
                onDragStart = { distance = 0f },
                onDragEnd = {
                    if (kotlin.math.abs(distance) > 46.dp.toPx()) {
                        select(date.plusMonths(if (distance < 0) 1L else -1L))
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
        MonthGrid(monthDate, today, select, byDate, eventsByDay, mark, status, openWeek)
    }
    HorizontalDivider(Modifier.padding(top = 7.dp), color = secondary.copy(alpha = .15f))
    Row(Modifier.padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).background(blue, CircleShape))
        Text(if (mark == 1) "当天日程数" else "课程", Modifier.padding(start = 5.dp),
            color = secondary, fontSize = 12.sp)
        if (mark != 1) {
            Box(Modifier.padding(start = 10.dp).size(5.dp).rotate(45f).background(taskColor))
            Text("作业", Modifier.padding(start = 5.dp), color = secondary, fontSize = 12.sp)
            Box(Modifier.padding(start = 10.dp).size(9.dp).border(1.dp, examColor, RoundedCornerShape(3.dp)))
            Text("考试", Modifier.padding(start = 5.dp), color = secondary, fontSize = 12.sp)
        }
        Spacer(Modifier.weight(1f))
        LauncherTextButton(onClick = changeMark) {
            Text(listOf("微点", "角标", "底纹")[mark], color = secondary, fontSize = 12.sp)
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Rounded.Refresh, "切换日历标注", Modifier.size(15.dp), tint = secondary)
        }
    }
}
