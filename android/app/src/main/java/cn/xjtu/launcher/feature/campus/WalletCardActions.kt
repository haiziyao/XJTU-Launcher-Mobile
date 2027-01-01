package cn.xjtu.launcher.feature.campus

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.LauncherTextButton

internal enum class CardJumpAction {
    PAYMENT_QR,
    RECHARGE
}

internal const val CARD_PREFS_NAME = "campus_card_prefs"
internal const val KEY_LOW_BALANCE_CENTS = "low_balance_threshold_cents"

internal fun readCardLowBalanceThresholdCents(context: Context): Long =
    context.getSharedPreferences(CARD_PREFS_NAME, Context.MODE_PRIVATE)
        .getLong(KEY_LOW_BALANCE_CENTS, 2000L)

internal fun SpendingCategory.color(dark: Boolean = false): Color = when (this) {
    SpendingCategory.DINING -> if (dark) Color(0xFF63A7F5) else Color(0xFF1E5A96)
    SpendingCategory.MARKET_DRINK -> if (dark) Color(0xFF4CD6CE) else Color(0xFF1BA39C)
    SpendingCategory.BATH_WATER -> if (dark) Color(0xFFFFB84D) else Color(0xFFE69A28)
    SpendingCategory.UTILITY_NET -> if (dark) Color(0xFFA99FF5) else Color(0xFF6C63AC)
    SpendingCategory.OTHER -> if (dark) Color(0xFF9FB0C7) else Color(0xFF7E8FA6)
}

internal fun SpendingCategory.chipBg(dark: Boolean = false): Color = when (this) {
    SpendingCategory.DINING -> if (dark) Color(0xFF1A2D42) else Color(0xFFE7EFF8)
    SpendingCategory.MARKET_DRINK -> if (dark) Color(0xFF163635) else Color(0xFFE4F6F4)
    SpendingCategory.BATH_WATER -> if (dark) Color(0xFF3B2C14) else Color(0xFFFFF3DF)
    SpendingCategory.UTILITY_NET -> if (dark) Color(0xFF2B2645) else Color(0xFFEEEBFA)
    SpendingCategory.OTHER -> if (dark) Color(0xFF252D38) else Color(0xFFEDF1F5)
}

@Composable
internal fun WalletCategoryBreakdownCard(
    shares: List<CategoryShare>,
    activeCategoryLabel: String?,
    onSelectCategory: (CategoryShare?) -> Unit
) {
    if (shares.isEmpty()) return
    val look = LocalLook.current
    val dark = look.dark
    Column(
        Modifier
            .fillMaxWidth()
            .skinPanel(strong = true)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "消费分类占比",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = profileInk,
                modifier = Modifier.weight(1f)
            )
            Text("点分类可筛流水", color = profileMuted, fontSize = 11.sp)
        }

        Row(
            Modifier
                .fillMaxWidth()
                .height(12.dp)
                .clip(CircleShape)
                .background(look.mist),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            shares.forEach { share ->
                val active = activeCategoryLabel == null || activeCategoryLabel == share.category.label
                Box(
                    Modifier
                        .weight(share.spentCents.toFloat().coerceAtLeast(1f))
                        .fillMaxHeight()
                        .background(share.category.color(dark).copy(alpha = if (active) 1f else 0.28f))
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            shares.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { share ->
                        val active = activeCategoryLabel == share.category.label
                        Row(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(11.dp))
                                .background(share.category.chipBg(dark))
                                .then(
                                    if (active) Modifier.border(
                                        1.5.dp,
                                        share.category.color(dark),
                                        RoundedCornerShape(11.dp)
                                    ) else Modifier
                                )
                                .clickable { onSelectCategory(if (active) null else share) }
                                .padding(horizontal = 9.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(share.category.color(dark))
                            )
                            Text(
                                share.category.label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = profileInk,
                                maxLines = 1
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                "${formatYuan(share.spentCents)} (${share.percent}%)",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = profileInk.copy(alpha = 0.86f),
                                maxLines = 1
                            )
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WalletSettingsDialog(
    currentThresholdCents: Long,
    onSave: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val look = LocalLook.current
    var selectedThreshold by remember { mutableLongStateOf(currentThresholdCents) }
    val thresholds = listOf(
        1000L to "¥10",
        2000L to "¥20",
        3000L to "¥30",
        5000L to "¥50",
        0L to "关闭"
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = look.dialogSurface,
        titleContentColor = profileInk,
        textContentColor = profileInk,
        title = { Text("校园卡低余额提醒", style = look.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("低余额提醒阈值", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    thresholds.forEach { (cents, label) ->
                        val active = selectedThreshold == cents
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(if (active) look.accent else look.accent.copy(alpha = 0.10f))
                                .clickable { selectedThreshold = cents }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                label,
                                color = if (active) look.onAccent else profileMuted,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }
        },
        dismissButton = { LauncherTextButton(onDismiss) { Text("取消") } },
        confirmButton = { LauncherTextButton({ onSave(selectedThreshold) }) { Text("保存") } }
    )
}
