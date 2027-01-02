package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.LauncherCard
import cn.xjtu.launcher.design.components.LauncherIconButton
import cn.xjtu.launcher.design.components.LauncherSheet
import cn.xjtu.launcher.guides.PauseGuides
import java.time.DayOfWeek
import java.time.LocalDate

private fun weekdayChinese(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
    DayOfWeek.MONDAY -> "周一"
    DayOfWeek.TUESDAY -> "周二"
    DayOfWeek.WEDNESDAY -> "周三"
    DayOfWeek.THURSDAY -> "周四"
    DayOfWeek.FRIDAY -> "周五"
    DayOfWeek.SATURDAY -> "周六"
    DayOfWeek.SUNDAY -> "周日"
}

@Composable
internal fun StudyPlanSheet(
    today: LocalDate,
    store: StudyPlanStore,
    data: CampusData,
    openHomework: () -> Unit,
    close: () -> Unit
) {
    PauseGuides()
    val look = LocalLook.current
    val dark = look.dark
    var draft by remember { mutableStateOf("") }
    var draftPriority by remember { mutableStateOf(false) }

    LaunchedEffect(data) {
        if (data.rows("homework").isEmpty()) {
            data.load("homework", interactive = false, force = false)
        }
    }

    val plans = store.todayItems(today)
    val doneCount = plans.count { it.done }
    val carryOvers = store.carryOverCandidates(today)
    val nowMs = campusNow()
    val homeworkRows = remember(data.rows("homework"), nowMs, today) {
        data.rows("homework")
            .filter { it.event.phase(nowMs, today) != EventPhase.Past }
            .agendaOrder(nowMs, today) { it.event }
            .take(3)
    }

    fun submitDraft() {
        if (store.add(draft, today, priority = draftPriority) != null) {
            draft = ""
            draftPriority = false
        }
    }

    val priorityTint = if (dark) Color(0xFFFF8F7D) else Color(0xFFC94A38)
    val priorityBg = if (dark) Color(0xFF42221D) else Color(0xFFFFEAE4)
    val priorityBorder = if (dark) Color(0xFF7A3D34) else Color(0xFFE89B8C)

    LauncherSheet("学习与计划", close) { dismiss ->
        Text(
            "${today.monthValue}月${today.dayOfMonth}日 ${weekdayChinese(today.dayOfWeek)} · 已完成 $doneCount/${plans.size}",
            color = profileMuted,
            fontSize = 13.sp
        )

        // Mobile-native Quick Add Input Bar (no desktop "回车" wording, explicit priority flag pill)
        Row(
            Modifier
                .fillMaxWidth()
                .skinPanel(RoundedCornerShape(24.dp), print = false)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("输入今日学习计划…", fontSize = 14.sp, color = profileMuted) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submitDraft() }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                )
            )
            Row(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (draftPriority) priorityBg else look.mist.copy(alpha = 0.65f))
                    .border(
                        1.dp,
                        if (draftPriority) priorityBorder else Color.Transparent,
                        RoundedCornerShape(12.dp)
                    )
                    .clickable { draftPriority = !draftPriority }
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    if (draftPriority) Icons.Rounded.Flag else Icons.Rounded.OutlinedFlag,
                    contentDescription = "切换优先置顶",
                    tint = if (draftPriority) priorityTint else profileMuted,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    "优先",
                    color = if (draftPriority) priorityTint else profileMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(if (draft.isNotBlank()) look.accent else look.accent.copy(alpha = 0.4f))
                    .clickable(enabled = draft.isNotBlank()) { submitDraft() }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text("添加", color = look.onAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Carry-over banner from previous days
        if (carryOvers.isNotEmpty()) {
            val previewTitle = carryOvers.first().text
            val bannerBg = if (dark) Color(0xFF362A16) else Color(0xFFFFF6E5)
            val bannerBorder = if (dark) Color(0xFF664F29) else Color(0xFFF3D9A4)
            val bannerInk = if (dark) Color(0xFFFFD58A) else Color(0xFF6E470B)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(bannerBg)
                    .border(1.dp, bannerBorder, RoundedCornerShape(16.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Schedule, null, tint = bannerInk, modifier = Modifier.size(18.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "近期有 ${carryOvers.size} 项未完成计划：「$previewTitle」",
                        color = bannerInk,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(if (dark) look.mist else Color.White)
                        .border(1.dp, bannerBorder, CircleShape)
                        .clickable { store.carryOverToToday(today) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text("顺延到今天", color = look.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "忽略未完成顺延",
                    tint = bannerInk.copy(alpha = 0.75f),
                    modifier = Modifier
                        .size(18.dp)
                        .clickable { store.dismissCarryOver(today) }
                )
            }
        }

        // Section 1: Today's custom plans
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("今日自定计划", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 15.sp, color = profileInk)
            if (plans.any { !it.done }) {
                Text("点小旗置顶优先", color = profileMuted, fontSize = 12.sp)
            }
        }
        LauncherCard {
            Column(Modifier.fillMaxWidth()) {
                if (plans.isEmpty()) {
                    Text(
                        "今天还没有计划，在上方输入小目标开始吧",
                        Modifier.padding(16.dp),
                        color = profileMuted,
                        fontSize = 13.sp
                    )
                } else {
                    plans.forEachIndexed { index, item ->
                        if (index > 0) {
                            HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = profileMuted.copy(alpha = 0.12f))
                        }
                        StudyPlanSheetRow(
                            item = item,
                            accent = look.accent,
                            priorityTint = priorityTint,
                            priorityBg = priorityBg,
                            priorityBorder = priorityBorder,
                            onToggleDone = { store.toggleDone(item.id) },
                            onTogglePriority = { store.togglePriority(item.id) },
                            onDelete = { store.delete(item.id) }
                        )
                    }
                }
            }
        }

        // Section 2: Synced LMS Homework
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "近期思源学堂待办（自动同步）",
                Modifier.weight(1f),
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = profileInk
            )
            Row(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        dismiss()
                        openHomework()
                    }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("查看全部", color = look.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Icon(Icons.Rounded.ChevronRight, null, tint = look.accent, modifier = Modifier.size(16.dp))
            }
        }

        LauncherCard {
            Column(Modifier.fillMaxWidth()) {
                if (homeworkRows.isEmpty()) {
                    Text(
                        "暂无待提交的思源学堂作业，可点「查看全部」刷新核对",
                        Modifier.padding(16.dp),
                        color = profileMuted,
                        fontSize = 13.sp
                    )
                } else {
                    homeworkRows.forEachIndexed { index, hw ->
                        if (index > 0) {
                            HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = profileMuted.copy(alpha = 0.12f))
                        }
                        val event = hw.event
                        val badgeText = event?.remaining(nowMs, today) ?: "待提交"
                        val urgent = event?.urgent(nowMs) == true
                        val urgentBg = if (dark) Color(0xFF471E24) else Color(0xFFFFE9EC)
                        val urgentInk = if (dark) Color(0xFFFF8F9C) else Color(0xFFC93342)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    dismiss()
                                    openHomework()
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (urgent) urgentBg else look.mist)
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    badgeText,
                                    color = if (urgent) urgentInk else look.accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    hw.title,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (hw.subtitle.isNotBlank()) {
                                    Text(
                                        hw.subtitle,
                                        color = profileMuted,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudyPlanSheetRow(
    item: StudyPlanItem,
    accent: Color,
    priorityTint: Color,
    priorityBg: Color,
    priorityBorder: Color,
    onToggleDone: () -> Unit,
    onTogglePriority: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onToggleDone() }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        PlanCheckbox(checked = item.done, accent = accent)
        Text(
            text = item.text,
            modifier = Modifier.weight(1f),
            color = if (item.done) profileMuted else profileInk,
            fontSize = 14.sp,
            fontWeight = if (item.done) FontWeight.Normal else FontWeight.Medium,
            textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (!item.done) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (item.priority) priorityBg else LocalLook.current.mist.copy(alpha = 0.45f))
                    .border(
                        width = 1.dp,
                        color = if (item.priority) priorityBorder else profileMuted.copy(alpha = 0.22f),
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable { onTogglePriority() }
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    if (item.priority) Icons.Rounded.Flag else Icons.Rounded.OutlinedFlag,
                    contentDescription = if (item.priority) "取消优先置顶" else "设为优先置顶",
                    tint = if (item.priority) priorityTint else profileMuted,
                    modifier = Modifier.size(13.dp)
                )
                if (item.priority) {
                    Text(
                        "优先",
                        color = priorityTint,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        LauncherIconButton(onDelete, Modifier.size(32.dp)) {
            Icon(
                Icons.Rounded.DeleteOutline,
                contentDescription = "删除计划",
                tint = profileMuted.copy(alpha = 0.75f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
internal fun PlanCheckbox(checked: Boolean, accent: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = modifier
            .size(20.dp)
            .clip(shape)
            .background(if (checked) accent else Color.Transparent)
            .border(1.5.dp, if (checked) accent else profileMuted.copy(alpha = 0.45f), shape),
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = null,
                tint = LocalLook.current.onAccent,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}
