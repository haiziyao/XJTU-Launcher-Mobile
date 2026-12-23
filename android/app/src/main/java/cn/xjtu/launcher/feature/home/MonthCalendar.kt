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
    byDate: Map<LocalDate, List<Course>>,
    events: Map<LocalDate, List<AgendaEvent>>,
    mark: Int,
    status: String?,
    openWeek: () -> Unit,
) {
    var bubble by remember(month) { mutableStateOf<LocalDate?>(null) }
    val first = month.atDay(1)
    val leading = first.dayOfWeek.value - 1
    val start = first.minusDays(leading.toLong())
    val cellHeight = with(androidx.compose.ui.platform.LocalDensity.current) {
        maxOf(rowHeight, 20.sp.toDp() + if (mark == 1) 12.sp.toDp() * 2 else 18.dp)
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
                    val active = !outside && day == date
                    val color = when {
                        active -> Color.White
                        outside -> ink.copy(alpha = .35f)
                        day == today -> blue
                        else -> ink
                    }
                    Box(
                        Modifier.weight(1f).height(cellHeight).clip(cellShape)
                            .clickable(interactionSource = null, indication = PressFeedback(
                                color = if (active) Color.White else blue, shape = cellShape,
                                visualWidth = 38.dp, visualHeight = cellHeight - 4.dp
                            )) { select(day); bubble = day }
                            .semantics {
                                selected = active
                                contentDescription = day.label() + if (count == 0) "" else "，${count}项日程"
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (bubble == day && active && !outside) {
                            AgendaBubble(day, byDate[day].orEmpty(), extra, status, { bubble = null }, openWeek, tabsBottom)
                        }
                        val fill by animateColorAsState(
                            when {
                                active -> blue
                                exam && mark == 2 -> Color(0xffffe7e7)
                                homework && mark == 2 -> Color(0xfffff1d7)
                                count > 0 && mark == 2 -> LocalLook.current.mist
                                else -> Color.Transparent
                            }, tween(140), label = "dayFill"
                        )
                        Box(Modifier.fillMaxHeight().width(38.dp).padding(vertical = 2.dp)
                            .background(fill, cellShape)
                            .then(if (exam) Modifier.border(1.5.dp, examColor, cellShape) else Modifier))
                        Text(day.dayOfMonth.toString(), color = color, fontSize = 15.sp,
                            maxLines = 1, lineHeight = 20.sp,
                            fontWeight = if (active || day == today) FontWeight.Bold else FontWeight.Medium)
                        if (homework && mark == 0) {
                            Box(Modifier.align(Alignment.TopEnd).padding(top = 7.dp, end = 6.dp)
                                .size(5.dp).rotate(45f).background(taskColor))
                        }
                        if (lessons > 0 && mark == 0) {
                            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp)
                                .size(4.dp).background(if (active) Color.White else blue, CircleShape))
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
