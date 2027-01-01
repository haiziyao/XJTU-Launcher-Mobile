package cn.xjtu.launcher.feature.schedule

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.data.CourseEdits
import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.design.Spacing
import cn.xjtu.launcher.design.components.LauncherButton
import cn.xjtu.launcher.design.components.LauncherIconButton
import cn.xjtu.launcher.design.components.LauncherTextButton
import cn.xjtu.launcher.design.weekMuted
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.Instant

private val courseYears = 1900..2200

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CourseDatePicker(initial: LocalDate, dismiss: () -> Unit, select: (LocalDate) -> Unit) {
    // Material date selections represent midnight UTC, independent of the device time zone.
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        yearRange = courseYears
    )
    val surface = LocalLook.current.dialogSurface
    val colors = DatePickerDefaults.colors(containerColor = surface)
    DatePickerDialog(
        onDismissRequest = dismiss,
        colors = colors,
        confirmButton = {
            LauncherTextButton({
                picker.selectedDateMillis?.let { select(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
            }, enabled = picker.selectedDateMillis != null) { Text("确定") }
        },
        dismissButton = { LauncherTextButton(dismiss) { Text("取消") } }
    ) {
        DatePicker(picker, modifier = Modifier.verticalScroll(rememberScrollState()),
            title = null, headline = null, showModeToggle = false, colors = colors)
    }
}

@Composable
internal fun CourseForm(old: Course, edits: CourseEdits, courses: List<Course>, save: (Course?) -> Unit) {
    var title by remember { mutableStateOf(old.title) }
    var room by remember { mutableStateOf(old.room) }
    var day by remember { mutableStateOf(old.date.toString()) }
    var start by remember { mutableStateOf(old.start.toString()) }
    var end by remember { mutableStateOf(old.end.toString()) }
    var confirm by remember { mutableStateOf(false) }
    var pickingDate by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val date = runCatching { LocalDate.parse(day) }.getOrNull()?.takeIf { it.year in courseYears }
    val first = start.toIntOrNull() ?: 0
    val last = end.toIntOrNull() ?: 0
    val candidate = if (date != null && first in 1..16 && last in first..16 && title.isNotBlank())
        Course(title.trim(), room.trim(), date, first, last) else null
    Text("仅修改本机这一次课程，刷新后保留。", color = weekMuted)
    val shape = RoundedCornerShape(16.dp)
    val colors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = LocalLook.current.milk,
        unfocusedContainerColor = LocalLook.current.panel,
        unfocusedBorderColor = LocalLook.current.accent.copy(alpha = .18f)
    )
    OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), singleLine = true, shape = shape, colors = colors, label = { Text("课程名称") })
    OutlinedTextField(room, { room = it }, Modifier.fillMaxWidth(), singleLine = true, shape = shape, colors = colors, label = { Text("地点") })
    OutlinedTextField(day, { day = it }, Modifier.fillMaxWidth(), singleLine = true, shape = shape, colors = colors,
        isError = date == null, label = { Text("日期（YYYY-MM-DD）") },
        trailingIcon = {
            LauncherIconButton({ focus.clearFocus(); pickingDate = true }, enabled = !edits.saving) {
                Icon(Icons.Rounded.CalendarMonth, "选择日期", tint = LocalLook.current.accent)
            }
        })
    if (pickingDate) {
        val fallback = old.date.coerceIn(LocalDate.of(courseYears.first, 1, 1), LocalDate.of(courseYears.last, 12, 31))
        CourseDatePicker(date ?: fallback, { pickingDate = false }) {
            day = it.toString()
            pickingDate = false
        }
    }
    PeriodFields(start, end, { start = it }, { end = it })
    val duplicate = candidate != old && candidate != null && candidate in courses
    if (duplicate) Text("已有完全相同的课程", color = MaterialTheme.colorScheme.error)
    else if (courses.any { it != old && it.date == date && it.start <= last && first <= it.end }) {
        Text("与已有课程冲突，保存后可点开查看全部。", color = weekMuted)
    }
    edits.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    LauncherButton({ candidate?.let { save(it) } }, Modifier.fillMaxWidth().heightIn(min = 50.dp),
        enabled = !edits.saving && candidate != null && candidate != old && !duplicate) {
        Text(if (edits.saving) "正在保存…" else "保存到本机")
    }
    val added = edits.changes.any { it.original == null && it.replacement == old }
    val action = if (added) "删除自定义课" else "隐藏这次课"
    LauncherTextButton({ confirm = true }, enabled = !edits.saving) {
        Text(action, color = MaterialTheme.colorScheme.error)
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("$action？") },
        text = { Text(if (added) "删除后无法恢复。" else "教务数据不变，可在课表下方的本地修改中恢复。") },
        confirmButton = { LauncherTextButton({ confirm = false; save(null) }) { Text("确认") } },
        dismissButton = { LauncherTextButton({ confirm = false }) { Text("取消") } })
}

@Composable
private fun PeriodFields(start: String, end: String, changeStart: (String) -> Unit, changeEnd: (String) -> Unit) {
    val first = start.toIntOrNull() ?: 0
    val last = end.toIntOrNull() ?: 0
    val numberInput = KeyboardOptions(keyboardType = KeyboardType.Number)
    val shape = RoundedCornerShape(16.dp)
    val colors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = LocalLook.current.milk,
        unfocusedContainerColor = LocalLook.current.panel,
        unfocusedBorderColor = LocalLook.current.accent.copy(alpha = .18f)
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(start, changeStart, Modifier.weight(1f), singleLine = true, shape = shape,
            colors = colors, keyboardOptions = numberInput, isError = first !in 1..16, label = { Text("开始节次") })
        OutlinedTextField(end, changeEnd, Modifier.weight(1f), singleLine = true, shape = shape,
            colors = colors, keyboardOptions = numberInput, isError = last !in first..16 || last < 1,
            label = { Text("结束节次") })
    }
}

@Composable
internal fun AdjustCourseTime(
    slot: Triple<LocalDate, Int, Int>, once: Boolean, dismiss: () -> Unit, apply: (LocalDate, Int, Int) -> Unit
) {
    var day by remember { mutableStateOf(slot.first) }
    var start by remember { mutableStateOf(slot.second.toString()) }
    var end by remember { mutableStateOf(slot.third.toString()) }
    var picking by remember { mutableStateOf(false) }
    val first = start.toIntOrNull() ?: 0
    val last = end.toIntOrNull() ?: 0
    AlertDialog(
        onDismissRequest = dismiss, containerColor = LocalLook.current.dialogSurface,
        // The platform's minimum dialog width can trigger a second, conflicting
        // measure pass for the weighted period fields above a modal sheet.
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 16.dp).widthIn(max = 440.dp),
        title = { Text(if (once) "调整日期和节次" else "调整节次") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.related)) {
                if (once) LauncherTextButton({ picking = true }) {
                    Icon(Icons.Rounded.CalendarMonth, "选择日期")
                    Text("  $day")
                }
                PeriodFields(start, end, { start = it }, { end = it })
            }
        },
        confirmButton = {
            LauncherTextButton({ apply(day, first, last) }, enabled = first in 1..16 && last in first..16) {
                Text("确定")
            }
        },
        dismissButton = { LauncherTextButton(dismiss) { Text("取消") } }
    )
    if (picking) CourseDatePicker(day, { picking = false }) {
        day = it
        picking = false
    }
}
