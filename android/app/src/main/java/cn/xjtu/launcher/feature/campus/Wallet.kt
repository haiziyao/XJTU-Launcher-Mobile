package cn.xjtu.launcher.feature.campus

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import cn.xjtu.launcher.diagnostics.Fault
import cn.xjtu.launcher.feature.schedule.CourseDatePicker
import cn.xjtu.launcher.guides.guideTarget
import org.json.JSONObject
import java.math.BigDecimal
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private enum class WalletPeriod(val title: String) {
    Today("今日"), Week("近7天"), Month("本月"), Last("上月"), Custom("自选");

    fun dates(today: LocalDate, from: LocalDate, to: LocalDate): Pair<LocalDate, LocalDate> {
        val first = today.withDayOfMonth(1)
        return when (this) {
            Today -> today to today
            Week -> today.minusDays(6) to today
            Month -> first to today
            Last -> first.minusMonths(1) to first.minusDays(1)
            Custom -> Pair(from, to)
        }
    }
}

private enum class Breakdown(val title: String) { Ledger("流水"), Type("按类型"), Day("按天") }

private fun walletFault(error: String?): Fault? = when (error) {
    "Parse" -> Fault.CampusParse
    "Network", "Unavailable", "Http", "Unexpected", "Stale" -> Fault.Campus
    else -> null
}

private fun BigDecimal.yuan() = (if (signum() < 0) "−¥" else "¥") + abs().setScale(2).toPlainString()

internal data class WalletTotals(
    val spent: BigDecimal, val received: BigDecimal,
    val payments: Int, val credits: Int, val uncertain: Int
)

// Totals use signed cents. Never infer direction from a merchant name, kind or formatted amount.
internal fun walletTotals(rows: List<ToolRow>): WalletTotals {
    var spent = BigDecimal.ZERO
    var received = BigDecimal.ZERO
    var payments = 0
    var credits = 0
    var uncertain = 0
    for (row in rows) {
        val item = row.transaction
        when {
            item?.date == null || item.unknown -> uncertain++
            item.cents < 0 -> {
                spent -= BigDecimal.valueOf(item.cents, 2)
                payments++
            }
            item.income && item.cents > 0 -> {
                received += BigDecimal.valueOf(item.cents, 2)
                credits++
            }
            item.cents > 0 -> uncertain++
        }
    }
    return WalletTotals(spent, received, payments, credits, uncertain)
}

@Composable
internal fun WalletHistoryPage(
    data: CampusData, ink: Color, back: () -> Unit, open: ((String, JSONObject) -> Unit)? = null
) {
    var reload by remember { mutableIntStateOf(0) }
    val look = LocalLook.current
    Column(Modifier.fillMaxSize().padding(Spacing.page, 10.dp), verticalArrangement = Arrangement.spacedBy(Spacing.related)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
            LauncherIconButton(back, Modifier.skinPill()) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = profileInk)
            }
            Text("历史消费流水", Modifier.weight(1f), color = ink, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            LauncherIconButton({ reload++ }, Modifier.skinPill()) {
                Icon(Icons.Rounded.Refresh, "刷新", tint = look.accent)
            }
            if (open != null) LauncherIconButton({ open("coupons", JSONObject()) }, Modifier.skinPill()) {
                Icon(Icons.Rounded.LocalActivity, "加餐券", tint = profileInk)
            }
        }
        Wallet(data.tools, reload, ink, historyPage = true)
    }
}

@Composable
internal fun Wallet(
    tools: CampusTools,
    reload: Int,
    ink: Color,
    historyPage: Boolean = false,
    initialCategory: SpendingCategory? = null
) {
    val today = campusNow().campusTime().toLocalDate()
    var period by rememberSaveable { mutableStateOf(if (historyPage) WalletPeriod.Week else WalletPeriod.Month) }
    var from by rememberSaveable { mutableLongStateOf(today.withDayOfMonth(1).toEpochDay()) }
    var to by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    var picking by remember { mutableStateOf(false) }

    val (start, end) = period.dates(today, LocalDate.ofEpochDay(from), LocalDate.ofEpochDay(to))
    key(tools, today, start, end) {
        var history by remember { mutableStateOf<WalletHistory?>(null) }
        var loading by remember { mutableStateOf(true) }
        var previous by remember { mutableIntStateOf(reload) }
        var retry by remember { mutableIntStateOf(0) }
        LaunchedEffect(reload, retry) {
            loading = true
            val force = previous != reload || retry > 0
            previous = reload
            val result = tools.walletHistory(start, end, force) { history = it }
            history = result
            loading = false
            walletFault(result.error)?.report()
        }
        val summary: @Composable () -> Unit = {
            WalletSummary(
                data = history,
                loading = loading,
                from = start,
                to = end,
                period = period,
                historyPage = historyPage,
                choose = { if (it == WalletPeriod.Custom) picking = true else period = it },
                retry = { retry++ }
            )
        }
        if (landscape) SplitPanes(left = .44f, first = {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { summary() }
        }, second = { WalletRows(history, loading, today, ink, null, initialCategory) })
        else WalletRows(history, loading, today, ink, summary, initialCategory)
    }
    if (picking) WalletDates(start, end, today, { picking = false }) { a, b ->
        from = a.toEpochDay()
        to = b.toEpochDay()
        period = WalletPeriod.Custom
        picking = false
    }
}

@Composable
private fun WalletDates(
    initial: LocalDate, last: LocalDate, today: LocalDate, close: () -> Unit,
    choose: (LocalDate, LocalDate) -> Unit
) {
    var start by remember { mutableStateOf(initial) }
    var end by remember { mutableStateOf(last) }
    var field by remember { mutableStateOf<Int?>(null) }
    LauncherSheet("自选日期", close) {
        listOf("开始日期" to start, "结束日期" to end).forEachIndexed { index, (title, date) ->
            Row(Modifier.fillMaxWidth().skinPanel(cellShape).clickable { field = index }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), color = profileInk)
                Text(date.toString(), color = LocalLook.current.accent)
                Icon(Icons.Rounded.CalendarMonth, null, Modifier.padding(start = 8.dp).size(18.dp),
                    tint = LocalLook.current.accent)
            }
        }
        val warning = when {
            start > end -> "结束日期不能早于开始日期"
            end > today -> "只能查看今天及以前的流水"
            ChronoUnit.DAYS.between(start, end) >= 366 -> "每次最多查看 366 天"
            else -> null
        }
        Text(warning ?: "包含起止两天，最多可选 366 天。",
            color = if (warning != null) MaterialTheme.colorScheme.error else profileMuted, fontSize = 13.sp)
        LauncherButton({ choose(start, end) }, Modifier.fillMaxWidth(), enabled = warning == null) { Text("查看账单") }
    }
    field?.let { index ->
        CourseDatePicker(if (index == 0) start else end, { field = null }) {
            if (index == 0) start = it else end = it
            field = null
        }
    }
}

@Composable
private fun <T> Options(options: List<T>, current: T, label: (T) -> String, select: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
        for (value in options) {
            val chosen = value == current
            Box(Modifier.weight(1f).heightIn(min = 44.dp)
                .selectable(chosen, role = Role.RadioButton) { select(value) }, contentAlignment = Alignment.Center) {
                val pill = if (chosen) Modifier.skinPill(active = true) else Modifier
                Text(label(value), pill.fillMaxWidth().padding(vertical = 7.dp), textAlign = TextAlign.Center,
                    color = if (chosen) LocalLook.current.onAccent else profileInk,
                    fontSize = 13.sp, lineHeight = 17.sp, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}

private val incomeColor: Color @Composable get() = if (LocalLook.current.dark) Color(0xff65e3bd) else Color(0xff087153)
private val caution: Color @Composable get() = if (LocalLook.current.dark) Color(0xffffc16f) else Color(0xffa34a08)

private val WalletHistory.ledgerReady: Boolean
    get() = complete && (error == null || balanceOnlyError)

@Composable
private fun WalletSummary(
    data: WalletHistory?, loading: Boolean, from: LocalDate, to: LocalDate,
    period: WalletPeriod, historyPage: Boolean,
    choose: (WalletPeriod) -> Unit, retry: () -> Unit
) {
    val context = LocalContext.current
    val look = LocalLook.current
    val dark = look.dark
    val prefs = remember(context) { context.getSharedPreferences(CARD_PREFS_NAME, Context.MODE_PRIVATE) }
    var thresholdCents by remember { mutableLongStateOf(prefs.getLong(KEY_LOW_BALANCE_CENTS, 2000L)) }
    var showSettings by remember { mutableStateOf(false) }
    var webAction by remember { mutableStateOf<CardJumpAction?>(null) }

    val rows = data?.rows.orEmpty()
    val totals = remember(rows) { walletTotals(rows) }
    val days = (ChronoUnit.DAYS.between(from, to) + 1).coerceAtLeast(1)
    val complete = data?.ledgerReady == true && !loading && totals.uncertain == 0
    val available = complete || rows.size > totals.uncertain
    val amount = data?.balanceCents
    val isLowBalance = thresholdCents > 0L && amount != null && amount < thresholdCents

    Column(Modifier.fillMaxWidth().skinPanel(strong = true).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.CreditCard, null, tint = look.accent, modifier = Modifier.size(18.dp))
            Text(" 校园卡余额", Modifier.weight(1f), fontSize = 13.sp, color = profileMuted)
            val badgeLabel = when {
                thresholdCents <= 0L -> "提醒已关"
                isLowBalance -> "低于 ${formatYuan(thresholdCents)} · 建议充值"
                else -> "低于 ${formatYuan(thresholdCents)} 提醒"
            }
            val warnBg = when {
                isLowBalance && dark -> Color(0xFF471E1A)
                isLowBalance -> Color(0xFFFFE5DC)
                dark -> Color(0xFF362B16)
                else -> Color(0xFFFFF4DC)
            }
            val warnInk = when {
                isLowBalance && dark -> Color(0xFFFF9A8A)
                isLowBalance -> Color(0xFFB93824)
                dark -> Color(0xFFFFD485)
                else -> Color(0xFF8C5B12)
            }
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(warnBg)
                    .clickable { showSettings = true }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(badgeLabel, color = warnInk, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Icon(Icons.Rounded.Settings, "校园卡提醒设置", tint = warnInk, modifier = Modifier.size(13.dp))
            }
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(amount?.let { BigDecimal.valueOf(it, 2).yuan() } ?: if (loading) "—" else "暂不可用",
                color = if (isLowBalance) warnColor(dark) else profileInk,
                fontSize = if (amount == null) 20.sp else 30.sp,
                lineHeight = 36.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            data?.asOf?.let { Text("更新于 " + syncLabel(it), fontSize = 11.sp, color = profileMuted) }
        }
        if (!historyPage) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(look.accent)
                        .clickable { webAction = CardJumpAction.PAYMENT_QR }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Icon(Icons.Rounded.QrCode2, null, tint = look.onAccent, modifier = Modifier.size(17.dp))
                        Text("打开付款码", color = look.onAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
                Box(
                    Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .border(1.2.dp, look.accent.copy(alpha = 0.45f), CircleShape)
                        .clickable { webAction = CardJumpAction.RECHARGE }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Icon(Icons.Rounded.AddCard, null, tint = look.accent, modifier = Modifier.size(17.dp))
                        Text("一卡通充值", color = look.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
        }
        HorizontalDivider(color = profileMuted.copy(alpha = .16f))
        Options(WalletPeriod.entries, period, { it.title }, choose)
        val dateGuide = if (historyPage) "campus.operation.transactions.1" else "life.wallet.1"
        Row(Modifier.fillMaxWidth().guideTarget(dateGuide).clickable { choose(WalletPeriod.Custom) }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.DateRange, "自选账单日期", Modifier.size(16.dp), tint = LocalLook.current.accent)
            Text(if (from == to) from.toString() else "$from 至 $to", color = profileMuted,
                fontSize = 12.sp, modifier = Modifier.weight(1f))
            if (complete || rows.isNotEmpty()) {
                Text(if (complete) "共 ${rows.size} 笔" else "已获取 ${rows.size} 笔",
                    color = profileInk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = LocalLook.current.accent,
            trackColor = LocalLook.current.mist)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            fun label(kind: String, count: Int) = when {
                !available -> kind
                complete -> "总$kind · $count 笔"
                else -> "已知$kind · $count 笔"
            }
            Column(Modifier.weight(1f)) {
                Text(label("支出", totals.payments), color = profileMuted, fontSize = 12.sp)
                Text(if (available) totals.spent.yuan() else "—", color = profileInk, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            Column(Modifier.weight(1f)) {
                Text(label("收入", totals.credits), color = profileMuted, fontSize = 12.sp)
                Text(if (available) totals.received.yuan() else "—", color = incomeColor, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            if (available && days > 1L) {
                val dailyAvg = totals.spent.divide(BigDecimal.valueOf(days), 2, java.math.RoundingMode.HALF_UP)
                Column(horizontalAlignment = Alignment.End) {
                    Text("日均支出", color = profileMuted, fontSize = 12.sp)
                    Text("¥" + dailyAvg.toPlainString(), color = profileInk, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                }
            }
        }
        if (data != null && !data.complete) {
            Text("已核实 ${data.covered.size}/$days 天，其余日期的流水可能不完整。", color = caution, fontSize = 12.sp)
        }
        if (totals.uncertain > 0) {
            Text("${totals.uncertain} 笔日期或收支方向待核实，未计入金额。", color = caution, fontSize = 12.sp)
        }
        if (data?.error != null && !loading) {
            val reason = when (data.error) {
                "PartialWallet" -> if (data.balanceOnlyError) "余额暂不可用，流水已更新。" else "部分校园卡数据暂不可用。"
                else -> {
                    val message = walletFault(data.error)?.message() ?: messageFor(data.error)
                    if (data.balanceOnlyError) "余额暂不可用，流水仍可查看。$message" else message
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(reason + if (!data.balanceOnlyError && (rows.isNotEmpty() || data.complete)) " 当前显示上次获取的记录。" else "",
                    Modifier.weight(1f), color = caution, fontSize = 12.sp)
                LauncherTextButton(retry) { Text("重试") }
            }
        }
    }
    if (showSettings) {
        WalletSettingsDialog(
            currentThresholdCents = thresholdCents,
            onSave = { newThreshold ->
                thresholdCents = newThreshold
                prefs.edit()
                    .putLong(KEY_LOW_BALANCE_CENTS, newThreshold)
                    .apply()
                showSettings = false
            },
            onDismiss = { showSettings = false }
        )
    }
    webAction?.let { action ->
        CampusWebPortalDialog(
            target = InAppWebTarget(
                title = if (action == CardJumpAction.PAYMENT_QR) "交大一卡通 · 付款码" else "交大一卡通 · 充值",
                subtitle = "应用内登录一次，之后自动保持会话",
                url = NCARD_SSO_H5_URL
            ),
            onDismiss = { webAction = null }
        )
    }
}

private fun warnColor(dark: Boolean) = if (dark) Color(0xFFFF8F80) else Color(0xFFC93342)

@Composable
private fun WalletRows(
    data: WalletHistory?,
    loading: Boolean,
    today: LocalDate,
    ink: Color,
    summary: (@Composable () -> Unit)?,
    initialCategory: SpendingCategory? = null
) {
    val all = data?.rows.orEmpty()
    val categoryShares = remember(all) { computeCategoryShares(all) }
    var mode by rememberSaveable { mutableStateOf(Breakdown.Ledger) }
    var detail by remember(data) { mutableStateOf<ToolRow?>(null) }
    // Display exactly the rows in the selected subtotal, without interpreting its rendered label.
    var filter by remember(data, initialCategory) {
        val initMatch = initialCategory?.let { target ->
            categoryShares.firstOrNull { it.category == target }?.let { it.category.label to it.rows }
        }
        mutableStateOf<Pair<String, List<ToolRow>>?>(initMatch)
    }
    val rows = filter?.second ?: all
    val days = remember(rows) { rows.groupBy { it.transaction?.date } }
    val groups = remember(all, days, mode) {
        when (mode) {
            Breakdown.Ledger -> emptyList()
            Breakdown.Type -> all.groupBy { it.transaction?.kind ?: "未标注类型" }.toList().sortedByDescending { it.second.size }
            Breakdown.Day -> days.map { (date, items) -> (date?.toString() ?: "日期待核实") to items }
        }
    }
    val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(filter, mode) { scroll.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), state = scroll, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (summary != null) item { summary() }
        if (categoryShares.isNotEmpty()) {
            item(key = "category-shares") {
                WalletCategoryBreakdownCard(
                    shares = categoryShares,
                    activeCategoryLabel = filter?.first,
                    onSelectCategory = { chosen ->
                        filter = chosen?.let { it.category.label to it.rows }
                        if (chosen != null) mode = Breakdown.Ledger
                    }
                )
            }
        }
        item {
            Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).guideTarget("life.wallet.2")
                .skinPanel(print = false).padding(horizontal = 6.dp)) {
                Options(Breakdown.entries, mode, { it.title }) {
                    filter = null
                    mode = it
                }
            }
        }
        if (rows.isEmpty()) {
            item {
                val message = when {
                    data == null || loading -> "正在查询流水…"
                    data.ledgerReady && initialCategory != null -> "当前时段暂无「${initialCategory.label}」流水，可切换「上月」或「自选」查看历史记录"
                    data.ledgerReady -> "所选日期暂无流水"
                    else -> "暂未获取该时段的流水"
                }
                Text(message, Modifier.padding(16.dp), color = ink)
            }
        } else if (mode == Breakdown.Ledger) {
            if (filter != null) item {
                Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${filter?.first} · ${rows.size} 笔", Modifier.weight(1f), color = ink, fontWeight = FontWeight.Bold)
                    LauncherTextButton({ filter = null }, Modifier.skinPill()) { Text("全部流水") }
                }
            }
            days.forEach { (day, transactions) ->
                item {
                    val heading = when (day) {
                        today -> "今天"
                        today.minusDays(1) -> "昨天"
                        null -> "日期待核实"
                        else -> day.md()
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(heading, Modifier.weight(1f), fontWeight = FontWeight.Bold, color = ink)
                        if (day != null && day.md() != heading) Text(day.md(), color = ink, fontSize = 12.sp)
                    }
                }
                itemsIndexed(transactions) { index, row ->
                    WalletItem(row, index, transactions.size) { detail = row }
                }
            }
        } else {
            item {
                StatsRow(if (mode == Breakdown.Day) "日期" else "交易类型", "笔数", "支出", "收入", 0, groups.size + 1)
            }
            itemsIndexed(groups) { index, (label, items) ->
                val totals = remember(items) { walletTotals(items) }
                val unknown = totals.uncertain == items.size
                StatsRow(label, items.size.toString(), if (unknown) "—" else totals.spent.yuan(),
                    if (unknown) "—" else totals.received.yuan(), index + 1, groups.size + 1) {
                    filter = label to items
                    mode = Breakdown.Ledger
                }
            }
        }
        if (all.isNotEmpty()) item {
            Text("支出仅累计付款，退款、充值和补助按入账记录计入收入。",
                Modifier.padding(10.dp), fontSize = 12.sp, color = ink)
        }
    }
    detail?.let { row ->
        LauncherSheet(row.title, { detail = null }) {
            Text(row.detail)
            Text(row.value, color = LocalLook.current.accent, fontWeight = FontWeight.Bold)
            if (row.transaction?.unknown == true) Text("收支方向待核实")
            if (row.transaction?.date == null) Text("日期待核实")
        }
    }
}

@Composable
private fun StatsRow(
    name: String, count: String, spent: String, received: String,
    index: Int, size: Int, open: (() -> Unit)? = null
) {
    val header = index == 0
    val color = if (header) profileMuted else profileInk
    val action = if (open == null) Modifier else Modifier.clickable(onClickLabel = "查看对应流水", onClick = open)
    Row(Modifier.fillMaxWidth().skinPanel(groupedShape(index, size), strong = true, print = false)
        .then(action).heightIn(min = if (header) 36.dp else 48.dp).padding(10.dp, 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(name, Modifier.weight(1.22f), fontSize = 13.sp, lineHeight = 17.sp,
            color = if (open != null) LocalLook.current.accent else color, fontWeight = FontWeight.SemiBold)
        Text(count, Modifier.weight(.50f), fontSize = 12.sp, color = color, textAlign = TextAlign.Center)
        Text(spent, Modifier.weight(1f), fontSize = 13.sp, color = color, textAlign = TextAlign.End)
        Text(received, Modifier.weight(1f), fontSize = 13.sp, color = if (header) color else incomeColor, textAlign = TextAlign.End)
    }
}

@Composable
private fun WalletItem(row: ToolRow, index: Int, size: Int, open: () -> Unit) {
    val item = row.transaction ?: return
    val icon = when {
        item.unknown -> Icons.AutoMirrored.Rounded.HelpOutline
        item.income -> Icons.Rounded.SouthWest
        item.kind == "二维码支付" -> Icons.Rounded.QrCode
        else -> Icons.Rounded.AccountBalanceWallet
    }
    Row(Modifier.fillMaxWidth().skinPanel(groupedShape(index, size), strong = true, print = false)
        .clickable(onClick = open).padding(13.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, null, Modifier.background(LocalLook.current.mist, cellShape).padding(7.dp).size(19.dp),
            tint = LocalLook.current.accent)
        Column(Modifier.weight(1f)) {
            Text(row.title, color = profileInk, fontWeight = FontWeight.SemiBold)
            Text(listOf(item.kind, item.time).filter { it.isNotBlank() }.joinToString(" · "),
                color = profileMuted, fontSize = 12.sp, lineHeight = 17.sp)
            if (item.unknown) Text("收支方向待核实", color = caution, fontSize = 12.sp)
        }
        Text(row.value, color = if (item.income) incomeColor else profileInk, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

private fun LocalDate.md() = "$monthValue 月 $dayOfMonth 日"

internal fun groupedShape(index: Int, count: Int) = when {
    count == 1 -> panelShape
    index == 0 -> androidx.compose.foundation.shape.RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
    index == count - 1 -> androidx.compose.foundation.shape.RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp)
    else -> androidx.compose.foundation.shape.RoundedCornerShape(2.dp)
}
