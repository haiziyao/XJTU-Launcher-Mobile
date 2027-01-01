package cn.xjtu.launcher.feature.home

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.AgendaEvent
import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.design.cellShape
import cn.xjtu.launcher.design.wideTablet
import cn.xjtu.launcher.design.landscape
import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.design.PressFeedback
import java.time.LocalDate
import java.time.YearMonth

@Composable
internal fun MonthGrid(
    month: YearMonth,
    date: LocalDate?,
    today: LocalDate,
    rowHeight: Dp,
    tabsBottom: Int,
    select: (LocalDate) -> Unit,
    bubble: LocalDate?,
    dismiss: () -> Unit,
    byDate: Map<LocalDate, List<Course>>,
    events: Map<LocalDate, List<AgendaEvent>>,
    mark: Int,
    status: String?,
    openWeek: () -> Unit,
    automatic: Boolean = false,
) {
    val tablet = wideTablet
    val look = LocalLook.current
    val first = month.atDay(1)
    val leading = first.dayOfWeek.value - 1
    val start = first.minusDays(leading.toLong())
    val dense = landscape && rowHeight < 38.dp && mark != 1
    val cellHeight = with(androidx.compose.ui.platform.LocalDensity.current) {
        val needed = when {
            mark == 1 -> 20.sp.toDp() + 12.sp.toDp() * 2
            dense -> 16.sp.toDp() + 12.dp
            else -> 20.sp.toDp() + 18.dp
        }
        maxOf(rowHeight, needed)
    }
    Column {
        repeat((leading + first.lengthOfMonth() + 6) / 7) { week ->
            Row {
                repeat(7) { col ->
                    val day = start.plusDays((week * 7 + col).toLong())
                    val outside = YearMonth.from(day) != month
                    val lessons = if (outside) 0 else byDate[day].orEmpty().size
                    val extra = if (outside) emptyList() else events[day].orEmpty()
                    val exam = extra.any { it.exam }
                    val homework = extra.any { !it.exam }
                    val count = lessons + extra.size
                    // Today's identity is the full campus date, independent of the inspected day.
                    val current = !outside && day == today
                    val active = !outside && day == date
                    val inspecting = active && !current
                    val color = when {
                        current -> look.onAccent
                        outside -> ink.copy(alpha = .35f)
                        inspecting -> blue
                        else -> ink
                    }
                    Box(
                        Modifier.weight(1f).height(cellHeight).clip(cellShape)
                            .clickable(interactionSource = null, indication = PressFeedback(
                                color = if (current) Color.White else blue, shape = cellShape,
                                visualWidth = if (tablet) null else 38.dp, visualHeight = cellHeight - 4.dp
                            )) { select(day) }
                            .semantics {
                                selected = active
                                if (current) stateDescription = "今天"
                                else if (inspecting) stateDescription = "正在查看"
                                contentDescription = day.label() + if (count == 0) "" else "，${count}项日程"
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (bubble == day && active && !outside) {
                            AgendaBubble(day, byDate[day].orEmpty(), extra, status, dismiss, openWeek, tabsBottom,
                                automatic = automatic)
                        }
                        val fill by animateColorAsState(
                            when {
                                current -> look.accent
                                inspecting -> blue.copy(alpha = .15f)
                                exam && mark == 2 -> if (look.dark || look.glass) examColor.copy(alpha = .18f) else Color(0xffffe7e7)
                                homework && mark == 2 -> if (look.dark || look.glass) taskColor.copy(alpha = .18f) else Color(0xfffff1d7)
                                count > 0 && mark == 2 && look.glass -> look.accent.copy(alpha = .12f)
                                count > 0 && mark == 2 -> look.mist
                                else -> Color.Transparent
                            }, tween(140), label = "dayFill"
                        )
                        Box(Modifier.fillMaxHeight()
                            .then(if (tablet) Modifier.fillMaxWidth(.87f) else Modifier.width(38.dp))
                            .padding(vertical = 2.dp)
                            .background(fill, cellShape)
                            .then(if (exam) Modifier.border(1.5.dp, examColor, cellShape) else Modifier))
                        Text(day.dayOfMonth.toString(), color = color, fontSize = if (tablet) 16.sp else if (dense) 13.sp else 15.sp,
                            maxLines = 1, lineHeight = if (dense) 16.sp else 20.sp,
                            fontWeight = if (active || current) FontWeight.Bold else FontWeight.Medium)
                        if (homework && mark == 0) {
                            Box(Modifier.align(Alignment.TopEnd).padding(top = if (dense) 3.dp else 7.dp, end = if (dense) 3.dp else 6.dp)
                                .size(5.dp).rotate(45f).background(taskColor))
                        }
                        if (lessons > 0 && mark == 0) {
                            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = if (dense) 3.dp else 5.dp)
                                .size(if (dense) 3.dp else 4.dp).background(if (current) look.onAccent else blue, CircleShape))
                        }
                        if (count > 0 && mark == 1) {
                            Text(count.toString(), Modifier.align(Alignment.TopEnd)
                                .background(LocalLook.current.mist, CircleShape).padding(horizontal = 3.dp),
                                color = blue, fontSize = 9.sp, lineHeight = 12.sp)
                        }
                    }
                }
            }
        }
    }
}
