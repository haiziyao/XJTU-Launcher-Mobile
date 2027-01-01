package cn.xjtu.launcher.feature.schedule

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.xjtu.launcher.data.CourseChange
import cn.xjtu.launcher.data.CourseEdits
import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.design.Spacing
import cn.xjtu.launcher.design.components.LauncherSheet
import cn.xjtu.launcher.design.components.LauncherTextButton
import cn.xjtu.launcher.design.skinPanel
import kotlinx.coroutines.launch

private const val pageSize = 6
private val CourseChange.lesson get() = requireNotNull(replacement ?: original)

@Composable
internal fun CourseHistory(edits: CourseEdits, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val changes = edits.changes
    val groups = remember(changes) {
        // Each ungrouped change keeps its own row, even for identical course names.
        changes.withIndex().groupBy({ it.value.seriesId ?: it.index }, { it.value })
    }
    val enabled = edits.ready && !edits.saving
    var editing by remember(changes) { mutableStateOf<List<CourseChange>?>(null) }
    fun undo(rows: List<CourseChange>) {
        scope.launch {
            if (changes != edits.changes) return@launch
            if (edits.save(changes - rows.toSet()) && edits.changes.isEmpty()) close()
        }
    }
    LauncherSheet("本地修改", close, canDismiss = !edits.saving) {
        edits.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        groups.forEach { (id, rows) ->
            key(id) {
                Column(Modifier.fillMaxWidth().skinPanel(RoundedCornerShape(16.dp))
                    .padding(horizontal = Spacing.content)) {
                    if (rows.size == 1) HistoryRow(rows.first(), enabled) { undo(rows) }
                    else SeriesHistory(rows, enabled, ::undo) { editing = rows }
                }
            }
        }
    }
    editing?.let { rows ->
        EditSeries(rows, changes, enabled, edits.error,
            dismiss = { if (!edits.saving) editing = null }) { next ->
            scope.launch {
                if (changes == edits.changes && edits.save(next)) editing = null
            }
        }
    }
}

@Composable
private fun HistoryRow(change: CourseChange, enabled: Boolean, undo: () -> Unit) {
    val look = LocalLook.current
    val item = change.lesson
    val added = change.original == null
    var confirm by remember(change) { mutableStateOf(false) }
    val action = when {
        change.original == null -> "新增"
        change.replacement == null -> "隐藏"
        else -> "修改"
    }
    val periods = if (item.start == item.end) "${item.start}" else "${item.start}–${item.end}"
    Row(Modifier.fillMaxWidth().padding(vertical = Spacing.related), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("$action · ${item.title}", color = look.inkColor, fontWeight = FontWeight.Medium)
            Text("${item.date} · 第 $periods 节 · ${item.room.ifBlank { "地点待定" }}",
                color = look.mutedColor, style = MaterialTheme.typography.bodySmall)
            if (change.replacement != null) change.original?.let { old ->
                Text("原安排  ${old.title} · ${old.date} · 第 ${old.start}–${old.end} 节 · ${old.room.ifBlank { "地点待定" }}",
                    color = look.mutedColor, style = MaterialTheme.typography.bodySmall)
            }
        }
        LauncherTextButton({ if (added) confirm = true else undo() }, enabled = enabled) {
            Text(if (added) "删除这次" else "恢复")
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false }, containerColor = look.dialogSurface,
        title = { Text("删除这次安排？", color = look.inkColor) },
        text = { Text("「${item.title}」\n${item.date} · 第 $periods 节\n仅删除本机这一次安排，删除后无法恢复。",
            color = look.mutedColor) },
        confirmButton = {
            LauncherTextButton({ confirm = false; undo() }, enabled = enabled) {
                Text("确认删除", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { LauncherTextButton({ confirm = false }) { Text("取消") } }
    )
}

@Composable
private fun SeriesHistory(
    rows: List<CourseChange>, enabled: Boolean, undo: (List<CourseChange>) -> Unit, edit: () -> Unit
) {
    val look = LocalLook.current
    val sorted = remember(rows) { rows.sortedWith(compareBy({ it.lesson.date }, { it.lesson.start })) }
    val first = sorted.first().lesson
    val last = sorted.last().lesson
    val dates = if (first.date == last.date) "${first.date}" else "${first.date} 至 ${last.date}"
    val name = rows.first().lesson.title
    val title = if (rows.all { it.lesson.title == name }) name else "$name 等"
    var expanded by remember { mutableStateOf(false) }
    var confirm by remember(rows) { mutableStateOf(false) }
    var page by remember { mutableIntStateOf(0) }
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (expanded) "收起明细" else "展开明细") {
        expanded = !expanded
    }.padding(vertical = Spacing.content), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.caption)) {
            Text("$title · ${rows.size} 次", color = look.inkColor, fontWeight = FontWeight.SemiBold)
            Text(dates, color = look.mutedColor, style = MaterialTheme.typography.bodySmall)
        }
        Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = look.accent)
    }
    if (expanded) {
        val lastPage = sorted.lastIndex / pageSize
        val current = page.coerceAtMost(lastPage)
        HorizontalDivider(color = look.inkColor.copy(alpha = .1f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            LauncherTextButton(edit, enabled = enabled) { Text("编辑整组") }
            LauncherTextButton({ confirm = true }, enabled = enabled) { Text("撤销整组") }
        }
        sorted.drop(current * pageSize).take(pageSize).forEach { change ->
            HorizontalDivider(color = look.inkColor.copy(alpha = .1f))
            HistoryRow(change, enabled) { undo(listOf(change)) }
        }
        if (lastPage > 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            LauncherTextButton({ page = current - 1 }, enabled = current > 0) { Text("上一页") }
            Text("${current + 1} / ${lastPage + 1}", color = look.mutedColor)
            LauncherTextButton({ page = current + 1 }, enabled = current < lastPage) { Text("下一页") }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        containerColor = look.dialogSurface,
        title = { Text("撤销整组课程？", color = look.inkColor) },
        text = { Text("将从本机移除「$title」共 ${rows.size} 次安排（$dates），包括单独修改过的课次。学校课表不受影响。",
            color = look.mutedColor) },
        confirmButton = {
            LauncherTextButton({ confirm = false; undo(rows) }, enabled = enabled) {
                Text("确认撤销", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { LauncherTextButton({ confirm = false }) { Text("取消") } }
    )
}

@Composable
private fun EditSeries(
    rows: List<CourseChange>, changes: List<CourseChange>, enabled: Boolean, error: String?,
    dismiss: () -> Unit, save: (List<CourseChange>) -> Unit
) {
    val look = LocalLook.current
    val id = requireNotNull(rows.first().seriesId)
    val targets = remember(rows) { seriesForRevision(rows, id) }
    val first = targets.first().lesson
    val skipped = rows.size - targets.size
    var title by rememberSaveable(id) { mutableStateOf(first.title) }
    var room by rememberSaveable(id) { mutableStateOf(first.room) }
    val next = remember(changes, id, title, room) { reviseSeries(changes, id, title, room) }
    val shape = RoundedCornerShape(16.dp)
    val colors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = look.milk, unfocusedContainerColor = look.panel,
        unfocusedBorderColor = look.accent.copy(alpha = .18f)
    )
    AlertDialog(
        onDismissRequest = dismiss, containerColor = look.dialogSurface,
        title = { Text("编辑整组课程", color = look.inkColor) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.related)) {
                Text("将更新本机 ${targets.size} 次安排，日期和节次不变。", color = look.mutedColor)
                if (skipped > 0) {
                    Text("跳过已单独改过课名或地点的 $skipped 次安排。", color = look.mutedColor)
                }
                OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), singleLine = true,
                    enabled = enabled, label = { Text("课程名称") }, isError = title.isBlank(),
                    shape = shape, colors = colors)
                OutlinedTextField(room, { room = it }, Modifier.fillMaxWidth(), singleLine = true,
                    enabled = enabled, label = { Text("地点") }, placeholder = { Text("选填") },
                    shape = shape, colors = colors)
                if (next == null) Text("修改后与已有课程完全重复，请调整课名或地点。",
                    color = MaterialTheme.colorScheme.error)
                else error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            LauncherTextButton({ next?.let(save) }, enabled = enabled && next != null && next != changes) {
                Text(if (enabled) "确认保存" else "正在保存…")
            }
        },
        dismissButton = { LauncherTextButton(dismiss, enabled = enabled) { Text("取消") } }
    )
}
