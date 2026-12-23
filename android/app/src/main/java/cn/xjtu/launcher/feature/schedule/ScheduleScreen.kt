package cn.xjtu.launcher.feature.schedule
import androidx.compose.foundation.background

import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.design.skinPill
import cn.xjtu.launcher.design.skinPanel
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.data.CourseEdits
import cn.xjtu.launcher.data.revise
import cn.xjtu.launcher.design.components.LauncherIconButton
import cn.xjtu.launcher.design.components.LauncherSheet
import cn.xjtu.launcher.design.components.LauncherTextButton
import cn.xjtu.launcher.design.weekInk
import cn.xjtu.launcher.design.weekMuted
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch

internal const val weekDays = "一二三四五六日"
// Fixed Monday origin keeps pager indices stable across semester changes and restoration.
private val origin = LocalDate.ofEpochDay(-3)
private const val center = 500_000
private fun pageOf(day: LocalDate) = center + Math.floorDiv(ChronoUnit.DAYS.between(origin, day), 7L).toInt()
private fun mondayOf(index: Int) = origin.plusWeeks((index - center).toLong())
internal fun LocalDate.shortDate() = "${monthValue}月${dayOfMonth}日"

@Composable
fun Week(
    date: LocalDate, select: (LocalDate) -> Unit, courses: List<Course>,
    wallpaper: Boolean = true,
    today: LocalDate = LocalDate.now(ZoneId.of("Asia/Shanghai")),
    termStart: LocalDate? = null,
    status: String? = null,
    refresh: (() -> Unit)? = null,
    edits: CourseEdits,
    openDay: (LocalDate) -> Unit = select
) {
    val page = pageOf(date)
    val pager = rememberPagerState(initialPage = page) { center * 2 + 1 }
    fun label(target: Int): String {
        if (termStart != null && target >= pageOf(termStart)) {
            return "第 ${target - pageOf(termStart) + 1} 周"
        }
        return when (target - pageOf(today)) {
            0 -> "本周"
            1 -> "下周"
            -1 -> "上周"
            else -> mondayOf(target).let { "${it.monthValue}/${it.dayOfMonth}" }
        }
    }
    val grouped = remember(courses) {
        courses.filter { it.start in 1..it.end && it.end <= 16 }.groupBy { pageOf(it.date) }
    }
    var wide by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var course by remember(edits) { mutableStateOf<Course?>(null) }
    var conflicts by remember(edits) { mutableStateOf(emptyList<Course>()) }
    var slot by remember(edits) { mutableStateOf<Pair<LocalDate, Int>?>(null) }
    var editing by remember(edits) { mutableStateOf(false) }
    var history by remember(edits) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val current = pager.currentPage
    val monday = mondayOf(current)
    val weekends = grouped[current].orEmpty().any { it.date.dayOfWeek.value > 5 }
    val waveColor = if (wallpaper) LocalLook.current.foreground else LocalLook.current.accent
    val foreground = if (wallpaper) LocalLook.current.foreground else weekInk

    LaunchedEffect(page) {
        if (page != pager.settledPage) pager.scrollToPage(page)
    }
    LaunchedEffect(pager.settledPage) {
        if (pager.settledPage != page) {
            select(date.plusWeeks((pager.settledPage - pageOf(date)).toLong()))
        }
    }
    fun go(target: Int) {
        picking = false
        scope.launch {
            if (kotlin.math.abs(current - target) > 1) pager.scrollToPage(target)
            else pager.animateScrollToPage(target)
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("课表", color = foreground, style = LocalLook.current.title)
                Text("${monday.year}年${monday.shortDate()} – ${monday.plusDays(6).shortDate()}",
                    color = foreground, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
            Row(Modifier.background(Color.White.copy(.54f), CircleShape), verticalAlignment = Alignment.CenterVertically) {
                LauncherIconButton({ go(current - 1) }, enabled = current > 0) {
                    Icon(Icons.Default.ChevronLeft, "上一周", modifier = Modifier.size(17.dp), tint = if (current == 0) weekMuted.copy(.3f) else weekInk)
                }
                Row(Modifier.clip(RoundedCornerShape(14.dp)).clickable { picking = true }.height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label(current), color = weekInk, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Icon(Icons.Default.ExpandMore, "选择周", Modifier.size(18.dp), tint = weekInk)
                }
                LauncherIconButton({ go(current + 1) }, enabled = current < pager.pageCount - 1) {
                    Icon(Icons.Default.ChevronRight, "下一周", modifier = Modifier.size(17.dp), tint = if (current == pager.pageCount - 1) weekMuted.copy(.3f) else weekInk)
                }
            }
        }
        edits.error?.let { Text(it, color = foreground) }
        if (status != null) {
            Text(status, Modifier.padding(horizontal = 8.dp, vertical = 6.dp), color = foreground, fontSize = 14.sp)
        }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(23.dp))
            .skinPanel(RoundedCornerShape(23.dp))) { index ->
            ScheduleGrid(mondayOf(index), date, grouped[index].orEmpty(), wide, openDay,
                add = if (!edits.ready) null else { day, period ->
                    slot = day to period
                    editing = true
                }) {
                if (it.size == 1) course = it.first() else conflicts = it
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (refresh != null) {
                LauncherIconButton(onClick = refresh, waveColor = waveColor) {
                    Icon(Icons.Default.Refresh, "刷新课表", tint = foreground)
                }
            }
            LauncherIconButton({ editing = true }, enabled = edits.ready, waveColor = waveColor) {
                Icon(Icons.Default.Add, "添加课程", tint = foreground)
            }
            if (edits.changes.isNotEmpty()) {
                LauncherIconButton({ history = true }, waveColor = waveColor) {
                    Icon(Icons.Default.History, "本地修改", tint = foreground)
                }
            }
            Spacer(Modifier.weight(1f))
            LauncherTextButton({ wide = !wide }, enabled = wide || !weekends, waveColor = waveColor) {
                Text(when {
                    wide -> "自动显示周末"
                    weekends -> "周末有课 · 已展开"
                    else -> "显示周末"
                }, color = foreground, fontSize = 13.sp)
            }
        }
    }
    if (picking) {
        LauncherSheet("选择周", { picking = false }) { dismiss ->
            val first = (current - 9).coerceIn(0, pager.pageCount - 20)
            repeat(5) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    repeat(4) { col ->
                        val target = first + row * 4 + col
                        Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp))
                            .skinPill(RoundedCornerShape(14.dp), active = current == target).clickable { go(target) },
                            contentAlignment = Alignment.Center) {
                            Text(label(target), color = if (current == target) Color.White else weekInk, fontSize = 14.sp)
                        }
                    }
                }
            }
            SheetAction("回到本周") { dismiss(); select(today) }
        }
    }
    if (conflicts.isNotEmpty()) {
        LauncherSheet("课程冲突", { conflicts = emptyList() }) {
            conflicts.forEach { item ->
                ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text(item.title) },
                    supportingContent = { Text("第 ${item.start}–${item.end} 节　${item.room}") },
                    modifier = Modifier.skinPanel(RoundedCornerShape(14.dp)).clickable { conflicts = emptyList(); course = item })
            }
        }
    }
    if (history) {
        LauncherSheet("本地修改", { history = false }) {
            edits.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            edits.changes.forEach { change ->
                val item = requireNotNull(change.original ?: change.replacement)
                val label = when {
                    change.original == null -> "新增"
                    change.replacement == null -> "隐藏"
                    else -> "修改"
                }
                ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.skinPanel(RoundedCornerShape(14.dp)),
                    headlineContent = { Text("$label · ${item.title}") },
                    supportingContent = { Text("${item.date}　第 ${item.start}–${item.end} 节") },
                    trailingContent = {
                        LauncherTextButton({
                            scope.launch {
                                if (edits.save(edits.changes - change) && edits.changes.isEmpty()) history = false
                            }
                        }, enabled = !edits.saving) { Text("撤销") }
                    })
            }
        }
    }
    if (editing) {
        val old = course
        fun closeEditor() { editing = false; course = null; slot = null }
        LauncherSheet(if (old == null) "添加课程" else "编辑课程", { closeEditor() }) {
            CourseForm(old, slot?.first ?: date, slot?.second ?: 1, edits, courses) { updated ->
                scope.launch {
                    if (edits.save(revise(edits.changes, old, updated))) {
                        closeEditor()
                        if (updated != null) select(updated.date)
                    }
                }
            }
        }
    } else course?.let { item ->
        CourseDetail(item, edits, { course = null }, { editing = true })
    }
}
