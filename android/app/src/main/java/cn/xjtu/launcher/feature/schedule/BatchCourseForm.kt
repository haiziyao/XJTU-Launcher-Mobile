package cn.xjtu.launcher.feature.schedule

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.data.CourseEdits
import cn.xjtu.launcher.data.monday
import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.design.Spacing
import cn.xjtu.launcher.design.components.LauncherButton
import cn.xjtu.launcher.design.components.LauncherTextButton
import cn.xjtu.launcher.design.skinPanel
import cn.xjtu.launcher.design.weekInk
import cn.xjtu.launcher.design.weekMuted
import java.time.LocalDate

private fun weekSummary(weeks: Set<Int>, onceLabel: String): String {
    if (weeks.isEmpty()) return onceLabel
    val first = weeks.min()
    val last = weeks.max()
    if (first == last) return "第 $first 周"
    val range = "第 $first–$last 周"
    return when {
        weeks.size == last - first + 1 -> "$range · 每周"
        weeks == (first..last step 2).toSet() -> "$range · " + if (first % 2 == 0) "双周" else "单周"
        else -> "自选 ${weeks.size} 周"
    }
}

private fun timeSummary(slots: List<Triple<LocalDate, Int, Int>>, repeat: Boolean): String {
    if (slots.isEmpty()) return "请选择时段"
    val days = slots.map { it.first }.distinct().sorted()
    val oneWeek = days.first().monday() == days.last().monday()
    val heading = if (!repeat && oneWeek && days.size > 1)
        "${days.first().shortDate()}至${days.last().shortDate()}\n" else ""
    return heading + slots.groupBy({ it.second to it.third }, { it.first }).entries.joinToString("\n") { (span, dates) ->
        val (start, end) = span
        val whenText = if (!repeat && (!oneWeek || days.size == 1)) {
            // Conflicts may span several weeks. Keep each date tied to its actual period.
            dates.distinct().sorted().joinToString("、") { "${it.shortDate()} 周${weekDays[it.dayOfWeek.value - 1]}" }
        } else {
            dates.map { it.dayOfWeek.value }.distinct().sorted().joinToString("、", prefix = "周") {
                weekDays[it - 1].toString()
            }
        }
        val period = if (start == end) "$start" else "$start–$end"
        "$whenText · 第 $period 节"
    }
}

@Composable
private fun FormChoice(
    icon: ImageVector, label: String, summary: String, indicator: ImageVector, enabled: Boolean,
    onClick: () -> Unit
) {
    val accent = LocalLook.current.accent
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 58.dp).padding(horizontal = Spacing.content, vertical = Spacing.related),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.content)
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = accent)
        Column(Modifier.weight(1f)) {
            Text(label, color = weekInk, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(summary, color = weekMuted, fontSize = 13.sp, lineHeight = 19.sp)
        }
        Icon(indicator, null, Modifier.size(20.dp), tint = accent)
    }
}

@Composable
internal fun BatchCourseForm(
    chosen: Set<Pair<LocalDate, Int>>, termStart: LocalDate?, edits: CourseEdits, courses: List<Course>,
    initialTitle: String = "", initialRoom: String = "",
    term: Pair<LocalDate, LocalDate>? = null,
    changeSlots: ((Set<Pair<LocalDate, Int>>) -> Unit)? = null,
    reselect: () -> Unit, save: (List<Course>) -> Unit
) {
    var title by rememberSaveable { mutableStateOf(initialTitle) }
    var room by rememberSaveable { mutableStateOf(initialRoom) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    // Preserve the original week bounds, including an unselected final week in odd-week mode.
    val weekState = rememberSaveableStateHolder()
    // A delayed calendar may supply the default range. It must never expand a
    // user's explicit odd/even or custom selection back to every week.
    var selectedWeeks by rememberSaveable { mutableStateOf<IntArray?>(null) }
    var once by rememberSaveable { mutableStateOf(false) }
    var firstMonday by rememberSaveable { mutableStateOf<Long?>(null) }
    val weeks = if (once) emptySet() else selectedWeeks?.toSet() ?: (1..courseWeekCount(term)).toSet()
    val initial = chosen.minOfOrNull { it.first } ?: return
    val monday = term?.first?.monday() ?: firstMonday?.let { LocalDate.ofEpochDay(it) } ?: (termStart ?: initial).monday()
    val needsCalendar = !once && term == null && termStart == null && firstMonday == null
    val slots = mergedSlots(chosen)
    var adjusting by remember { mutableStateOf(false) }
    val dayCount = slots.distinctBy { it.first }.size
    val onceLabel = if (dayCount > 1) "仅所选 $dayCount 天" else "仅本次"
    val dates = expandSlots(chosen, monday, weeks, term)
    val name = title.trim()
    val place = room.trim()
    val proposed = dates.map { (date, start, end) -> Course(name, place, date, start, end) }
    val existing = remember(courses) { courses.groupBy { it.date } }
    val additions = proposed.filterNot { it in existing[it.date].orEmpty() }
    val duplicates = proposed.size - additions.size
    val conflicts = additions.filter { new ->
        existing[new.date].orEmpty().any { old -> old.start <= new.end && new.start <= old.end }
    }
    var confirming by remember(additions, conflicts, needsCalendar) { mutableStateOf(false) }
    val enabled = edits.ready && !edits.saving
    val focus = LocalFocusManager.current
    val look = LocalLook.current
    val shape = RoundedCornerShape(16.dp)
    val colors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = look.milk, unfocusedContainerColor = look.panel,
        unfocusedBorderColor = look.accent.copy(alpha = .18f)
    )
    OutlinedTextField(
        title, { title = it }, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
        label = { Text("课程名称") }, placeholder = { Text("课程或临时事项") },
        shape = shape, colors = colors, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
    )
    OutlinedTextField(
        room, { room = it }, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
        label = { Text("地点") }, placeholder = { Text("选填") },
        shape = shape, colors = colors, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() })
    )
    Column(Modifier.fillMaxWidth().skinPanel(shape, print = false)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                FormChoice(Icons.Default.Schedule, "已选时段", timeSummary(slots, !once),
                    Icons.Default.Edit, enabled) {
                    focus.clearFocus()
                    reselect()
                }
            }
            if (slots.size == 1 && changeSlots != null) {
                LauncherTextButton({ focus.clearFocus(); adjusting = true }, enabled = enabled) {
                    Text(if (once) "调整日期和节次" else "调整节次")
                }
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = Spacing.content), color = weekInk.copy(alpha = .10f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                FormChoice(Icons.Default.Repeat, if (once) "单次安排" else "按周重复", weekSummary(weeks, onceLabel),
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, enabled) {
                    focus.clearFocus()
                    once = false
                    expanded = !expanded
                }
            }
            if (!expanded) LauncherTextButton({ focus.clearFocus(); once = !once }, enabled = enabled) {
                Text(if (once) "按周重复" else onceLabel)
            }
        }
    }
    if (adjusting && slots.size == 1 && changeSlots != null) {
        AdjustCourseTime(slots.single(), once, dismiss = { adjusting = false }) { day, first, last ->
            changeSlots((first..last).mapTo(mutableSetOf()) { day to it })
            adjusting = false
        }
    }
    if (needsCalendar) {
        Text("未获取到校历，暂按 $monday 为第 1 周周一。请核对或在周次中校准。",
            color = weekMuted, fontSize = 13.sp)
    }
    if (expanded && enabled) {
        weekState.SaveableStateProvider("weeks") {
            CourseWeeks(monday, weeks, onMonday = { firstMonday = it.monday().toEpochDay() },
                onWeeks = {
                    if (it.isEmpty()) { once = true; expanded = false }
                    else selectedWeeks = it.toIntArray()
                }, onceLabel = onceLabel, termWeeks = term?.let { courseWeekCount(it) })
        }
    }
    if (weeks.isNotEmpty() && dates.isNotEmpty()) {
        val first = dates.first().first
        val last = dates.last().first
        val span = if (first == last) "$first" else "$first 至 $last"
        Text("$span · 共 ${dates.size} 次", color = weekInk, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        if (term != null) {
            val perWeek = expandSlots(chosen, monday, setOf(1)).size
            val omitted = perWeek * weeks.size - dates.size
            if (omitted > 0) Text("已略过学期外的 $omitted 次安排", color = weekMuted, fontSize = 13.sp)
        }
    }
    if (dates.isEmpty()) Text("所选时段不在学期内，请调整周次或选择单次安排。", color = MaterialTheme.colorScheme.error)
    if (name.isNotEmpty() && duplicates > 0) {
        Text(if (additions.isEmpty()) "已有完全相同的课程" else "已跳过 $duplicates 次重复安排",
            color = weekMuted, fontSize = 13.sp)
    }
    if (conflicts.isNotEmpty()) {
        Text("${conflicts.size} 次安排与已有课程冲突", color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
    }
    if (weeks.isNotEmpty()) {
        Text("仅核对已同步的课程，其他周同步后再核对。", color = weekMuted, fontSize = 13.sp)
    }
    edits.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    LauncherButton({
        focus.clearFocus()
        if (needsCalendar || conflicts.isNotEmpty()) confirming = true else save(additions)
    }, Modifier.fillMaxWidth().heightIn(min = 50.dp), enabled = enabled && name.isNotEmpty() && additions.isNotEmpty(),
        shape = shape) {
        Text(when {
            edits.saving -> "正在保存…"
            additions.size > 1 -> "保存到本机 · ${additions.size} 次"
            else -> "保存到本机"
        }, fontWeight = FontWeight.Bold)
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            containerColor = look.dialogSurface,
            titleContentColor = weekInk, textContentColor = weekInk,
            title = { Text("核对安排") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(Spacing.related)) {
                    if (needsCalendar) Text("当前没有校历。确认以 $monday 为第 1 周周一？")
                    if (conflicts.isNotEmpty()) {
                        Text("以下时段已有课程，继续保存将保留两项安排。")
                        Text(timeSummary(conflicts.map { Triple(it.date, it.start, it.end) }, false))
                    }
                    Text("将新增 ${additions.size} 次安排。")
                }
            },
            confirmButton = {
                LauncherTextButton({
                    confirming = false
                    save(additions)
                }, enabled = enabled) {
                    Text(if (conflicts.isEmpty()) "确认保存" else "保留冲突并保存")
                }
            },
            dismissButton = {
                LauncherTextButton({ confirming = false }) { Text("返回修改") }
            }
        )
    }
}
