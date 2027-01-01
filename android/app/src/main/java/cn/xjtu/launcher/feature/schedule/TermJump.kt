package cn.xjtu.launcher.feature.schedule

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.monday
import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.design.Spacing
import cn.xjtu.launcher.design.components.LauncherTextButton
import cn.xjtu.launcher.design.skinPanel
import cn.xjtu.launcher.design.skinPill
import cn.xjtu.launcher.design.weekInk
import cn.xjtu.launcher.design.weekMuted
import java.time.LocalDate

@Composable
internal fun TermJump(
    current: LocalDate,
    today: LocalDate,
    ranges: List<Pair<LocalDate, LocalDate>>,
    returnDate: LocalDate,
    onSelect: (LocalDate) -> Unit,
    weeks: @Composable (Pair<LocalDate, LocalDate>?) -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var choosingDate by rememberSaveable { mutableStateOf(false) }
    val accent = LocalLook.current.accent
    val terms = ranges.filter { it.first <= it.second }.distinct().sortedBy { it.first }
    val active = terms.lastOrNull { today in it.first..it.second }
    val showing = courseTerm(current, terms)
    val upcoming = terms.firstOrNull { it.first > (active?.second ?: today) }
    fun name(term: Pair<LocalDate, LocalDate>) = when {
        term == active -> "本学期"
        term == upcoming -> "下学期"
        term.first > today -> "后续学期"
        else -> "往期课表"
    }
    Column(Modifier.fillMaxWidth().skinPanel(RoundedCornerShape(18.dp), print = false)) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = !expanded }
                .heightIn(min = 48.dp).padding(horizontal = Spacing.content, vertical = Spacing.related),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.related)
        ) {
            Icon(Icons.Default.School, null, Modifier.size(20.dp), tint = accent)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val title = when {
                        terms.isEmpty() -> "未同步校历"
                        expanded -> "已同步 ${terms.size} 个学期"
                        showing != null -> name(showing)
                        else -> "其他日期"
                    }
                    Text(title,
                        Modifier.weight(1f), color = weekInk, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text("切换学期", color = accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        null, Modifier.size(18.dp), tint = accent)
                }
                if (showing != null && !expanded) {
                    Text("${showing.first} 至 ${showing.second}", color = weekMuted, fontSize = 13.sp)
                }
            }
        }
        if (expanded) {
            // Keep the two most useful destinations above older and later terms.
            val choices = (listOfNotNull(active, upcoming, showing) + terms.asReversed()).distinct()
            choices.forEach { range ->
                val (first, last) = range
                val selected = range == showing
                HorizontalDivider(Modifier.padding(horizontal = Spacing.content), color = weekInk.copy(.10f))
                Row(
                    Modifier.fillMaxWidth().selectable(selected, role = Role.Button) {
                        onSelect(when (range) {
                            showing -> current.coerceIn(first, last)
                            active -> returnDate.takeIf { it in first..last } ?: today
                            else -> first
                        })
                    }.padding(Spacing.content),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.related)
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (range == active && !selected) "回到本学期" else name(range),
                                color = if (selected) accent else weekInk, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            if (range == active) Text("进行中", color = accent, fontSize = 12.sp)
                        }
                        Text("$first 至 $last", color = weekMuted, fontSize = 13.sp)
                    }
                    if (selected) Icon(Icons.Default.Check, "正在查看", Modifier.size(20.dp), tint = accent)
                    else Icon(Icons.Default.ChevronRight, null, Modifier.size(18.dp), tint = weekMuted)
                }
            }
            if (upcoming == null) {
                Text(if (terms.isEmpty()) "暂未同步校历，可选择日期查看对应周。"
                    else "暂未同步下学期日期，可按日期查看课表。",
                    Modifier.padding(horizontal = Spacing.content, vertical = Spacing.related),
                    color = weekMuted, fontSize = 13.sp)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val first = current.monday()
        Text("已选  ${first.shortDate()} – ${first.plusDays(6).shortDate()}", Modifier.weight(1f),
            color = weekInk, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        LauncherTextButton({ choosingDate = true }) {
            Icon(Icons.Default.CalendarMonth, null, Modifier.size(16.dp), tint = accent)
            Spacer(Modifier.width(Spacing.caption))
            Text("按日期查看", color = accent, fontSize = 13.sp)
        }
    }
    if (!expanded) weeks(showing)
    if (choosingDate) {
        val initial = current.coerceIn(LocalDate.of(1900, 1, 1), LocalDate.of(2200, 12, 31))
        CourseDatePicker(initial, { choosingDate = false }) { day ->
            choosingDate = false
            onSelect(day)
        }
    }
}

@Composable
internal fun WeekCalendar(
    weeks: IntRange, selected: Int, thisWeek: Int,
    monday: (Int) -> LocalDate, label: (Int) -> String, choose: (Int) -> Unit
) {
    val look = LocalLook.current
    val shape = RoundedCornerShape(13.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().skinPanel(RoundedCornerShape(20.dp), print = false)
        .padding(Spacing.related)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns = (maxWidth / (64.dp * scale)).toInt().coerceIn(2, 5)
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.caption)) {
            weeks.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.caption)) {
                    row.forEach { index ->
                        val chosen = selected == index
                        val now = thisWeek == index
                        val start = monday(index)
                        val date = "${start.monthValue}/${start.dayOfMonth}"
                        val title = label(index)
                        val fill = when {
                            chosen -> Modifier.skinPill(shape, active = true)
                            now -> Modifier.border(1.5.dp, look.accent, shape)
                            else -> Modifier
                        }
                        Column(Modifier.weight(1f).clip(shape).then(fill)
                            .selectable(chosen, role = Role.Button) { choose(index) }
                            .semantics { if (chosen) stateDescription = "正在查看" }
                            .heightIn(min = 48.dp).padding(vertical = Spacing.caption),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text(title, fontSize = 14.sp, lineHeight = 19.sp,
                                fontWeight = if (chosen || now) FontWeight.Bold else FontWeight.Medium,
                                color = if (chosen) look.onAccent else if (now) look.accent else weekInk)
                            val detail = when {
                                now && title != "本周" -> "本周"
                                title != date -> date
                                else -> null
                            }
                            if (detail != null) Text(detail, fontSize = 11.sp, lineHeight = 15.sp,
                                fontWeight = if (now) FontWeight.Bold else FontWeight.Normal,
                                color = if (chosen) look.onAccent else if (now) look.accent else weekMuted)
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
