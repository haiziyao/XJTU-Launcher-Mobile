package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.LauncherCard
import cn.xjtu.launcher.design.components.LauncherIconButton
import cn.xjtu.launcher.design.components.LauncherTextButton
import java.util.Locale
import java.util.UUID

@Composable
internal fun GradesSummaryCard(
    baseline: GradeStats,
    active: GradeStats,
    simulating: Boolean,
    excludedCount: Int,
    simulatedCourses: List<SimulatedCourse>,
    onToggleSimulate: () -> Unit,
    onAddSimulated: () -> Unit,
    onRemoveSimulated: (String) -> Unit,
    onResetSimulation: () -> Unit
) {
    val look = LocalLook.current
    val dark = look.dark
    val deltaText = if (simulating) formatGpaDelta(baseline.gpa, active.gpa) else null
    val deltaPositive = deltaText?.startsWith("+") == true

    LauncherCard {
        Column(
            Modifier
                .fillMaxWidth()
                .skinPanel(strong = true)
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (simulating) "GPA 模拟试算中" else "学业绩点概览",
                    color = if (simulating) look.accent else profileMuted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(if (simulating) look.accent else look.accent.copy(alpha = 0.14f))
                        .clickable(onClick = onToggleSimulate)
                        .padding(horizontal = 11.dp, vertical = 5.dp)
                ) {
                    Text(
                        if (simulating) "退出模拟" else "模拟计算器",
                        color = if (simulating) look.onAccent else look.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text("平均绩点 (GPA)", color = profileMuted, fontSize = 12.sp)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            active.gpa?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                            color = look.accent,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 25.sp
                        )
                        if (deltaText != null) {
                            val pillBg = when {
                                deltaPositive && dark -> Color(0xFF163D2C)
                                deltaPositive -> Color(0xFFE5F6ED)
                                dark -> Color(0xFF471E24)
                                else -> Color(0xFFFFE9EC)
                            }
                            val pillInk = when {
                                deltaPositive && dark -> Color(0xFF65E3BD)
                                deltaPositive -> Color(0xFF1B8A5A)
                                dark -> Color(0xFFFF8F9C)
                                else -> Color(0xFFC93342)
                            }
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(pillBg)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(deltaText, color = pillInk, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("加权均分", color = profileMuted, fontSize = 12.sp)
                    Text(
                        active.mean?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
                        color = profileInk,
                        fontWeight = FontWeight.Bold,
                        fontSize = 19.sp
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("已修学分", color = profileMuted, fontSize = 12.sp)
                    Text(
                        String.format(Locale.US, "%.1f", active.earnedCredits),
                        color = profileInk,
                        fontWeight = FontWeight.Bold,
                        fontSize = 19.sp
                    )
                }
            }

            if (simulating) {
                HorizontalDivider(color = profileMuted.copy(alpha = 0.14f))
                Text(
                    "点击下方课程勾选/排除，或临时添加预测课程查看 GPA 变化（仅本地试算）",
                    color = profileMuted,
                    fontSize = 12.sp
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(look.accent)
                            .clickable(onClick = onAddSimulated)
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.Add, null, tint = look.onAccent, modifier = Modifier.size(16.dp))
                            Text("添加预测课程", color = look.onAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (excludedCount > 0 || simulatedCourses.isNotEmpty()) {
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .border(1.dp, profileMuted.copy(alpha = 0.3f), CircleShape)
                                .clickable(onClick = onResetSimulation)
                                .padding(horizontal = 11.dp, vertical = 7.dp)
                        ) {
                            Text("重置试算", color = profileInk, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                if (simulatedCourses.isNotEmpty()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(look.mist.copy(alpha = 0.55f))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        simulatedCourses.forEach { sim ->
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(look.accent.copy(alpha = 0.16f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text("模拟", color = look.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                                Text(
                                    "${sim.name} · ${sim.credits}学分 · 绩点 ${String.format(Locale.US, "%.1f", sim.gpa)}",
                                    modifier = Modifier.weight(1f),
                                    fontSize = 12.sp,
                                    color = profileInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                LauncherIconButton({ onRemoveSimulated(sim.id) }, Modifier.size(28.dp)) {
                                    Icon(Icons.Rounded.Close, "移除模拟课程", tint = profileMuted, modifier = Modifier.size(16.dp))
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
internal fun AddSimulatedCourseDialog(
    defaultIndex: Int,
    onAdd: (SimulatedCourse) -> Unit,
    onDismiss: () -> Unit
) {
    val look = LocalLook.current
    var name by remember { mutableStateOf("") }
    var creditsText by remember { mutableStateOf("3.0") }
    var scoreText by remember { mutableStateOf("90") }
    var gpaText by remember { mutableStateOf("4.0") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = look.dialogSurface,
        titleContentColor = profileInk,
        textContentColor = profileInk,
        title = { Text("添加模拟预测课程", style = look.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("课程名称（可选）") },
                    placeholder = { Text("模拟课程 $defaultIndex") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = creditsText,
                        onValueChange = { creditsText = it; error = null },
                        label = { Text("学分") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = scoreText,
                        onValueChange = { raw ->
                            scoreText = raw
                            error = null
                            raw.toDoubleOrNull()?.takeIf { it in 0.0..100.0 }?.let { s ->
                                gpaText = String.format(Locale.US, "%.1f", scoreToXjtuGpa(s))
                            }
                        },
                        label = { Text("预估百分制") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = gpaText,
                    onValueChange = { gpaText = it; error = null },
                    label = { Text("对应绩点（自动按交大 4.3 制换算，可手改）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        },
        dismissButton = { LauncherTextButton(onDismiss) { Text("取消") } },
        confirmButton = {
            LauncherTextButton({
                val credits = creditsText.trim().toDoubleOrNull()?.takeIf { it > 0.0 && it <= 30.0 }
                val gpa = gpaText.trim().toDoubleOrNull()?.takeIf { it in 0.0..5.0 }
                val score = scoreText.trim().toDoubleOrNull()?.takeIf { it in 0.0..100.0 }
                if (credits == null || gpa == null) {
                    error = "请输入有效的学分（>0）和绩点（0–5）"
                } else {
                    onAdd(
                        SimulatedCourse(
                            id = UUID.randomUUID().toString(),
                            name = name.trim().ifBlank { "模拟课程 $defaultIndex" },
                            credits = credits,
                            score = score,
                            gpa = gpa
                        )
                    )
                }
            }) { Text("加入试算") }
        }
    )
}
