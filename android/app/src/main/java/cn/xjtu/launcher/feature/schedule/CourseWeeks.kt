package cn.xjtu.launcher.feature.schedule

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.design.Spacing
import cn.xjtu.launcher.design.components.LauncherIconButton
import cn.xjtu.launcher.design.skinPanel
import cn.xjtu.launcher.design.skinPill
import cn.xjtu.launcher.design.weekInk
import cn.xjtu.launcher.design.weekMuted
import java.time.LocalDate

private enum class RepeatRule(val label: String) {
    Every("每周"), Odd("单周"), Even("双周"), Custom("自选");

    fun select(range: IntRange): Set<Int> = when (this) {
        Every -> range.toSet()
        Odd -> range.filterTo(mutableSetOf()) { it % 2 == 1 }
        Even -> range.filterTo(mutableSetOf()) { it % 2 == 0 }
        Custom -> emptySet()
    }
}

@Composable
internal fun CourseWeeks(
    monday: LocalDate, weeks: Set<Int>, onMonday: (LocalDate) -> Unit, onWeeks: (Set<Int>) -> Unit,
    onceLabel: String = "仅本次", termWeeks: Int? = null
) {
    val lastTeachingWeek = termWeeks ?: 24
    val allWeeks = termWeeks ?: 16
    // Keep the actual bounds when toggling parity, e.g. 1–16 → odd → even must include 16.
    var first by rememberSaveable { mutableIntStateOf(weeks.minOrNull() ?: 1) }
    var last by rememberSaveable { mutableIntStateOf(weeks.maxOrNull() ?: allWeeks) }
    var rule by rememberSaveable {
        mutableStateOf(RepeatRule.entries.firstOrNull { it.select(first..last) == weeks } ?: RepeatRule.Custom)
    }
    var previousCount by rememberSaveable { mutableIntStateOf(allWeeks) }
    LaunchedEffect(allWeeks) {
        if (previousCount != allWeeks && weeks == (1..allWeeks).toSet()) {
            first = 1
            last = allWeeks
            rule = RepeatRule.Every
        }
        previousCount = allWeeks
    }
    fun applyRange(start: Int, end: Int, repeat: RepeatRule) {
        first = start
        last = end
        val selected = repeat.select(start..end)
        // Only an explicit "仅本次" may return an empty set to the editor.
        rule = if (selected.isEmpty()) RepeatRule.Every else repeat
        onWeeks(selected.ifEmpty { (start..end).toSet() })
    }

    Column(Modifier.fillMaxWidth().skinPanel(RoundedCornerShape(18.dp), print = false)
        .padding(Spacing.content), verticalArrangement = Arrangement.spacedBy(Spacing.related)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
            WeekChoice("1–$allWeeks 周", weeks == (1..allWeeks).toSet()) { applyRange(1, allWeeks, RepeatRule.Every) }
            if (allWeeks > 16) {
                WeekChoice("1–16 周", weeks == (1..16).toSet()) { applyRange(1, 16, RepeatRule.Every) }
            }
            WeekChoice(onceLabel, weeks.isEmpty()) { onWeeks(emptySet()) }
        }
        if (weeks.isEmpty()) return@Column
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.caption)) {
            RepeatRule.entries.forEach { option ->
                val custom = option == RepeatRule.Custom
                WeekChoice(option.label, rule == option, enabled = custom || option.select(first..last).isNotEmpty()) {
                    if (custom) rule = option else applyRange(first, last, option)
                }
            }
        }
        if (rule == RepeatRule.Custom) {
            Text("已选 ${weeks.size} 周，至少保留一周", color = weekMuted, fontSize = 13.sp)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = if (maxWidth >= 288.dp) 6 else 4
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.caption)) {
                    (1..lastTeachingWeek).chunked(columns).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.caption)) {
                            row.forEach { week ->
                                val checked = week in weeks
                                WeekChoice(week.toString(), checked, !checked || weeks.size > 1, "第 ${week} 周") {
                                    val next = if (checked) weeks - week else weeks + week
                                    first = next.min()
                                    last = next.max()
                                    onWeeks(next)
                                }
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
                WeekBoundary("起始周", first, monday, lastTeachingWeek) { applyRange(it, maxOf(it, last), rule) }
                WeekBoundary("结束周", last, monday, lastTeachingWeek) { applyRange(minOf(first, it), it, rule) }
            }
        }
        if (termWeeks == null) FirstMonday(monday, onMonday)
    }
}

@Composable
private fun RowScope.WeekChoice(
    text: String, selected: Boolean, enabled: Boolean = true, description: String? = null, click: () -> Unit
) {
    val action = if (description == null) {
        Modifier.selectable(selected, enabled, role = Role.Button, onClick = click)
    } else {
        Modifier.toggleable(selected, enabled, role = Role.Checkbox) { click() }
            .semantics { contentDescription = description }
    }
    Box(Modifier.weight(1f).skinPill(RoundedCornerShape(13.dp), active = selected)
        .then(action).heightIn(min = 44.dp).padding(vertical = Spacing.caption),
        contentAlignment = Alignment.Center) {
        Text(text, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = when {
                selected -> MaterialTheme.colorScheme.onPrimary
                enabled -> weekInk
                else -> weekMuted.copy(alpha = .5f)
            })
    }
}

@Composable
private fun RowScope.WeekBoundary(
    label: String, value: Int, monday: LocalDate, lastTeachingWeek: Int, choose: (Int) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.weight(1f)) {
        Row(Modifier.fillMaxWidth().skinPanel(RoundedCornerShape(14.dp), print = false)
            .clickable { open = true }.padding(Spacing.related), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, color = weekMuted, fontSize = 12.sp)
                Text("第 $value 周", color = weekInk, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
            Icon(Icons.Default.ExpandMore, null, Modifier.size(18.dp), tint = weekMuted)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 288.dp)) {
            for (week in 1..lastTeachingWeek) {
                DropdownMenuItem(text = {
                    Text("第 $week 周  ·  ${monday.plusWeeks(week - 1L).shortDate()}",
                        color = if (week == value) LocalLook.current.accent else weekInk)
                }, onClick = { open = false; choose(week) })
            }
        }
    }
}

@Composable
private fun FirstMonday(monday: LocalDate, onMonday: (LocalDate) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { open = !open }.heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("第 1 周周一", Modifier.weight(1f), color = weekMuted, fontSize = 13.sp)
        Text("${monday.year}年${monday.shortDate()}", color = weekInk, fontSize = 13.sp)
        Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            if (open) "收起校准" else "校准开学日期", Modifier.size(18.dp), tint = weekMuted)
    }
    if (open) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            LauncherIconButton({ onMonday(monday.minusWeeks(4)) }) {
                Icon(Icons.Default.KeyboardDoubleArrowLeft, "提前四周", tint = LocalLook.current.accent)
            }
            LauncherIconButton({ onMonday(monday.minusWeeks(1)) }) {
                Icon(Icons.Default.ChevronLeft, "提前一周", tint = LocalLook.current.accent)
            }
            Text("按周调整", Modifier.weight(1f), textAlign = TextAlign.Center, color = weekMuted, fontSize = 12.sp)
            LauncherIconButton({ onMonday(monday.plusWeeks(1)) }) {
                Icon(Icons.Default.ChevronRight, "推后一周", tint = LocalLook.current.accent)
            }
            LauncherIconButton({ onMonday(monday.plusWeeks(4)) }) {
                Icon(Icons.Default.KeyboardDoubleArrowRight, "推后四周", tint = LocalLook.current.accent)
            }
        }
    }
}
