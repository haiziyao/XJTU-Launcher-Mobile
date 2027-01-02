package cn.xjtu.launcher.feature.campus

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.data.messageFor
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal const val NCARD_CHARGE_H5_URL = "https://ncard.xjtu.edu.cn/charge-app/"
internal const val YWTB_PORTAL_URL = "https://ywtb.xjtu.edu.cn/"
internal const val WXJF_NETWORK_URL = "https://wxjf.xjtu.edu.cn/"

internal data class ElectricityPortal(
    val name: String,
    val category: String,
    val directUrl: String,
    val webvpnUrl: String,
    val intranet: Boolean,
    val host: String
)

internal data class DormElectricitySnapshot(
    val address: String,
    val balanceText: String,
    val unit: String,
    val numericBalance: Double?,
    val updatedAtMs: Long,
    val portalUrl: String = ""
) {
    val isLow: Boolean get() = numericBalance != null && numericBalance < 15.0
}

internal data class ElectricityFeeItem(
    val id: String,
    val name: String,
    val flag: String,
    val typeName: String,
    val isElectricity: Boolean
) {
    val enterMode: Int
        get() = flag.getOrNull(4)?.digitToIntOrNull() ?: 0
}

internal data class ElectricityBalanceUi(
    val headline: String,
    val unit: String,
    val isLow: Boolean,
    val details: List<Pair<String, String>>,
    val tip: String?
)

internal fun parseElectricityPortals(reply: JSONObject): List<ElectricityPortal> {
    val arr = reply.optJSONArray("data")
        ?: reply.optJSONObject("data")?.optJSONArray("portals")
        ?: return emptyList()
    return buildList {
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val name = row.optString("name").trim()
            val direct = row.optString("directUrl").trim()
            val vpn = row.optString("webvpnUrl").trim().ifEmpty { direct }
            if (name.isEmpty() || direct.isEmpty()) continue
            add(
                ElectricityPortal(
                    name = name,
                    category = row.optString("category").trim().takeIf { it != "null" }.orEmpty(),
                    directUrl = direct,
                    webvpnUrl = vpn,
                    intranet = row.optBoolean("intranet", false),
                    host = row.optString("host").trim()
                )
            )
        }
    }
}

internal fun parseWenyuanElectricitySnapshot(
    bodyText: String,
    nowMs: Long = System.currentTimeMillis(),
    portalUrl: String = ""
): DormElectricitySnapshot? {
    val lines = bodyText.lines().map { it.trim() }.filter { it.isNotEmpty() }
    if (lines.isEmpty()) return null
    val joined = lines.joinToString("\n")
    val balMatch = Regex("""剩余\s*([0-9]+(?:\.[0-9]+)?)\s*(元|度)""").find(joined) ?: return null
    val num = balMatch.groupValues[1].toDoubleOrNull()
    val unit = balMatch.groupValues[2]
    val address = lines.firstOrNull { line ->
        line.contains('/') && (line.contains("寝室") || line.contains("公寓") || line.contains("楼") || line.contains("室"))
    } ?: lines.firstOrNull { line ->
        line.contains("寝室") || line.contains("宿舍") || line.contains("空调") || line.contains("照明")
    } ?: "已绑定宿舍电表"
    val balanceText = if (unit == "元" && num != null) {
        "¥${String.format(Locale.US, "%.2f", num)}"
    } else {
        balMatch.groupValues[1]
    }
    return DormElectricitySnapshot(
        address = address,
        balanceText = balanceText,
        unit = if (unit == "元") "" else unit,
        numericBalance = num,
        updatedAtMs = nowMs,
        portalUrl = portalUrl
    )
}

internal fun parseElectricityFeeItems(reply: JSONObject): List<ElectricityFeeItem> {
    val arr = reply.optJSONArray("data") ?: return emptyList()
    val parsed = buildList {
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val id = row.optString("id").trim()
            val name = row.optString("name").trim()
            if (id.isEmpty() || name.isEmpty()) continue
            val flag = row.optString("flag").trim()
            val typeName = row.optString("typeName").trim()
            val isElec = listOf("电", "宿", "公寓", "电费", "用电").any { it in name || it in typeName }
            add(ElectricityFeeItem(id, name, flag, typeName, isElec))
        }
    }
    return parsed.sortedByDescending { it.isElectricity }
}

internal fun parseElectricityBalance(mapObj: JSONObject): ElectricityBalanceUi {
    val details = mutableListOf<Pair<String, String>>()
    val show = mapObj.opt("showData")
    when (show) {
        is JSONObject -> {
            val keys = show.keys()
            while (keys.hasNext()) {
                val k = keys.next().trim()
                val v = show.optString(k).trim()
                if (k.isNotEmpty() && v.isNotEmpty() && v != "null") details += k to v
            }
        }
        is JSONArray -> {
            for (i in 0 until show.length()) {
                val item = show.opt(i)
                when (item) {
                    is JSONObject -> {
                        val label = item.optString("name").ifBlank { item.optString("key") }.trim()
                        val value = item.optString("value").trim()
                        if (label.isNotEmpty() && value.isNotEmpty()) details += label to value
                    }
                    is String -> {
                        val line = item.trim()
                        val sep = if (":" in line) ":" else if ("：" in line) "：" else null
                        if (sep != null) details += line.substringBefore(sep).trim() to line.substringAfter(sep).trim()
                        else if (line.isNotEmpty()) details += "信息" to line
                    }
                }
            }
        }
        is String -> {
            show.lines().map(String::trim).filter(String::isNotEmpty).forEach { line ->
                val sep = if ("：" in line) "：" else if (":" in line) ":" else null
                if (sep != null) details += line.substringBefore(sep).trim() to line.substringAfter(sep).trim()
                else details += "信息" to line
            }
        }
    }
    val tip = mapObj.optString("tipinfo").trim().takeIf { it.isNotEmpty() && it != "null" }
    val headlinePair = details.firstOrNull { (k, _) ->
        listOf("剩余电量", "电量", "剩余金额", "电费余额", "余额", "可用电量").any { it in k }
    } ?: details.firstOrNull()
    val rawVal = headlinePair?.second.orEmpty()
    val numeric = Regex("""-?\d+(?:\.\d+)?""").find(rawVal)?.value?.toDoubleOrNull()
    val unit = when {
        "度" in rawVal || "kWh" in rawVal.lowercase() || "电量" in headlinePair?.first.orEmpty() -> "度"
        "元" in rawVal || "¥" in rawVal || "金额" in headlinePair?.first.orEmpty() || "余额" in headlinePair?.first.orEmpty() -> "元"
        else -> ""
    }
    val headline = when {
        numeric != null && unit == "元" -> "¥${String.format(Locale.US, "%.2f", numeric)}"
        numeric != null -> String.format(Locale.US, "%.2f", numeric)
        rawVal.isNotEmpty() -> rawVal
        else -> "暂无数据"
    }
    return ElectricityBalanceUi(headline, if (unit == "元") "" else unit, numeric != null && numeric < 10.0, details, tip)
}

private fun loadSnapshots(context: Context, accountKey: String): List<DormElectricitySnapshot> {
    val prefs = runCatching { context.getSharedPreferences("dorm_electricity", Context.MODE_PRIVATE) }.getOrNull()
        ?: return emptyList()
    val raw = prefs.getString("snapshots_$accountKey", null) ?: return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val addr = obj.optString("address").trim()
                val bal = obj.optString("balanceText").trim()
                if (addr.isEmpty() || bal.isEmpty()) continue
                add(
                    DormElectricitySnapshot(
                        address = addr,
                        balanceText = bal,
                        unit = obj.optString("unit"),
                        numericBalance = if (obj.has("numericBalance") && !obj.isNull("numericBalance")) obj.optDouble("numericBalance") else null,
                        updatedAtMs = obj.optLong("updatedAtMs", 0L),
                        portalUrl = obj.optString("portalUrl")
                    )
                )
            }
        }
    }.getOrDefault(emptyList())
}

private fun saveSnapshots(context: Context, accountKey: String, snapshots: List<DormElectricitySnapshot>) {
    val prefs = runCatching { context.getSharedPreferences("dorm_electricity", Context.MODE_PRIVATE) }.getOrNull()
        ?: return
    val arr = JSONArray()
    snapshots.take(6).forEach { s ->
        arr.put(
            JSONObject()
                .put("address", s.address)
                .put("balanceText", s.balanceText)
                .put("unit", s.unit)
                .put("numericBalance", s.numericBalance ?: JSONObject.NULL)
                .put("updatedAtMs", s.updatedAtMs)
                .put("portalUrl", s.portalUrl)
        )
    }
    prefs.edit().putString("snapshots_$accountKey", arr.toString()).apply()
}

private fun formatSnapshotTime(ms: Long): String {
    if (ms <= 0L) return ""
    return runCatching {
        SimpleDateFormat("M/d HH:mm", Locale.CHINA).format(Date(ms))
    }.getOrDefault("")
}

private fun portalSubtitle(portal: ElectricityPortal): String = when {
    "兴庆" in portal.name -> "空调 / 照明余额查询与在线充值（文渊平台）"
    "创新港" in portal.name -> "创新港公寓电量查询与在线充值"
    "网费" in portal.name || "网络" in portal.name -> "校园网费用查询与续费"
    else -> portal.category.ifEmpty { portal.host }
}

@Composable
internal fun DormElectricityScreen(
    data: CampusData,
    ink: Color,
    backLabel: String = "返回校园",
    onOpenLedger: () -> Unit,
    back: () -> Unit
) {
    val context = LocalContext.current
    val accountKey = LocalAccountKey.current
    val look = LocalLook.current
    val dark = look.dark

    var reload by remember { mutableIntStateOf(0) }
    var useWebVpn by remember { mutableStateOf(true) }
    var portals by remember { mutableStateOf<List<ElectricityPortal>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var problem by remember { mutableStateOf<String?>(null) }
    var debugInfo by remember { mutableStateOf("") }

    var snapshots by remember(accountKey) { mutableStateOf(loadSnapshots(context, accountKey)) }
    var selectedMeterIdx by remember { mutableIntStateOf(0) }
    var webTarget by remember { mutableStateOf<InAppWebTarget?>(null) }

    LaunchedEffect(data, reload) {
        loading = true
        problem = null
        debugInfo = ""
        try {
            val reply = data.operation("electricityPortals", JSONObject(), force = reload > 0)
            if (reply.optString("status") == "ok") {
                portals = parseElectricityPortals(reply)
                debugInfo = reply.optJSONObject("data")?.optString("debug").orEmpty()
            } else {
                problem = operationProblem(reply)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            problem = messageFor("Unavailable")
        } finally {
            loading = false
        }
    }

    val activeSnapshot = snapshots.getOrNull(selectedMeterIdx) ?: snapshots.firstOrNull()
    val primaryPortal = portals.firstOrNull { "兴庆" in it.name || "用电" in it.name } ?: portals.firstOrNull()

    fun openPortal(portal: ElectricityPortal) {
        val url = if (useWebVpn && portal.intranet) portal.webvpnUrl else portal.directUrl
        val routeLabel = if (useWebVpn && portal.intranet) "校外 WebVPN 通道" else "校内直连"
        webTarget = InAppWebTarget(
            title = portal.name,
            subtitle = "$routeLabel · 打开后自动同步余额与宿舍号",
            url = url
        )
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        // Header
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LauncherIconButton(back) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, backLabel, tint = ink)
            }
            Column(Modifier.weight(1f)) {
                Text("宿舍电费", color = ink, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text(
                    activeSnapshot?.address ?: "直连移动交大用电缴费 · 支持空调与照明",
                    color = ink.copy(alpha = 0.72f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            LauncherIconButton({ reload++ }, enabled = !loading) {
                Icon(Icons.Rounded.Refresh, "刷新入口", tint = ink)
            }
        }

        if (loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape))
            Spacer(Modifier.height(6.dp))
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Synced Balance Hero Card (appears once the student opens WenYuan 学生用电缴费 once!)
            activeSnapshot?.let { snap ->
                item {
                    val accentColor = if (snap.isLow) {
                        if (dark) Color(0xFFFF9A82) else Color(0xFFD14B2F)
                    } else {
                        if (dark) Color(0xFF5CE0C4) else Color(0xFF148573)
                    }
                    Surface(
                        Modifier.fillMaxWidth().skinPanel(strong = true),
                        color = Color.Transparent,
                        shape = panelShape
                    ) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.linearGradient(
                                        listOf(accentColor.copy(alpha = if (dark) 0.16f else 0.10f), Color.Transparent)
                                    )
                                )
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(accentColor.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Bolt, null, tint = accentColor, modifier = Modifier.size(22.dp))
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("宿舍剩余电费", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = profileInk)
                                    Text(
                                        snap.address,
                                        fontSize = 12.sp,
                                        color = profileMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (snap.isLow) {
                                    Box(
                                        Modifier
                                            .clip(CircleShape)
                                            .background(accentColor.copy(alpha = 0.18f))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text("余额偏低", color = accentColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }

                            if (snapshots.size > 1) {
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    snapshots.forEachIndexed { idx, meter ->
                                        val shortName = meter.address.substringAfterLast('/').ifBlank { "电表 ${idx + 1}" }
                                        LauncherFilterChip(
                                            selected = idx == selectedMeterIdx,
                                            onClick = { selectedMeterIdx = idx },
                                            label = { Text("$shortName ${meter.balanceText}", maxLines = 1) }
                                        )
                                    }
                                }
                            }

                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(snap.balanceText, fontSize = 36.sp, fontWeight = FontWeight.ExtraBold, color = accentColor)
                                if (snap.unit.isNotEmpty()) {
                                    Text(snap.unit, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = profileMuted, modifier = Modifier.padding(bottom = 6.dp))
                                }
                                Spacer(Modifier.weight(1f))
                                val t = formatSnapshotTime(snap.updatedAtMs)
                                if (t.isNotEmpty()) {
                                    Text("更新于 $t", fontSize = 11.sp, color = profileMuted, modifier = Modifier.padding(bottom = 6.dp))
                                }
                            }

                            LauncherButton(
                                onClick = {
                                    if (primaryPortal != null) {
                                        openPortal(primaryPortal)
                                    } else {
                                        webTarget = InAppWebTarget(
                                            title = "学生用电缴费",
                                            subtitle = "更新余额与充值",
                                            url = snap.portalUrl.ifBlank { YWTB_PORTAL_URL }
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.AddCard, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("刷新电费余额 / 在线充值")
                            }
                        }
                    }
                }
            }

            // Route Switcher Pill (WebVPN vs Campus Direct)
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .skinPanel(CircleShape, print = false)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(true to "校外 WebVPN（推荐）", false to "校内直连").forEach { (vpn, label) ->
                        val active = useWebVpn == vpn
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .then(if (active) Modifier.background(look.accent, CircleShape) else Modifier)
                                .clickable { useWebVpn = vpn }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                label,
                                color = if (active) look.onAccent else profileInk.copy(alpha = 0.8f),
                                fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                                fontSize = 13.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Error banner if ywtb discovery failed
            problem?.let { err ->
                item {
                    LauncherCard {
                        Row(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.Info, null, tint = Color(0xFFD68818), modifier = Modifier.size(20.dp))
                            Text(err, Modifier.weight(1f), color = profileInk, fontSize = 13.sp)
                            LauncherTextButton({ reload++ }) { Text("重试") }
                        }
                    }
                }
            }

            // Official Electricity Portals discovered from ywtb.xjtu.edu.cn (移动交大 → 缴费)
            if (portals.isNotEmpty()) {
                item {
                    Text("官方缴费入口（来自移动交大）", color = ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
                items(portals) { portal ->
                    val isDorm = "用电" in portal.name || "电费" in portal.name
                    val iconColor = if (isDorm) {
                        if (dark) Color(0xFFFFC15E) else Color(0xFFD68818)
                    } else look.accent
                    LauncherCard {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { openPortal(portal) }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(iconColor.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    if (isDorm) Icons.Rounded.Bolt else Icons.Rounded.Wifi,
                                    null,
                                    tint = iconColor,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        portal.name,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        color = profileInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (portal.intranet) {
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(look.accent.copy(alpha = 0.14f))
                                                .padding(horizontal = 6.dp, vertical = 1.dp)
                                        ) {
                                            Text("校内", color = look.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                Text(
                                    portalSubtitle(portal),
                                    color = profileMuted,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(Icons.Rounded.ChevronRight, null, tint = profileMuted.copy(alpha = 0.65f))
                        }
                    }
                }
            } else if (!loading) {
                item {
                    LauncherCard {
                        Column(
                            Modifier.fillMaxWidth().padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("暂未从一网通办获取到用电缴费直链", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = profileInk)
                            Text(
                                "每日 23:30 至次日 1:30 系统结算暂停充值；也可直接在下方打开「一网通办」搜索「用电缴费」，打开后本页会自动同步你的剩余电费。",
                                fontSize = 13.sp,
                                color = profileMuted,
                                lineHeight = 19.sp
                            )
                            if (debugInfo.isNotBlank()) {
                                Text(
                                    "诊断：$debugInfo",
                                    fontSize = 11.sp,
                                    color = profileMuted.copy(alpha = 0.78f),
                                    lineHeight = 15.sp
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LauncherButton(
                                    onClick = {
                                        webTarget = InAppWebTarget(
                                            title = "一网通办 · 用电缴费",
                                            subtitle = "搜索「用电缴费」并打开后自动同步余额",
                                            url = YWTB_PORTAL_URL
                                        )
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("打开一网通办查电费", maxLines = 1)
                                }
                                LauncherOutlinedButton(
                                    onClick = {
                                        webTarget = InAppWebTarget(
                                            title = "网络信息服务缴费",
                                            subtitle = "校园网费查询与充值",
                                            url = WXJF_NETWORK_URL
                                        )
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("校园网缴费", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            // Helpful tip matching official WenYuan settlement notice
            item {
                LauncherCard {
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.Schedule, null, tint = profileMuted, modifier = Modifier.size(18.dp))
                            Text(
                                "温馨提示：每日 23:30 至凌晨 1:30 为收费系统结算时间，期间暂停充值；空调与照明电表可分别查询并自动保存在顶部卡片。",
                                fontSize = 12.sp,
                                color = profileMuted,
                                lineHeight = 17.sp
                            )
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = profileMuted.copy(alpha = 0.12f))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenLedger)
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(36.dp)
                                    .then(
                                        if (look.glass) Modifier.skinPill(cellShape)
                                        else Modifier.background(look.mist, cellShape)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.ReceiptLong, null, tint = look.accent, modifier = Modifier.size(20.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text("购电 / 网费流水（室友 AA 对账）", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text("自动筛选校园卡中的水电网费历史扣款记录", color = profileMuted, fontSize = 12.sp)
                            }
                            Icon(Icons.Rounded.ChevronRight, null, tint = profileMuted.copy(alpha = 0.65f))
                        }
                    }
                }
            }
        }
    }

    webTarget?.let { target ->
        CampusWebPortalDialog(
            target = target,
            onPageText = { pageUrl, bodyText ->
                val snap = parseWenyuanElectricitySnapshot(bodyText, portalUrl = pageUrl) ?: return@CampusWebPortalDialog
                val updated = buildList {
                    add(snap)
                    snapshots.filterNot { it.address == snap.address }.forEach(::add)
                }.take(6)
                snapshots = updated
                selectedMeterIdx = 0
                saveSnapshots(context, accountKey, updated)
            },
            onDismiss = { webTarget = null }
        )
    }
}
