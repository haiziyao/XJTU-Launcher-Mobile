package cn.xjtu.launcher.feature.schedule

import cn.xjtu.launcher.design.LocalLook
import androidx.compose.foundation.shape.RoundedCornerShape

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.data.CourseEdits
import cn.xjtu.launcher.design.components.LauncherButton
import cn.xjtu.launcher.design.components.LauncherTextButton
import cn.xjtu.launcher.design.weekMuted
import java.time.LocalDate

@Composable
internal fun CourseForm(
    old: Course?, selected: LocalDate, period: Int, edits: CourseEdits, courses: List<Course>,
    save: (Course?) -> Unit
) {
    var title by remember { mutableStateOf(old?.title.orEmpty()) }
    var room by remember { mutableStateOf(old?.room.orEmpty()) }
    var day by remember { mutableStateOf((old?.date ?: selected).toString()) }
    var start by remember { mutableStateOf((old?.start ?: period).toString()) }
    val next = period + 1
    val defaultEnd = if (next > 16 || courses.any { it.date == selected && next in it.start..it.end }) period else next
    var end by remember { mutableStateOf((old?.end ?: defaultEnd).toString()) }
    var confirm by remember { mutableStateOf(false) }
    val date = runCatching { LocalDate.parse(day) }.getOrNull()?.takeIf { it.year in 1900..2200 }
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
        isError = date == null, label = { Text("日期（YYYY-MM-DD）") })
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(start, { start = it }, Modifier.weight(1f), singleLine = true, shape = shape, colors = colors,
            isError = first !in 1..16, label = { Text("开始节次") })
        OutlinedTextField(end, { end = it }, Modifier.weight(1f), singleLine = true, shape = shape, colors = colors,
            isError = last !in first..16 || last < 1, label = { Text("结束节次") })
    }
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
    if (old != null) {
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
}
