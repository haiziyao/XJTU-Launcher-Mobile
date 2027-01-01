package cn.xjtu.launcher.feature.schedule

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import cn.xjtu.launcher.data.appendCourses
import cn.xjtu.launcher.design.Spacing
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalDensity
import cn.xjtu.launcher.data.rememberTeachingDay
import cn.xjtu.launcher.data.syncLabel
import cn.xjtu.launcher.data.weekRange
import cn.xjtu.launcher.design.landscape
import cn.xjtu.launcher.design.wideTablet

import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.design.skinPill
import cn.xjtu.launcher.design.skinPanel
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.data.CourseEdits
import cn.xjtu.launcher.data.revise
import cn.xjtu.launcher.design.components.LauncherIconButton
import cn.xjtu.launcher.design.components.LauncherSheet
import cn.xjtu.launcher.design.components.LauncherTextButton
import cn.xjtu.launcher.design.weekInk
import cn.xjtu.launcher.design.weekMuted
import cn.xjtu.launcher.guides.guideTarget
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch

internal const val weekDays = "一二三四五六日"
// Fixed Monday origin keeps pager indices stable across semester changes and restoration.
private val origin = LocalDate.ofEpochDay(-3)
private const val center = 500_000
private fun pageOf(day: LocalDate) = center + Math.floorDiv(ChronoUnit.DAYS.between(origin, day), 7L).toInt()
private fun mondayOf(index: Int) = origin.plusWeeks((index - center).toLong())
internal fun LocalDate.shortDate() = "${monthValue}月${dayOfMonth}日"

private val slotSaver = listSaver<Set<Pair<LocalDate, Int>>, Long>(
    save = { selection -> selection.flatMap { (date, period) -> listOf(date.toEpochDay(), period.toLong()) } },
    restore = { values -> values.chunked(2).map { LocalDate.ofEpochDay(it[0]) to it[1].toInt() }.toSet() }
)

@Composable
fun Week(
    date: LocalDate, select: (LocalDate) -> Unit, courses: List<Course>,
    wallpaper: Boolean = true,
    today: LocalDate = LocalDate.now(ZoneId.of("Asia/Shanghai")),
    termStart: LocalDate? = null,
    status: String? = null,
    refresh: (() -> Unit)? = null,
    edits: CourseEdits,
    syncedAt: Long? = null,
    loading: Boolean = false,
    termFor: ((LocalDate) -> LocalDate?)? = null,
    termRanges: List<Pair<LocalDate, LocalDate>> = emptyList(),
    openDay: (LocalDate) -> Unit = select
) {
    val page = pageOf(date)
    val pager = rememberPagerState(initialPage = page) { center * 2 + 1 }
    fun label(target: Int): String {
        val start = if (termFor == null) termStart else termFor(mondayOf(target))
        if (start != null && target >= pageOf(start)) {
            return "第 ${target - pageOf(start) + 1} 周"
        }
        return when (target - pageOf(today)) {
            0 -> "本周"
            1 -> "下周"
            -1 -> "上周"
            else -> mondayOf(target).let { "${it.monthValue}/${it.dayOfMonth}" }
        }
    }
    val grouped = remember(courses) {
        courses.filter { it.start in 1..it.end && it.end <= 16 }.groupBy { pageOf(it.date) }
    }
    var wide by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    // "回到本学期" restores the week being viewed. "回到本周" always goes to today.
    val activeTerm = termRanges.lastOrNull { today in it.first..it.second }
    var lastCurrentDate by rememberSaveable(edits, activeTerm?.first) { mutableStateOf(today.toEpochDay()) }
    LaunchedEffect(date, activeTerm) {
        if (activeTerm != null && date in activeTerm.first..activeTerm.second) {
            lastCurrentDate = date.toEpochDay()
        }
    }
    var course by remember(edits) { mutableStateOf<Course?>(null) }
    var conflicts by remember(edits) { mutableStateOf(emptyList<Course>()) }
    var editing by remember(edits) { mutableStateOf(false) }
    var history by remember(edits) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val current = pager.currentPage
    val monday = mondayOf(current)
    val horizontal = landscape
    val twoPanes = wideTablet
    var selecting by rememberSaveable(edits) { mutableStateOf(false) }
    var chosen by rememberSaveable(edits, stateSaver = slotSaver) { mutableStateOf(emptySet()) }
    var batch by rememberSaveable(edits) { mutableStateOf(false) }
    val drafts = key(edits) { rememberSaveableStateHolder() }
    val look = LocalLook.current
    fun cancelSelection() {
        selecting = false
        batch = false
        chosen = emptySet()
        drafts.removeState("course")
    }
    fun switchBlock(day: LocalDate, period: Int) {
        if (!edits.ready || edits.saving) return
        // The single-course editor can seed just one half of a pair. In landscape the
        // whole pair shares a single tap target, marked selected if either half is set.
        val block = toggleSlot(emptySet(), day, period, courses)
        if (block.isEmpty()) return
        val remove = (day to period) in chosen || (horizontal && block.any { it in chosen })
        course = null
        selecting = true
        chosen = if (remove) chosen - block else chosen + block
    }
    val hold: ((LocalDate, Int) -> Unit)? = if (edits.ready) ::switchBlock else null
    val toggle = if (selecting) hold else null
    val live = rememberTeachingDay(date, courses).takeIf { current == page }
    val visible = grouped[current].orEmpty()
    val visibleCourse = course?.takeIf { it in visible }
    BackHandler(selecting && !batch && !editing && visibleCourse == null && conflicts.isEmpty()) { cancelSelection() }
    val weekends = visible.any { it.date.dayOfWeek.value > 5 } ||
        chosen.any { it.first.dayOfWeek.value > 5 }
    val sevenDays = selecting || wide || weekends
    val waveColor = if (wallpaper) LocalLook.current.foreground else LocalLook.current.accent
    val foreground = if (wallpaper) LocalLook.current.foreground else weekInk

    LaunchedEffect(page) {
        if (page != pager.settledPage) pager.scrollToPage(page)
    }
    LaunchedEffect(pager.settledPage) {
        if (pager.settledPage != page) {
            val target = date.plusWeeks((pager.settledPage - page).toLong())
            select(weekSelection(target, termRanges))
        }
    }
    fun go(target: Int) {
        picking = false
        scope.launch {
            if (kotlin.math.abs(current - target) > 1) pager.scrollToPage(target)
            else pager.animateScrollToPage(target)
        }
    }
    fun beginAddition(day: LocalDate, period: Int) {
        if (!edits.ready || edits.saving) return
        // A tap and a long press seed the same teaching block. Late periods stand alone.
        chosen = toggleSlot(emptySet(), day, period, courses).ifEmpty { setOf(day to period) }
        course = null
        batch = true
    }
    fun defaultAddition() {
        val day = if (page == current) date else monday
        val period = (1..16).firstOrNull { p -> visible.none { it.date == day && p in it.start..it.end } }
        beginAddition(day, period ?: 1)
    }
    val add: ((LocalDate, Int) -> Unit)? = if (edits.ready) ::beginAddition else null
    fun show(items: List<Course>) {
        if (items.size == 1) course = items.first() else conflicts = items
    }
    val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 360
    Column(Modifier.fillMaxSize().padding(horizontal = if (compact || horizontal) Spacing.related else Spacing.content)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = if (horizontal) 1.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val heading = if (selecting || !edits.ready || edits.saving) Modifier else Modifier.semantics {
                    customActions = listOf(CustomAccessibilityAction("添加课程") { defaultAddition(); true })
                }
                Text(if (selecting) "选时段" else "课表", heading, color = foreground, style = if (horizontal) MaterialTheme.typography.titleLarge else LocalLook.current.title,
                    fontWeight = FontWeight.Bold, maxLines = 1)
                if (!horizontal) Text(if (selecting) "已选 ${mergedSlots(chosen).size} 段 · ${chosen.size} 节"
                    else "${monday.shortDate()} – ${monday.plusDays(6).shortDate()}",
                    color = foreground, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
            if (!selecting && horizontal && LocalDensity.current.fontScale <= 1.25f) {
                Text("${monday.monthValue}/${monday.dayOfMonth} – ${monday.plusDays(6).monthValue}/${monday.plusDays(6).dayOfMonth}",
                    Modifier.padding(end = 8.dp), color = foreground, fontSize = 12.sp)
            }
            if (selecting) {
                if (horizontal) Text("已选 ${chosen.size} 节", color = foreground, fontSize = 13.sp)
                LauncherTextButton(::cancelSelection, waveColor = waveColor) { Text("取消", color = foreground) }
                LauncherTextButton({ batch = true }, Modifier.guideTarget("schedule.next.1")
                    .skinPill(CircleShape, active = chosen.isNotEmpty()),
                    enabled = chosen.isNotEmpty() && edits.ready) {
                    Text("下一步", color = if (chosen.isNotEmpty()) look.onAccent else weekMuted)
                }
            } else Row(Modifier.guideTarget("schedule.week.1")
                .background(look.surface.copy(if (look.dark) .94f else .7f), CircleShape),
                verticalAlignment = Alignment.CenterVertically) {
                LauncherIconButton({ go(current - 1) }, enabled = current > 0) {
                    Icon(Icons.Default.ChevronLeft, "上一周", modifier = Modifier.size(18.dp), tint = weekInk)
                }
                Row(Modifier.clip(RoundedCornerShape(14.dp)).clickable { picking = true }.height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label(current), color = weekInk, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Icon(Icons.Default.ExpandMore, "选择周", Modifier.size(18.dp), tint = weekInk)
                }
                LauncherIconButton({ go(current + 1) }, enabled = current < pager.pageCount - 1) {
                    Icon(Icons.Default.ChevronRight, "下一周", modifier = Modifier.size(18.dp), tint = weekInk)
                }
            }
            if (horizontal && !selecting) ScheduleActions(refresh, edits, foreground, waveColor) { history = true }
        }
        val hasRows = visible.isNotEmpty()
        val blocked = !selecting && !hasRows && current == page && syncedAt == null && (loading || status != null)
        val empty = !selecting && !hasRows && current == page && syncedAt != null && !loading && status == null
        val notice = edits.error ?: status?.takeIf { !blocked && current == page }
        if (notice != null) Text(notice, Modifier.padding(horizontal = 8.dp, vertical = 5.dp), color = foreground,
            fontSize = 13.sp, lineHeight = 17.sp, maxLines = if (horizontal) 2 else 4,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        if (!horizontal && !blocked && !empty && notice == null) LiveSummary(live)
        Row(Modifier.weight(1f).fillMaxWidth().padding(bottom = if (horizontal) 6.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                val scrollDays = if (horizontal) maxWidth < 464.dp * scale
                    else scrollWeekColumns(maxWidth, if (sevenDays) 7 else 5, scale)
                HorizontalPager(pager, Modifier.fillMaxSize().clip(RoundedCornerShape(23.dp))
                    .skinPanel(RoundedCornerShape(23.dp)), userScrollEnabled = !scrollDays && !selecting) { index ->
                    val week = grouped[index].orEmpty()
                    val first = mondayOf(index)
                    val guideId = when {
                        index != current || current != page || !edits.ready || edits.saving -> null
                        selecting -> "schedule.slots.1"
                        else -> "schedule.add.1"
                    }
                    when {
                        index == page && (blocked || empty) -> Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                        ) {
                            if (loading) CircularProgressIndicator(Modifier.size(26.dp))
                            else Icon(if (empty) Icons.Default.CalendarMonth else Icons.Default.CloudOff,
                                null, Modifier.size(28.dp), tint = LocalLook.current.accent)
                            Text(when {
                                loading -> "正在同步课表"
                                empty -> "该周没有课程"
                                else -> "该周课表未能加载"
                            }, Modifier.padding(8.dp), color = weekInk, fontWeight = FontWeight.Bold)
                            Text(when {
                                loading -> first.weekRange()
                                empty -> "已同步${first.weekRange()}的课表。"
                                else -> status.orEmpty()
                            }, color = weekMuted, fontSize = 13.sp)
                            if (empty && edits.ready) LauncherTextButton({
                                course = null
                                selecting = true
                            }, Modifier.guideTarget("schedule.empty.1")) { Text("选择时段添加") }
                            if (blocked && !loading && edits.ready) LauncherTextButton(::defaultAddition) {
                                Text("添加课程")
                            }
                            if (!loading && !empty && refresh != null) LauncherTextButton(refresh) { Text("重试") }
                        }
                        horizontal -> BoxWithConstraints(Modifier.fillMaxSize().padding(6.dp)) {
                            val height = maxOf(36.dp * scale, (maxHeight - 28.dp * scale) / 5)
                            val vertical = rememberScrollState()
                            Column(Modifier.fillMaxWidth().verticalScroll(vertical)) {
                                PairedSchedule(first, date, week, 7, live, height, false, openDay, add,
                                    open = ::show, chosen = chosen, onHold = hold, onToggle = toggle,
                                    guideId = guideId, vertical = vertical)
                            }
                        }
                        else -> ScheduleGrid(first, date, week, sevenDays, live, openDay, add,
                            open = ::show, chosen = chosen, onHold = hold, onToggle = toggle, guideId = guideId)
                    }
                }
            }
            if (twoPanes && hasRows && !selecting) {
                val item = visibleCourse ?: live?.focused?.firstOrNull()
                    ?: visible.firstOrNull { it.date == date } ?: visible.first()
                Column(Modifier.widthIn(max = 304.dp).fillMaxHeight().skinPanel().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(item.title, style = MaterialTheme.typography.titleLarge, color = weekInk, fontWeight = FontWeight.Bold)
                    if (item in live?.focused.orEmpty()) LiveSummary(live)
                    CourseInformation(item, edits, { course = null }, { course = item; editing = true })
                }
            }
        }
        if (!horizontal && selecting) {
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                val spans = mergedSlots(chosen)
                val summary = spans.groupBy { it.second to it.third }.map { (range, days) ->
                    val (first, last) = range
                    val labels = days.joinToString("、") { weekDays[it.first.dayOfWeek.value - 1].toString() }
                    val number = if (first == last) "$first" else "$first–$last"
                    "周$labels · 第 $number 节"
                }.joinToString("　")
                val occupied = chosen.any { (day, slot) -> visible.any { it.date == day && slot in it.start..it.end } }
                // Keep the footer's measured height unchanged, including at large font scales.
                val caption = if (wallpaper && look.lightText) Modifier.drawBehind {
                    val x = 7.dp.toPx()
                    val y = ((48.dp.toPx() - size.height) / 2f).coerceIn(0f, 4.dp.toPx())
                    drawRoundRect(Color.Black.copy(alpha = .38f), Offset(-x, -y),
                        Size(size.width + 2 * x, size.height + 2 * y), CornerRadius(10.dp.toPx()))
                } else Modifier
                if (occupied) {
                    LauncherTextButton({ chosen = emptySet() }) {
                        Text("所选时段已有课程，清空重选", caption, color = foreground)
                    }
                } else Text(summary.ifEmpty { "点空白格选择上课时段" }, caption, color = foreground, fontSize = 13.sp,
                    maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        } else if (!horizontal) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ScheduleActions(refresh, edits, foreground, waveColor) { history = true }
            Text(when {
                loading -> "同步中"
                syncedAt == null && status != null -> "未同步"
                syncedAt != null && status != null -> "上次同步 ${syncLabel(syncedAt)}"
                termStart == null -> "按日期显示"
                date.monthValue in 5..9 -> "夏秋作息"
                else -> "冬春作息"
            }, Modifier.weight(1f), fontSize = 12.sp, color = foreground, maxLines = 2)
            LauncherTextButton({ wide = !wide }, enabled = wide || !weekends, waveColor = waveColor) {
                Text(when {
                    wide -> "自动显示周末"
                    weekends -> "周末有课 · 已展开"
                    else -> "显示周末"
                }, color = foreground, fontSize = 13.sp)
            }
        }
    }
    if (picking) {
        LauncherSheet("选择周", { picking = false }) { dismiss ->
            val viewed = date.plusWeeks((current - page).toLong())
            fun jump(target: LocalDate) {
                picking = false
                select(target)
            }
            TermJump(viewed, today, termRanges, LocalDate.ofEpochDay(lastCurrentDate), ::jump) { term ->
                val bounds = term?.let { pageOf(it.first)..pageOf(it.second) } ?: (0 until pager.pageCount)
                val count = if (term == null) 20 else (bounds.last - bounds.first + 1).coerceAtMost(24)
                val first = (current - (count - 1) / 2).coerceIn(bounds.first, bounds.last - count + 1)
                fun weekName(index: Int) = if (term == null) label(index) else "第 ${index - bounds.first + 1} 周"
                WeekCalendar(first until first + count, current, pageOf(today), ::mondayOf, ::weekName) { target ->
                    // A partial first or last week may not contain the selected weekday.
                    val day = viewed.plusWeeks((target - current).toLong())
                    if (term != null && day !in term.first..term.second)
                        jump(day.coerceIn(term.first, term.second))
                    else go(target)
                }
            }
            SheetAction("回到本周") { dismiss(); select(today) }
        }
    }
    if (conflicts.isNotEmpty()) {
        LauncherSheet(if (overlapGroups(conflicts).size == 1) "课程冲突" else "本组课程", { conflicts = emptyList() }) {
            conflicts.forEach { item ->
                ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text(item.title) },
                    supportingContent = { Text("第 ${item.start}–${item.end} 节　${item.room}") },
                    modifier = Modifier.skinPanel(RoundedCornerShape(14.dp)).clickable { conflicts = emptyList(); course = item })
            }
        }
    }
    if (history) CourseHistory(edits) { history = false }
    if (batch && chosen.isNotEmpty()) {
        val day = chosen.minOf { it.first }
        val term = courseTerm(day, termRanges)
        val start = term?.first ?: if (termFor != null) termFor(day) else termStart?.takeIf { pageOf(day) == current }
        fun returnToGrid() {
            selecting = true
            batch = false
            if (pageOf(day) != current) select(day)
        }
        LauncherSheet("添加课程", { if (selecting) returnToGrid() else cancelSelection() }, canDismiss = !edits.saving) {
            drafts.SaveableStateProvider("course") {
                BatchCourseForm(chosen, start, edits, courses, term = term, changeSlots = { chosen = it },
                    reselect = ::returnToGrid) { additions ->
                    scope.launch {
                        if (edits.save(appendCourses(edits.changes, additions))) {
                            cancelSelection()
                            if (additions.none { pageOf(it.date) == current }) additions.firstOrNull()?.let { select(it.date) }
                        }
                    }
                }
            }
        }
    }
    val old = course
    if (editing && old != null) {
        fun closeEditor() { editing = false; course = null }
        LauncherSheet("编辑课程", { closeEditor() }, canDismiss = !edits.saving) {
            CourseForm(old, edits, courses) { updated ->
                scope.launch {
                    if (edits.save(revise(edits.changes, old, updated))) {
                        closeEditor()
                        if (updated != null && !selecting) select(updated.date)
                    }
                }
            }
        }
    } else if (!twoPanes || selecting) visibleCourse?.let { item ->
        CourseDetail(item, edits, { course = null }, { editing = true })
    }
}

@Composable
private fun ScheduleActions(
    refresh: (() -> Unit)?, edits: CourseEdits, foreground: Color, wave: Color, history: () -> Unit
) {
    if (refresh != null) LauncherIconButton(onClick = refresh, waveColor = wave) {
        Icon(Icons.Default.Refresh, "刷新课表", tint = foreground)
    }
    if (edits.changes.isNotEmpty()) LauncherIconButton(history, waveColor = wave) {
        Icon(Icons.Default.History, "本地修改", tint = foreground)
    }
}
