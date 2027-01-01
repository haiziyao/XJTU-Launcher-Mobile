package cn.xjtu.launcher.feature.schedule

import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.design.skinPill

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.data.TeachingDay
import cn.xjtu.launcher.design.PressFeedback
import cn.xjtu.launcher.design.cellShape
import cn.xjtu.launcher.design.weekInk
import cn.xjtu.launcher.design.weekMuted
import java.time.LocalDate

private val palette = listOf(
    Color(0xFFEEF4FF) to Color(0xFF3877DD),
    Color(0xFFEAF8F5) to Color(0xFF349E8C),
    Color(0xFFF5F1FF) to Color(0xFF8B76C7),
    Color(0xFFFFF6EB) to Color(0xFFD49853)
)

@Composable
private fun Lesson(course: Course, compact: Boolean, live: TeachingDay?, open: () -> Unit) {
    val (fill, stripe) = palette[Math.floorMod(course.title.hashCode(), palette.size)]
    val shape = cellShape
    val look = LocalLook.current
    val themed = look.season >= 0
    val strong = live?.active == true
    val highlight = live != null
    val surface = when {
        strong -> Modifier.skinPill(shape, active = true)
        highlight -> Modifier.background(look.mist).border(1.5.dp, look.accent, shape)
        look.glass -> Modifier.skinPill(shape, active = false)
        look.dark -> Modifier.background(lerp(look.surface, look.inkColor, .065f))
        themed -> Modifier.background(Brush.linearGradient(listOf(
            Color(0xfff7f9fc), lerp(Color.White, look.petal, .16f)
        )))
        else -> Modifier.background(fill)
    }
    val title = if (course.title.length == 4 && course.title.all { it in '一'..'鿿' })
        course.title.take(2) + "\n" + course.title.takeLast(2) else course.title
    Column(
        Modifier.fillMaxSize().padding(if (compact) 1.dp else 3.dp, 3.dp)
            .clickable(interactionSource = null,
                indication = PressFeedback(color = if (themed) look.accent else stripe, scale = .96f, shape = shape), onClick = open)
            .clip(shape).then(surface)
            .semantics { contentDescription = "${course.title}，${course.room}，第${course.start}至${course.end}节" + live?.let { "，${it.flag}" }.orEmpty() },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (live != null && course.end > course.start) {
            Text(live.flag, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold,
                color = if (strong) look.onAccent else look.accent, maxLines = 1)
        } else if (!themed && course.end > course.start) {
            Spacer(Modifier.size(16.dp, 3.dp).background(stripe, CircleShape))
            Spacer(Modifier.height(4.dp))
        }
        Text(title, color = if (strong) look.onAccent else if (highlight) look.accent else weekInk, fontWeight = FontWeight.SemiBold,
            fontSize = if (compact) 12.sp else 14.sp, lineHeight = 16.sp, textAlign = TextAlign.Center,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (course.end > course.start) {
            Spacer(Modifier.height(3.dp))
            Text(course.room.replaceFirst(" ", "\n"), color = if (strong) look.onAccent else weekMuted,
                fontSize = if (compact) 11.sp else 12.sp, lineHeight = 14.sp,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

internal fun scrollWeekColumns(width: Dp, days: Int, scale: Float) =
    width - 12.dp < (34 + days * 44).dp * scale

// Draw the range behind the individual touch targets. Each period keeps its own selection semantics.
@Composable
private fun SelectedRange(first: Int, last: Int, period: Dp) {
    val look = LocalLook.current
    val label = if (first == last) "$first 节" else "$first–$last 节"
    val tint = lerp(look.mist, look.accent, if (look.dark) .09f else .055f)
    val frost = Brush.linearGradient(listOf(look.mist.copy(.96f), tint.copy(.87f)))
    Column(
        Modifier.fillMaxWidth().offset(y = period * (first - 1)).height(period * (last - first + 1))
            .padding(2.dp).background(frost, cellShape).border(1.dp, look.accent.copy(.62f), cellShape)
            .clearAndSetSemantics {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
    ) {
        Icon(Icons.Rounded.Check, null, Modifier.size(17.dp), tint = look.accent)
        Text(label, color = look.accent, fontSize = if (first >= 10 && first != last) 9.sp else 10.sp,
            lineHeight = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FreePeriod(
    modifier: Modifier, day: LocalDate, slot: Int, checked: Boolean, selecting: Boolean,
    onTap: (LocalDate, Int) -> Unit, onHold: ((LocalDate, Int) -> Unit)?
) {
    Spacer(
        modifier.clip(cellShape)
            .combinedClickable(
                onLongClickLabel = if (onHold != null) "多选课程时段" else null,
                onLongClick = onHold?.let { hold -> { hold(day, slot) } },
                onClick = { onTap(day, slot) }
            )
            .semantics {
                contentDescription = "${day.shortDate()}第${slot}节" + if (selecting) "选择时段" else "添加课程"
                if (selecting) selected = checked
            }
    )
}

@Composable
internal fun ScheduleGrid(
    monday: LocalDate, selected: LocalDate, week: List<Course>, wide: Boolean,
    live: TeachingDay?, openDay: (LocalDate) -> Unit, add: ((LocalDate, Int) -> Unit)?,
    chosen: Set<Pair<LocalDate, Int>> = emptySet(),
    onHold: ((LocalDate, Int) -> Unit)? = null,
    onToggle: ((LocalDate, Int) -> Unit)? = null,
    guideId: String? = null,
    open: (List<Course>) -> Unit
) {
    val look = LocalLook.current
    val byDay = remember(week) { week.groupBy { it.date } }
    val ranges = remember(chosen) { mergedSlots(chosen).groupBy { it.first } }
    val columns = if (wide || week.any { it.date.dayOfWeek.value > 5 }) 7 else 5
    val periods = maxOf(11, week.maxOfOrNull { it.end } ?: 0, chosen.maxOfOrNull { it.second } ?: 0)
    val onTap = onToggle ?: add
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 6.dp)) {
        val header = 66.dp * scale
        // Fit the same ten daytime periods. Evening rows extend below the fold.
        val period = with(LocalDensity.current) {
            maxOf(47.dp * scale, (maxHeight - header) / 10).roundToPx().toDp()
        }
        val height = header + period * periods
        val available = maxWidth - 34.dp * scale
        val scrollDays = scrollWeekColumns(maxWidth + 12.dp, columns, scale)
        val columnWidth = if (scrollDays) 44.dp * scale else available / columns
        val dateSize = with(LocalDensity.current) {
            minOf(15.sp.toDp(), columnWidth / 1.6f).toSp()
        }
        val vertical = rememberScrollState()
        val horizontal = if (scrollDays) rememberScrollState() else null
        val rows = remember(periods) { (1..periods).map { it..it } }
        val guide = rememberSlotGuide(guideId, monday, columns, rows, byDay, chosen,
            vertical, horizontal, header, period, columnWidth)
        Column(Modifier.verticalScroll(vertical)) {
            Box(Modifier.fillMaxWidth().height(height)) {
                repeat((periods + 1) / 2) {
                    Spacer(Modifier.offset(y = header + period * (it * 2))
                        .fillMaxWidth().height(1.dp).background(weekInk.copy(alpha = if (look.dark) .12f else .07f)))
                }
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.width(34.dp * scale), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.height(header), contentAlignment = Alignment.Center) {
                            Text("${monday.monthValue}月", color = weekMuted, fontSize = 12.sp)
                        }
                        repeat(periods) { index ->
                            Column(Modifier.height(period), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center) {
                                Text("${index + 1}", color = weekMuted, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    val days = Modifier.weight(1f).let {
                        if (horizontal != null) it.horizontalScroll(horizontal) else it
                    }
                    Row(days) {
                        repeat(columns) { index ->
                            val day = monday.plusDays(index.toLong())
                            val list = byDay[day].orEmpty()
                            val active = day == selected
                            Column(if (scrollDays) Modifier.width(columnWidth) else Modifier.weight(1f)) {
                                val dateAction = if (onToggle == null) Modifier.clickable { openDay(day) } else Modifier
                                Column(Modifier.fillMaxWidth().height(header).clip(cellShape).then(dateAction),
                                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                    Text(weekDays[index].toString(), color = if (active) look.accent else weekMuted, fontSize = 12.sp)
                                    Box(Modifier.size(34.dp * scale).background(if (active) look.accent else Color.Transparent,
                                        RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
                                        Text(day.dayOfMonth.toString(), color = if (active) look.onAccent else weekInk,
                                            fontSize = dateSize, lineHeight = dateSize * 1.15f, maxLines = 1, fontWeight = FontWeight.Bold)
                                        if (list.isNotEmpty()) Spacer(Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp)
                                            .size(4.dp).background(if (active) look.onAccent else look.accent, CircleShape))
                                    }
                                }
                                Box(Modifier.fillMaxSize()) {
                                    ranges[day].orEmpty().forEach { (_, first, last) ->
                                        SelectedRange(first, last, period)
                                    }
                                    if (onTap != null) Column {
                                        repeat(periods) { index ->
                                            val slot = index + 1
                                            val free = list.none { slot in it.start..it.end }
                                            val cell = Modifier.fillMaxWidth().height(period)
                                            if (!free) Spacer(cell) else FreePeriod(
                                                cell.slotGuide(guide, day, slot), day, slot, (day to slot) in chosen, onToggle != null,
                                                onTap, if (onToggle == null) onHold else null
                                            )
                                        }
                                    }
                                    remember(list) { overlapGroups(list) }.forEach { group ->
                                        val first = group.first()
                                        val last = group.maxOf { it.end }
                                        val tile = if (group.size == 1) first else first.copy(
                                            end = last, title = "${group.size}门冲突", room = "点开查看")
                                        Box(Modifier.offset(y = period * (first.start - 1))
                                            .height(period * (last - first.start + 1))) {
                                            Lesson(tile, columns == 7, live?.takeIf { it.matches(group) }) {
                                                open(group)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun overlapGroups(items: List<Course>): List<List<Course>> {
    val groups = mutableListOf<MutableList<Course>>()
    var end = 0
    for (item in items.sortedBy { it.start }) {
        if (item.start > end) groups.add(mutableListOf())
        groups.last().add(item)
        end = maxOf(end, item.end)
    }
    return groups
}
