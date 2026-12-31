package cn.xjtu.launcher.feature.schedule

import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.design.skinPanel

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.data.CourseEdits
import cn.xjtu.launcher.design.components.LauncherButton
import cn.xjtu.launcher.design.components.LauncherSheet
import cn.xjtu.launcher.design.components.LauncherTextButton
import cn.xjtu.launcher.design.weekInk
import cn.xjtu.launcher.design.weekMuted
import kotlinx.coroutines.launch

@Composable
internal fun CourseDetail(item: Course, edits: CourseEdits, close: () -> Unit, edit: () -> Unit) {
    LauncherSheet(item.title, close) { dismiss ->
        CourseInformation(item, edits, dismiss, edit)
    }
}

@Composable
internal fun CourseInformation(item: Course, edits: CourseEdits, dismiss: () -> Unit, edit: () -> Unit) {
    val scope = rememberCoroutineScope()
    val bells = cn.xjtu.launcher.data.rememberTeachingDay(item.date)
    Text("${item.date.shortDate()} 星期${weekDays[item.date.dayOfWeek.value - 1]}",
        color = weekMuted, fontSize = 14.sp)
    Column(Modifier.skinPanel(RoundedCornerShape(20.dp)).padding(horizontal = 16.dp)) {
        val start = bells?.startLabel(item.start)
        val info = listOfNotNull(
            start?.let { Triple(Icons.Default.Schedule, "开始", it) },
            Triple(Icons.AutoMirrored.Filled.MenuBook, "节次", "第 ${item.start} – ${item.end} 节"),
            Triple(Icons.Default.LocationOn, "地点", item.room.ifBlank { "待定" })
        )
        info.forEachIndexed { index, (icon, label, value) ->
            if (index > 0) HorizontalDivider(color = weekInk.copy(alpha = .09f))
            Row(Modifier.fillMaxWidth().heightIn(min = 55.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(18.dp), tint = LocalLook.current.accent)
                Text("  $label", color = weekInk)
                Text(value, Modifier.weight(1f), textAlign = TextAlign.End, color = weekInk, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    if (edits.ready) {
        SheetAction("编辑这次课", edit)
        val change = edits.changes.find { it.replacement == item }
        if (change?.original != null) {
            LauncherTextButton({
                scope.launch { if (edits.save(edits.changes - change)) dismiss() }
            }, enabled = !edits.saving) { Text("恢复教务安排") }
        }
    }
}

@Composable
internal fun SheetAction(title: String, click: () -> Unit) {
    LauncherButton(click, Modifier.fillMaxWidth().heightIn(min = 50.dp), shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = LocalLook.current.accentFill, contentColor = Color.White)) {
        Text(title, fontWeight = FontWeight.Bold)
    }
}
