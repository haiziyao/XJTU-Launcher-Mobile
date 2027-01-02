package cn.xjtu.launcher.feature.campus

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.monday
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.LauncherButton
import cn.xjtu.launcher.design.components.LauncherCard
import cn.xjtu.launcher.design.components.LauncherIconButton
import cn.xjtu.launcher.design.components.LauncherTextButton
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private const val OFFICIAL_CALENDAR_URL = "https://due.xjtu.edu.cn/xxfw/xl.htm"
private val calendarTimeFmt = DateTimeFormatter.ofPattern("HH:mm")
private val monthDayFmt = DateTimeFormatter.ofPattern("M月d日")
private val fullDateFmt = DateTimeFormatter.ofPattern("yyyy年M月d日")

internal fun isXjtuSummerSchedule(date: LocalDate): Boolean = date.monthValue in 5..9

private fun xjtuPeriodRange(period: Int, summer: Boolean): Pair<LocalTime, LocalTime> {
    val shift = if (summer) 30L else 0L
    return when (period) {
        1 -> LocalTime.of(8, 0) to LocalTime.of(8, 50)
        2 -> LocalTime.of(9, 0) to LocalTime.of(9, 50)
        3 -> LocalTime.of(10, 10) to LocalTime.of(11, 0)
        4 -> LocalTime.of(11, 10) to LocalTime.of(12, 0)
        5 -> LocalTime.of(14, 0).plusMinutes(shift) to LocalTime.of(14, 50).plusMinutes(shift)
        6 -> LocalTime.of(15, 0).plusMinutes(shift) to LocalTime.of(15, 50).plusMinutes(shift)
        7 -> LocalTime.of(16, 10).plusMinutes(shift) to LocalTime.of(17, 0).plusMinutes(shift)
        8 -> LocalTime.of(17, 10).plusMinutes(shift) to LocalTime.of(18, 0).plusMinutes(shift)
        9 -> LocalTime.of(19, 10).plusMinutes(shift) to LocalTime.of(20, 0).plusMinutes(shift)
        10 -> LocalTime.of(20, 10).plusMinutes(shift) to LocalTime.of(21, 0).plusMinutes(shift)
        else -> LocalTime.of(21, 10).plusMinutes(shift) to LocalTime.of(22, 0).plusMinutes(shift)
    }
}

private fun xjtuHolidayLabel(date: LocalDate): String? = when {
    date == LocalDate.of(2026, 9, 25) -> "中秋"
    date.year == 2026 && date.monthValue == 10 && date.dayOfMonth in 1..7 -> if (date.dayOfMonth == 1) "国庆" else "假"
    date.monthValue == 1 && date.dayOfMonth == 1 -> "元旦"
    date == LocalDate.of(2027, 2, 6) -> "春节"
    date.monthValue == 4 && date.dayOfMonth == 5 -> "清明"
    date.monthValue == 4 && date.dayOfMonth == 8 -> "校庆"
    date.monthValue == 5 && date.dayOfMonth == 1 -> "五一"
    date == LocalDate.of(2027, 6, 9) -> "端午"
    else -> null
}

private enum class CalendarZone { NONE, TEACHING, EXAM, BREAK, SUMMER, VACATION }

private fun calendarZone(date: LocalDate, fallStart: LocalDate?, springStart: LocalDate?): CalendarZone {
    if (fallStart == null || springStart == null) return CalendarZone.NONE
    return when {
        date < fallStart -> CalendarZone.NONE
        date < fallStart.plusWeeks(16) -> CalendarZone.TEACHING
        date < fallStart.plusWeeks(18) -> CalendarZone.EXAM
        date < springStart -> CalendarZone.BREAK
        date < springStart.plusWeeks(16) -> CalendarZone.TEACHING
        date < springStart.plusWeeks(18) -> CalendarZone.EXAM
        date < springStart.plusWeeks(22) -> CalendarZone.SUMMER
        else -> CalendarZone.VACATION
    }
}

private fun weekLabel(monday: LocalDate, fallStart: LocalDate?, springStart: LocalDate?): String? {
    if (fallStart == null || springStart == null) return null
    return when {
        monday >= fallStart && monday < springStart -> {
            val number = ChronoUnit.WEEKS.between(fallStart, monday).toInt() + 1
            when {
                number <= 16 -> number.toString()
                number <= 18 -> "考"
                else -> "寒"
            }
        }
        monday >= springStart -> {
            val number = ChronoUnit.WEEKS.between(springStart, monday).toInt() + 1
            when {
                number <= 16 -> number.toString()
                number <= 18 -> "考"
                number <= 22 -> "小"
                else -> "暑"
            }
        }
        else -> null
    }
}

private fun semesterStatus(today: LocalDate, fallStart: LocalDate?, springStart: LocalDate?): String {
    if (fallStart == null || springStart == null) return "同步周课表后，这里会显示当前教学周与学期进度"
    val monday = today.monday()
    return when {
        today < fallStart -> "距第一学期开课还有 ${ChronoUnit.DAYS.between(today, fallStart)} 天"
        today < springStart -> {
            val number = ChronoUnit.WEEKS.between(fallStart, monday).toInt() + 1
            when {
                number <= 16 -> "第一学期 · 第 $number 教学周"
                number <= 18 -> "第一学期 · 第 ${number - 16} 考试周"
                else -> "寒假 · 第二学期 ${springStart.format(monthDayFmt)} 开课"
            }
        }
        else -> {
            val number = ChronoUnit.WEEKS.between(springStart, monday).toInt() + 1
            when {
                number <= 16 -> "第二学期 · 第 $number 教学周"
                number <= 18 -> "第二学期 · 第 ${number - 16} 考试周"
                number <= 22 -> "小学期 · 第 ${number - 18} 周"
                else -> "暑假"
            }
        }
    }
}

// `termStart` is the first Monday of whichever term is active. The calendar
// always covers a full academic year (Sep–Aug), so derive both semester
// anchors from fall, spring or summer starts.
private fun academicStarts(termStart: LocalDate?): Pair<LocalDate?, LocalDate?> {
    val start = termStart?.monday() ?: return null to null
    return when (start.monthValue) {
        8, 9, 10, 11, 12 -> start to start.plusWeeks(23)
        6, 7 -> {
            val spring = start.minusWeeks(18)
            spring.minusWeeks(23) to spring
        }
        else -> {
            val fall = start.minusWeeks(23)
            fall to start
        }
    }
}

private fun formatRange(start: LocalDate, end: LocalDate): String =
    if (start.year == end.year) {
        "${start.format(monthDayFmt)} – ${end.format(monthDayFmt)}"
    } else {
        "${start.format(fullDateFmt)} – ${end.format(fullDateFmt)}"
    }

@Composable
internal fun CalendarInfoScreen(
    ink: Color,
    today: LocalDate,
    termStart: LocalDate?,
    backLabel: String = "返回校园",
    back: () -> Unit
) {
    val context = LocalContext.current
    val look = LocalLook.current
    val isCurrentlySummer = remember(today) { isXjtuSummerSchedule(today) }
    var viewSummer by remember(today) { mutableStateOf(isCurrentlySummer) }
    var showTimetable by rememberSaveable { mutableStateOf(false) }
    var showOfficial by remember { mutableStateOf(false) }

    val (fallStart, springStart) = remember(termStart) { academicStarts(termStart) }
    val academicYear = remember(fallStart, today) {
        fallStart?.year ?: if (today.monthValue >= 9) today.year else today.year - 1
    }
    val status = remember(today, fallStart, springStart) { semesterStatus(today, fallStart, springStart) }
    val warm = if (look.dark) Color(0xFFFFC15E) else Color(0xFFD97706)
    val cool = if (look.dark) Color(0xFF47E0B8) else Color(0xFF0D9488)
    val holidayRed = if (look.dark) Color(0xFFFF8F8F) else Color(0xFFD93B3B)

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LauncherIconButton(back, Modifier.skinPill(), waveColor = look.accent) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, backLabel, tint = profileInk)
            }
            Column(Modifier.weight(1f)) {
                Text("学年校历", color = ink, style = look.title, fontWeight = FontWeight.Bold)
                Text("$academicYear–${academicYear + 1} 学年 · 教学周、考试周与假期一览", color = ink.copy(alpha = 0.82f), fontSize = 13.sp)
            }
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            LauncherCard {
                Column(
                    Modifier.fillMaxWidth().skinPanel(strong = true).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.DateRange, null, tint = look.accent, modifier = Modifier.size(20.dp))
                        Text(status, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = look.accent)
                    }
                    Text(
                        "左侧数字 1–16 为教学周，考 = 考试周，寒 = 寒假，小 = 小学期，暑 = 暑假；红色标注为法定节假日与校庆日。",
                        color = profileMuted,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CalendarLegendDot(look.accent, "今天")
                CalendarLegendDot(warm, "考试周")
                CalendarLegendDot(cool, "小学期")
                CalendarLegendDot(holidayRed, "节假日/校庆")
                CalendarLegendDot(profileMuted.copy(alpha = 0.55f), "寒暑假")
            }

            AcademicYearCalendar(
                academicYear = academicYear,
                today = today,
                fallStart = fallStart,
                springStart = springStart
            )

            if (fallStart != null && springStart != null) {
                LauncherCard {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.EventAvailable, null, tint = look.accent, modifier = Modifier.size(19.dp))
                            Text("重要节点", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = profileInk)
                        }
                        CalendarKeyDate("第一学期开课", fallStart, look.accent)
                        CalendarKeyDate("第一学期考试周", fallStart.plusWeeks(16), fallStart.plusWeeks(18).minusDays(1), warm)
                        CalendarKeyDate("寒假", fallStart.plusWeeks(18), springStart.minusDays(1), profileMuted)
                        CalendarKeyDate("第二学期开课", springStart, look.accent)
                        CalendarKeyDate("交大校庆日", LocalDate.of(academicYear + 1, 4, 8), holidayRed)
                        CalendarKeyDate("第二学期考试周", springStart.plusWeeks(16), springStart.plusWeeks(18).minusDays(1), warm)
                        CalendarKeyDate("小学期", springStart.plusWeeks(18), springStart.plusWeeks(22).minusDays(1), cool)
                        CalendarKeyDate("暑假", springStart.plusWeeks(22), null, profileMuted)
                        Text(
                            "教学周与假期按本学年校历基准推导；法定调休与大型活动以教务处官方通知为准。",
                            color = profileMuted,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                }
            }

            LauncherCard {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Schedule, null, tint = look.accent, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("交大节次作息表", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = profileInk, modifier = Modifier.weight(1f))
                        LauncherTextButton({ showTimetable = !showTimetable }) {
                            Text(if (showTimetable) "收起" else "展开")
                        }
                    }
                    if (!showTimetable) {
                        Text(
                            "冬季下午 14:00 起、夏季下午 14:30 起，午休不占节次。点击「展开」查看全天 11 节时刻。",
                            color = profileMuted,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "当前${if (viewSummer) "夏季" else "冬季"}作息",
                                color = profileMuted,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f)
                            )
                            SeasonTogglePill("冬季", !viewSummer, look.accent, look.onAccent) { viewSummer = false }
                            Spacer(Modifier.width(6.dp))
                            SeasonTogglePill("夏季", viewSummer, look.accent, look.onAccent) { viewSummer = true }
                        }
                        Text(
                            if (viewSummer) "夏季（5月1日–9月30日）：下午与晚间较冬季整体顺延 30 分钟，午休不占节次"
                            else "冬季（10月1日–次年4月30日）：上午 08:00 起，下午 14:00 起，晚间 19:10 起，午休不占节次",
                            color = profileMuted,
                            fontSize = 12.sp
                        )
                        val groups = listOf(
                            "上午" to (1..4),
                            "下午" to (5..8),
                            "晚上" to (9..11)
                        )
                        groups.forEachIndexed { groupIndex, (sectionLabel, range) ->
                            if (groupIndex > 0) HorizontalDivider(color = profileMuted.copy(alpha = 0.12f))
                            Text(sectionLabel, color = look.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            range.forEach { period ->
                                val (start, end) = xjtuPeriodRange(period, viewSummer)
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("第 $period 节", Modifier.width(68.dp), fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = profileInk)
                                    Text(
                                        "${start.format(calendarTimeFmt)} – ${end.format(calendarTimeFmt)}",
                                        color = profileInk.copy(alpha = 0.85f),
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LauncherTextButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("交大官方校历", OFFICIAL_CALENDAR_URL))
                        Toast.makeText(context, "已复制教务处校历链接", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("复制校历链接") }
                LauncherButton(
                    onClick = { showOfficial = true },
                    modifier = Modifier.weight(1f)
                ) { Text("教务处官方校历") }
            }
        }
    }

    if (showOfficial) {
        CampusWebPortalDialog(
            target = InAppWebTarget(
                title = "教务处官方校历",
                subtitle = "due.xjtu.edu.cn · $academicYear–${academicYear + 1} 学年校历原图",
                url = OFFICIAL_CALENDAR_URL
            ),
            onDismiss = { showOfficial = false }
        )
    }
}

@Composable
private fun AcademicYearCalendar(
    academicYear: Int,
    today: LocalDate,
    fallStart: LocalDate?,
    springStart: LocalDate?
) {
    val startMonth = remember(academicYear) { YearMonth.of(academicYear, 9) }
    val months = remember(startMonth) { (0L until 12L).map { startMonth.plusMonths(it) } }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 560.dp) 3 else 2
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            months.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { month ->
                        MonthCalendarCard(
                            month = month,
                            today = today,
                            fallStart = fallStart,
                            springStart = springStart,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun MonthCalendarCard(
    month: YearMonth,
    today: LocalDate,
    fallStart: LocalDate?,
    springStart: LocalDate?,
    modifier: Modifier = Modifier
) {
    val look = LocalLook.current
    val warm = if (look.dark) Color(0xFFFFC15E) else Color(0xFFD97706)
    val cool = if (look.dark) Color(0xFF47E0B8) else Color(0xFF0D9488)
    val holidayRed = if (look.dark) Color(0xFFFF8F8F) else Color(0xFFD93B3B)
    val first = remember(month) { month.atDay(1) }
    val gridStart = remember(first) { first.minusDays(((first.dayOfWeek.value + 6) % 7).toLong()) }

    Column(
        modifier.skinPanel(RoundedCornerShape(14.dp), print = false)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${month.monthValue}月", color = profileInk, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text("${month.year}", color = profileMuted, fontSize = 9.sp)
        }
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.width(14.dp))
            listOf("一", "二", "三", "四", "五", "六", "日").forEach { label ->
                Text(
                    label,
                    Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    color = profileMuted,
                    fontSize = 9.sp,
                    maxLines = 1
                )
            }
        }
        repeat(6) { week ->
            val monday = gridStart.plusWeeks(week.toLong())
            val hasAnyInMonth = (0L..6L).any { d ->
                val dt = monday.plusDays(d)
                dt.year == month.year && dt.monthValue == month.monthValue
            }
            if (!hasAnyInMonth) return@repeat
            Row(
                Modifier.fillMaxWidth().height(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val label = weekLabel(monday, fallStart, springStart)
                Text(
                    label.orEmpty(),
                    Modifier.width(14.dp),
                    color = when (label) {
                        "考" -> warm
                        "寒", "暑" -> profileMuted
                        "小" -> cool
                        else -> profileMuted
                    },
                    fontSize = 8.sp,
                    maxLines = 1
                )
                repeat(7) { day ->
                    val date = monday.plusDays(day.toLong())
                    val inMonth = date.year == month.year && date.monthValue == month.monthValue
                    val isToday = inMonth && date == today
                    val holiday = if (inMonth) xjtuHolidayLabel(date) else null
                    val zone = if (inMonth) calendarZone(date, fallStart, springStart) else CalendarZone.NONE
                    val background = when {
                        !inMonth -> Color.Transparent
                        isToday -> look.accent
                        holiday != null -> holidayRed.copy(alpha = 0.16f)
                        zone == CalendarZone.EXAM -> warm.copy(alpha = 0.20f)
                        zone == CalendarZone.SUMMER -> cool.copy(alpha = 0.16f)
                        zone == CalendarZone.BREAK || zone == CalendarZone.VACATION -> profileMuted.copy(alpha = 0.13f)
                        else -> Color.Transparent
                    }
                    Box(
                        Modifier.weight(1f).padding(1.dp).height(18.dp).clip(CircleShape).background(background),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "${date.dayOfMonth}",
                            color = when {
                                isToday -> look.onAccent
                                !inMonth -> profileMuted.copy(alpha = 0.30f)
                                holiday != null -> holidayRed
                                date.dayOfWeek.value >= 6 -> profileMuted
                                else -> profileInk
                            },
                            fontWeight = if (isToday || holiday != null) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 9.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarLegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, color = profileMuted, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun CalendarKeyDate(label: String, start: LocalDate, accent: Color) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(accent))
        Text(label, Modifier.weight(1f), color = profileInk, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Text(start.format(monthDayFmt), color = profileMuted, fontSize = 12.sp)
    }
}

@Composable
private fun CalendarKeyDate(label: String, start: LocalDate, end: LocalDate?, accent: Color) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(accent))
        Text(label, Modifier.weight(1f), color = profileInk, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Text(
            if (end == null) "${start.format(monthDayFmt)} 起" else formatRange(start, end),
            color = profileMuted,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun SeasonTogglePill(label: String, selected: Boolean, accent: Color, onAccent: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(CircleShape)
            .background(if (selected) accent else accent.copy(alpha = 0.10f))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp)
    ) {
        Text(
            label,
            color = if (selected) onAccent else profileMuted,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}
