package cn.xjtu.launcher.feature.schedule

import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.design.skinPill

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.Course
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
private fun Lesson(course: Course, compact: Boolean, highlight: Boolean, open: () -> Unit) {
    val (fill, stripe) = palette[Math.floorMod(course.title.hashCode(), palette.size)]
    val shape = cellShape
    val look = LocalLook.current
    val themed = look.season >= 0
    val strong = (themed || look.glass) && highlight
    val surface = when {
        look.glass -> Modifier.skinPill(shape, active = highlight)
        strong -> Modifier.skinPill(shape, active = true)
        themed -> Modifier.background(Brush.linearGradient(listOf(
            Color(0xfff7f9fc), lerp(Color.White, look.petal, .16f)
        )))
        highlight -> Modifier.background(look.mist).border(1.4.dp, look.accent, shape)
        else -> Modifier.background(fill)
    }
    val title = if (course.title.length == 4 && course.title.all { it in '一'..'鿿' })
        course.title.take(2) + "\n" + course.title.takeLast(2) else course.title
    Column(
        Modifier.fillMaxSize().padding(if (compact) 1.dp else 3.dp, 3.dp)
            .clickable(interactionSource = null,
                indication = PressFeedback(color = if (themed) look.accent else stripe, scale = .96f, shape = shape), onClick = open)
            .clip(shape).then(surface)
            .semantics { contentDescription = "${course.title}，${course.room}，第${course.start}至${course.end}节" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (!themed && course.end > course.start) {
            Spacer(Modifier.size(16.dp, 3.dp).background(stripe, CircleShape))
            Spacer(Modifier.height(4.dp))
        }
        Text(title, color = if (strong) Color.White else if (highlight) look.accent else weekInk, fontWeight = FontWeight.SemiBold,
            fontSize = if (compact) 12.sp else 14.sp, lineHeight = 16.sp, textAlign = TextAlign.Center,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (course.end > course.start) {
            Spacer(Modifier.height(3.dp))
            Text(course.room.replaceFirst(" ", "\n"), color = if (strong) Color.White else weekMuted,
                fontSize = if (compact) 11.sp else 12.sp, lineHeight = 14.sp,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun ScheduleGrid(
    monday: LocalDate, selected: LocalDate, week: List<Course>, wide: Boolean,
    openDay: (LocalDate) -> Unit, add: ((LocalDate, Int) -> Unit)?, open: (List<Course>) -> Unit
) {
    val byDay = remember(week) { week.groupBy { it.date } }
    val columns = if (wide || week.any { it.date.dayOfWeek.value > 5 }) 7 else 5
    val periods = maxOf(10, week.maxOfOrNull { it.end } ?: 0)
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 6.dp)) {
        val height = maxOf(maxHeight, (66 + periods * 47).dp * scale)
        val header = 66.dp * scale
        val columnWidth = (maxWidth - 34.dp * scale) / columns
        val dateSize = with(LocalDensity.current) {
            minOf(15.sp.toDp(), columnWidth / 1.6f).toSp()
        }
        val period = (height - header) / periods
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().height(height)) {
                repeat(periods / 2) {
                    Spacer(Modifier.offset(y = header + period * (it * 2))
                        .fillMaxWidth().height(1.dp).background(weekInk.copy(alpha = .07f)))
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
                    repeat(columns) { index ->
                        val day = monday.plusDays(index.toLong())
                        val list = byDay[day].orEmpty()
                        val active = day == selected
                        Column(Modifier.weight(1f)) {
                            Column(Modifier.fillMaxWidth().height(header).clip(cellShape).clickable { openDay(day) },
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                Text(weekDays[index].toString(), color = if (active) LocalLook.current.accent else weekMuted, fontSize = 12.sp)
                                Box(Modifier.size(34.dp * scale).background(if (active) LocalLook.current.accent else Color.Transparent,
                                    RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
                                    Text(day.dayOfMonth.toString(), color = if (active) Color.White else weekInk,
                                        fontSize = dateSize, lineHeight = dateSize * 1.15f, maxLines = 1, fontWeight = FontWeight.Bold)
                                    if (list.isNotEmpty()) Spacer(Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp)
                                        .size(4.dp).background(if (active) Color.White else LocalLook.current.accent, CircleShape))
                                }
                            }
                            Box(Modifier.fillMaxSize()) {
                                if (add != null) Column {
                                    repeat(periods) { index ->
                                        val slot = index + 1
                                        val free = list.none { slot in it.start..it.end }
                                        val cell = Modifier.fillMaxWidth().height(period)
                                        Spacer(if (!free) cell else cell.clip(cellShape)
                                            .clickable { add(day, slot) }
                                            .semantics { contentDescription = "${day.shortDate()}第${slot}节添加课程" })
                                    }
                                }
                                remember(list) { overlapGroups(list) }.forEach { group ->
                                    val first = group.first()
                                    val last = group.maxOf { it.end }
                                    val tile = if (group.size == 1) first else first.copy(
                                        end = last, title = "${group.size}门冲突", room = "点开查看")
                                    Box(Modifier.offset(y = period * (first.start - 1))
                                        .height(period * (last - first.start + 1))) {
                                        Lesson(tile, columns == 7, active && first == list.first()) {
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
