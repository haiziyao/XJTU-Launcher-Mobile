package cn.xjtu.launcher.feature.campus

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import org.json.JSONObject
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal data class FitnessYearUi(
    val year: String,
    val name: String,
    val checked: Boolean
)

internal data class FitnessItemUi(
    val number: Int,
    val name: String,
    val rawScore: String,
    val convertedScore: Double?,
    val convertedText: String,
    val grade: String
)

internal data class FitnessReportUi(
    val totalScore: Double?,
    val totalScoreText: String,
    val totalGrade: String,
    val status: String,
    val items: List<FitnessItemUi>
)

internal data class RadarAxis(
    val label: String,
    val value: Float,
    val scoreText: String
)

internal fun sortFitnessYears(years: List<FitnessYearUi>): List<FitnessYearUi> =
    years.sortedWith(
        compareByDescending<FitnessYearUi> { it.year.take(4).toIntOrNull() ?: 0 }
            .thenByDescending { it.year.drop(4).toIntOrNull() ?: 0 }
            .thenByDescending { it.checked }
    )

internal fun parseFitnessYears(reply: JSONObject): List<FitnessYearUi> {
    val arr = reply.optJSONArray("data") ?: return emptyList()
    val parsed = buildList {
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val year = row.optString("year").trim()
            if (year.isEmpty()) continue
            val name = row.optString("name").trim().takeIf { it.isNotEmpty() && it != "null" } ?: "${year}学年"
            add(FitnessYearUi(year, name, row.optBoolean("checked", false)))
        }
    }
    return sortFitnessYears(parsed)
}

internal fun parseFitnessReport(reply: JSONObject): FitnessReportUi? {
    val obj = reply.optJSONObject("data") ?: return null
    val totalStr = obj.optString("total_score").trim().takeIf { it.isNotEmpty() && it != "null" }
    val totalNum = totalStr?.toDoubleOrNull()
    val totalGrade = obj.optString("total_grade").trim().takeIf { it.isNotEmpty() && it != "null" }.orEmpty()
    val status = obj.optString("report_status").trim().takeIf { it.isNotEmpty() && it != "null" }.orEmpty()
    val itemsArr = obj.optJSONArray("items")
    val items = buildList {
        if (itemsArr != null) {
            for (i in 0 until itemsArr.length()) {
                val it = itemsArr.optJSONObject(i) ?: continue
                val convRaw = it.optString("converted").trim().takeIf { v -> v.isNotEmpty() && v != "null" }
                val convNum = convRaw?.toDoubleOrNull()
                add(
                    FitnessItemUi(
                        number = it.optInt("number", i + 1),
                        name = it.optString("name").trim().ifEmpty { "项目 ${i + 1}" },
                        rawScore = it.optString("score").trim().takeIf { v -> v != "null" }.orEmpty(),
                        convertedScore = convNum,
                        convertedText = convRaw ?: "—",
                        grade = it.optString("grade").trim().takeIf { v -> v != "null" }.orEmpty()
                    )
                )
            }
        }
    }
    return FitnessReportUi(
        totalScore = totalNum,
        totalScoreText = totalStr ?: "—",
        totalGrade = totalGrade,
        status = status,
        items = items
    )
}

internal fun buildFitnessRadarAxes(items: List<FitnessItemUi>): List<RadarAxis> {
    fun scoreOf(vararg keywords: String): Double? {
        val matched = items.filter { item -> keywords.any { kw -> kw in item.name } }
            .mapNotNull { it.convertedScore }
        return if (matched.isEmpty()) null else matched.average()
    }
    val rawAxes = listOf(
        "身体形态" to scoreOf("BMI", "体重", "身高"),
        "心肺功能" to scoreOf("肺活量"),
        "速度爆发" to scoreOf("50", "跳远"),
        "力量柔韧" to scoreOf("体前屈", "引体", "仰卧"),
        "耐力" to scoreOf("1000", "800")
    )
    return rawAxes.map { (label, avg) ->
        val clamped = ((avg ?: 0.0) / 100.0).coerceIn(0.0, 1.0).toFloat()
        val text = avg?.let { String.format(Locale.US, "%.0f", it) } ?: "—"
        RadarAxis(label, clamped, text)
    }
}

private fun parseBmiValue(items: List<FitnessItemUi>): Double? {
    val bmiItem = items.firstOrNull { "BMI" in it.name.uppercase() || "体重" in it.name } ?: return null
    return Regex("""\d+(?:\.\d+)?""").find(bmiItem.rawScore)?.value?.toDoubleOrNull()?.takeIf { it in 10.0..45.0 }
}

private fun fitnessGradeColor(grade: String, score: Double?, dark: Boolean, fallback: Color): Color = when {
    "优" in grade || (score != null && score >= 90.0) -> if (dark) Color(0xFF4BE0B4) else Color(0xFF14946E)
    "良" in grade || (score != null && score >= 80.0) -> fallback
    "及格" in grade && "不" !in grade || (score != null && score >= 60.0) -> if (dark) Color(0xFF63C4FF) else Color(0xFF1D7EB8)
    "不及格" in grade || (score != null && score < 60.0) -> if (dark) Color(0xFFFF8F7B) else Color(0xFFC94432)
    else -> fallback
}

private fun fitnessItemIcon(name: String): ImageVector = when {
    "BMI" in name.uppercase() || "体重" in name -> Icons.Rounded.MonitorWeight
    "肺活量" in name -> Icons.Rounded.Air
    "50" in name -> Icons.AutoMirrored.Rounded.DirectionsRun
    "跳远" in name -> Icons.Rounded.TrendingUp
    "前屈" in name -> Icons.Rounded.SelfImprovement
    "引体" in name || "仰卧" in name -> Icons.Rounded.FitnessCenter
    "1000" in name || "800" in name -> Icons.Rounded.Timer
    else -> Icons.Rounded.Analytics
}

@Composable
internal fun FitnessHubScreen(
    data: CampusData,
    ink: Color,
    backLabel: String = "返回",
    onOpenAction: (String) -> Boolean,
    back: () -> Unit
) {
    val look = LocalLook.current
    val dark = look.dark
    val scope = rememberCoroutineScope()

    var reload by remember { mutableIntStateOf(0) }
    var years by remember { mutableStateOf<List<FitnessYearUi>>(emptyList()) }
    var selectedYear by rememberSaveable { mutableStateOf<String?>(null) }
    var report by remember { mutableStateOf<FitnessReportUi?>(null) }
    var visionPair by remember { mutableStateOf<Pair<String, String>?>(null) }
    var loadingYears by remember { mutableStateOf(true) }
    var loadingReport by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    var expandedItem by remember { mutableStateOf<Int?>(null) }
    var itemDetails by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    LaunchedEffect(data, reload) {
        loadingYears = true
        problem = null
        try {
            val reply = data.operation("fitnessYears", JSONObject(), force = reload > 0)
            if (reply.optString("status") != "ok") {
                problem = operationProblem(reply)
                loadingYears = false
                return@LaunchedEffect
            }
            val sorted = parseFitnessYears(reply)
            years = sorted
            if (selectedYear == null || sorted.none { it.year == selectedYear }) {
                selectedYear = sorted.firstOrNull()?.year
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            problem = messageFor("Unavailable")
        } finally {
            loadingYears = false
        }
    }

    LaunchedEffect(selectedYear, reload) {
        val yr = selectedYear ?: return@LaunchedEffect
        loadingReport = true
        problem = null
        expandedItem = null
        visionPair = null
        try {
            coroutineScope {
                val rDef = async { runCatching { data.operation("fitnessReport", JSONObject().put("year", yr), force = reload > 0) }.getOrNull() }
                val vDef = async { runCatching { data.operation("vision", JSONObject().put("year", yr), force = reload > 0) }.getOrNull() }

                val rReply = rDef.await()
                if (rReply?.optString("status") == "ok") {
                    report = parseFitnessReport(rReply)
                } else {
                    report = null
                    problem = rReply?.let(::operationProblem) ?: messageFor("Unavailable")
                }

                val vReply = vDef.await()
                if (vReply?.optString("status") == "ok") {
                    val vObj = vReply.optJSONObject("data")
                    val left = listOf("left_eye", "l_eye", "left").firstNotNullOfOrNull { k ->
                        vObj?.optString(k)?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
                    }
                    val right = listOf("right_eye", "r_eye", "right").firstNotNullOfOrNull { k ->
                        vObj?.optString(k)?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
                    }
                    if (left != null || right != null) {
                        visionPair = (left ?: "—") to (right ?: "—")
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            problem = messageFor("Unavailable")
        } finally {
            loadingReport = false
        }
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
                Text("体质测试报告", color = ink, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text("按最新时间排序 · 综合素质雷达图", color = ink.copy(alpha = 0.72f), fontSize = 12.sp)
            }
            LauncherIconButton({ reload++ }, enabled = !loadingYears && !loadingReport) {
                Icon(Icons.Rounded.Refresh, "刷新体测", tint = ink)
            }
        }

        if (loadingYears || loadingReport) {
            LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape))
            Spacer(Modifier.height(6.dp))
        }

        // Chronological Year Selector Chips (newest first!)
        if (years.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                years.forEach { yr ->
                    val active = yr.year == selectedYear
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .then(
                                if (active) Modifier.background(look.accent, CircleShape)
                                else Modifier.skinPill(CircleShape)
                            )
                            .clickable { selectedYear = yr.year }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            yr.name,
                            color = if (active) look.onAccent else profileInk,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 13.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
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

            report?.let { rep ->
                val hasScore = rep.totalScore != null || rep.items.any { it.convertedScore != null }
                val heroColor = fitnessGradeColor(rep.totalGrade, rep.totalScore, dark, look.accent)

                // Hero Total Score Card
                item {
                    val targetSweep = rep.totalScore?.let { ((it / 100.0).coerceIn(0.0, 1.0)).toFloat() * 360f } ?: 0f
                    val animSweep by animateFloatAsState(targetSweep, tween(650), label = "fitnessHeroSweep")
                    val passedCount = rep.items.count { (it.convertedScore ?: 0.0) >= 60.0 }
                    val goodCount = rep.items.count { (it.convertedScore ?: 0.0) >= 80.0 }
                    Surface(
                        Modifier.fillMaxWidth().skinPanel(strong = true),
                        color = Color.Transparent,
                        shape = panelShape
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.linearGradient(
                                        listOf(heroColor.copy(alpha = if (dark) 0.16f else 0.10f), Color.Transparent)
                                    )
                                )
                                .padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                                Canvas(Modifier.fillMaxSize().padding(5.dp)) {
                                    val stroke = 10.dp.toPx()
                                    val d = size.minDimension - stroke
                                    val tl = Offset((size.width - d) / 2f, (size.height - d) / 2f)
                                    drawArc(
                                        color = heroColor.copy(alpha = 0.15f),
                                        startAngle = -90f,
                                        sweepAngle = 360f,
                                        useCenter = false,
                                        topLeft = tl,
                                        size = Size(d, d),
                                        style = Stroke(stroke, cap = StrokeCap.Round)
                                    )
                                    drawArc(
                                        brush = Brush.sweepGradient(listOf(heroColor, heroColor.copy(alpha = 0.72f), heroColor)),
                                        startAngle = -90f,
                                        sweepAngle = animSweep,
                                        useCenter = false,
                                        topLeft = tl,
                                        size = Size(d, d),
                                        style = Stroke(stroke, cap = StrokeCap.Round)
                                    )
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        rep.totalScoreText,
                                        fontSize = 26.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = heroColor
                                    )
                                    Text("总分", fontSize = 11.sp, color = profileMuted)
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        years.firstOrNull { it.year == selectedYear }?.name ?: "体测报告",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp,
                                        color = profileInk
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (rep.totalGrade.isNotEmpty()) {
                                        Box(
                                            Modifier
                                                .clip(CircleShape)
                                                .background(heroColor.copy(alpha = 0.16f))
                                                .padding(horizontal = 10.dp, vertical = 3.dp)
                                        ) {
                                            Text(rep.totalGrade, color = heroColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    if (rep.status.isNotEmpty()) {
                                        Box(
                                            Modifier
                                                .clip(CircleShape)
                                                .background(look.mist)
                                                .padding(horizontal = 10.dp, vertical = 3.dp)
                                        ) {
                                            Text(rep.status, color = profileMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                        }
                                    }
                                }
                                if (hasScore) {
                                    Text(
                                        "达标 $passedCount/${rep.items.size} 项 · 优秀/良好 $goodCount 项",
                                        fontSize = 12.sp,
                                        color = profileMuted
                                    )
                                } else {
                                    Text("该年度暂未录入完整体测成绩", fontSize = 12.sp, color = profileMuted)
                                }
                            }
                        }
                    }
                }

                // 5-Axis Radar Chart Card
                if (hasScore) {
                    val axes = buildFitnessRadarAxes(rep.items)
                    item {
                        LauncherCard {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("五维素质雷达图", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = profileInk)
                                FitnessRadarChart(
                                    axes = axes,
                                    accent = heroColor,
                                    muted = profileMuted,
                                    ink = profileInk,
                                    modifier = Modifier.fillMaxWidth().height(230.dp)
                                )
                                Text(
                                    "虚线环为 60 分及格线 · 数值由各单项折算分平均得出",
                                    fontSize = 11.sp,
                                    color = profileMuted,
                                    modifier = Modifier.fillMaxWidth(),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                // BMI Spectrum Bar
                val bmiVal = parseBmiValue(rep.items)
                if (bmiVal != null) {
                    item {
                        BmiSpectrumCard(bmi = bmiVal, dark = dark)
                    }
                }

                // Vision Card
                visionPair?.let { (leftEye, rightEye) ->
                    item {
                        LauncherCard {
                            Row(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(look.accent.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Visibility, null, tint = look.accent, modifier = Modifier.size(20.dp))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text("视力检查记录", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = profileInk)
                                    Text("体测同期登记视力数据", fontSize = 11.sp, color = profileMuted)
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("左眼", fontSize = 11.sp, color = profileMuted)
                                    Text(leftEye, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = profileInk)
                                }
                                Spacer(Modifier.width(8.dp))
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("右眼", fontSize = 11.sp, color = profileMuted)
                                    Text(rightEye, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = profileInk)
                                }
                            }
                        }
                    }
                }

                // 7 Individual Score Progress Cards
                if (rep.items.isNotEmpty()) {
                    item {
                        Text("单项成绩明细（点击展开详情）", color = ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    items(rep.items, key = { it.number }) { item ->
                        val itemColor = fitnessGradeColor(item.grade, item.convertedScore, dark, look.accent)
                        val progress = item.convertedScore?.let { (it / 100.0).coerceIn(0.0, 1.0).toFloat() } ?: 0f
                        val isOpen = expandedItem == item.number
                        val detailKey = "${selectedYear}_${item.number}"
                        LauncherCard {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (isOpen) {
                                            expandedItem = null
                                        } else {
                                            expandedItem = item.number
                                            val yr = selectedYear
                                            if (yr != null && !itemDetails.containsKey(detailKey)) {
                                                scope.launch {
                                                    val dReply = runCatching {
                                                        data.operation(
                                                            "fitnessItem",
                                                            JSONObject().put("year", yr).put("item", item.number),
                                                            force = false
                                                        )
                                                    }.getOrNull()
                                                    val cardsArr = dReply?.optJSONArray("cards")
                                                    val text = buildString {
                                                        if (cardsArr != null) {
                                                            for (k in 0 until cardsArr.length()) {
                                                                val c = cardsArr.optJSONObject(k) ?: continue
                                                                val t = c.optString("text").trim()
                                                                if (t.isNotEmpty()) {
                                                                    if (isNotEmpty()) append("\n")
                                                                    append(t)
                                                                }
                                                            }
                                                        }
                                                    }.ifEmpty { "暂无更多单项测量记录" }
                                                    itemDetails = itemDetails + (detailKey to text)
                                                }
                                            }
                                        }
                                    }
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Box(
                                        Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(itemColor.copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(fitnessItemIcon(item.name), null, tint = itemColor, modifier = Modifier.size(19.dp))
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(item.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = profileInk)
                                        if (item.rawScore.isNotEmpty()) {
                                            Text("实测：${item.rawScore}", fontSize = 12.sp, color = profileMuted)
                                        }
                                    }
                                    if (item.grade.isNotEmpty()) {
                                        Box(
                                            Modifier
                                                .clip(CircleShape)
                                                .background(itemColor.copy(alpha = 0.15f))
                                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text(item.grade, color = itemColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    Text(
                                        item.convertedText,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 18.sp,
                                        color = itemColor
                                    )
                                }

                                // Progress bar with 60-point pass marker
                                BoxWithConstraints(
                                    Modifier.fillMaxWidth().height(8.dp)
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .align(Alignment.Center)
                                            .clip(CircleShape)
                                            .background(itemColor.copy(alpha = 0.14f))
                                    ) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth(progress)
                                                .fillMaxHeight()
                                                .clip(CircleShape)
                                                .background(itemColor)
                                        )
                                    }
                                    // 60-point pass mark tick
                                    Box(
                                        Modifier
                                            .offset(x = maxWidth * 0.6f)
                                            .width(2.dp)
                                            .height(8.dp)
                                            .background(profileInk.copy(alpha = 0.35f), CircleShape)
                                    )
                                }

                                AnimatedVisibility(visible = isOpen) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(look.mist.copy(alpha = if (dark) 0.45f else 0.72f))
                                            .padding(10.dp)
                                    ) {
                                        Text(
                                            itemDetails[detailKey] ?: "正在加载单项明细…",
                                            fontSize = 12.sp,
                                            color = profileInk.copy(alpha = 0.85f),
                                            lineHeight = 18.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Bottom shortcuts
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickSportChip(Modifier.weight(1f), "体测预约", Icons.Rounded.EventAvailable) {
                        onOpenAction("fitnessPlans")
                    }
                    QuickSportChip(Modifier.weight(1f), "免测申请", Icons.Rounded.AssignmentLate) {
                        onOpenAction("exemptionYears")
                    }
                    QuickSportChip(Modifier.weight(1f), "体测通知", Icons.Rounded.Campaign) {
                        onOpenAction("fitnessNotices")
                    }
                }
            }
        }
    }
}

@Composable
private fun FitnessRadarChart(
    axes: List<RadarAxis>,
    accent: Color,
    muted: Color,
    ink: Color,
    modifier: Modifier = Modifier
) {
    if (axes.size < 3) return
    BoxWithConstraints(modifier) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val wPx = with(density) { maxWidth.toPx() }
        val hPx = with(density) { maxHeight.toPx() }
        val radiusPx = minOf(wPx, hPx) * 0.33f
        val cx = wPx / 2f
        val cy = hPx / 2f

        Canvas(Modifier.fillMaxSize()) {
            val n = axes.size
            fun vertex(idx: Int, ratio: Float): Offset {
                val angle = (-PI / 2.0) + (2.0 * PI * idx / n)
                return Offset(
                    cx + (cos(angle) * radiusPx * ratio).toFloat(),
                    cy + (sin(angle) * radiusPx * ratio).toFloat()
                )
            }

            // Concentric rings 20/40/60/80/100
            listOf(0.2f, 0.4f, 0.6f, 0.8f, 1.0f).forEach { r ->
                val path = Path()
                for (i in 0 until n) {
                    val pt = vertex(i, r)
                    if (i == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                }
                path.close()
                val isPass = r == 0.6f
                drawPath(
                    path = path,
                    color = if (isPass) Color(0xFFD68818).copy(alpha = 0.55f) else muted.copy(alpha = 0.22f),
                    style = Stroke(width = if (isPass) 2.2f else 1.2f)
                )
            }

            // Radial spokes
            for (i in 0 until n) {
                drawLine(muted.copy(alpha = 0.2f), Offset(cx, cy), vertex(i, 1f), strokeWidth = 1.2f)
            }

            // Data polygon
            val dataPath = Path()
            axes.forEachIndexed { i, axis ->
                val pt = vertex(i, axis.value.coerceIn(0.08f, 1f))
                if (i == 0) dataPath.moveTo(pt.x, pt.y) else dataPath.lineTo(pt.x, pt.y)
            }
            dataPath.close()
            drawPath(dataPath, color = accent.copy(alpha = 0.22f))
            drawPath(dataPath, color = accent, style = Stroke(width = 3.2f, cap = StrokeCap.Round))

            // Vertex dots
            axes.forEachIndexed { i, axis ->
                val pt = vertex(i, axis.value.coerceIn(0.08f, 1f))
                drawCircle(accent, radius = 5.dp.toPx(), center = pt)
                drawCircle(Color.White, radius = 2.2.dp.toPx(), center = pt)
            }
        }

        // Axis labels positioned cleanly around the polygon
        axes.forEachIndexed { i, axis ->
            val angle = (-PI / 2.0) + (2.0 * PI * i / axes.size)
            val labelR = radiusPx + with(density) { 28.dp.toPx() }
            val lx = with(density) { (cx + (cos(angle) * labelR).toFloat()).toDp() }
            val ly = with(density) { (cy + (sin(angle) * labelR).toFloat()).toDp() }
            Column(
                Modifier
                    .offset(x = lx - 32.dp, y = ly - 16.dp)
                    .width(64.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(axis.label, fontSize = 11.sp, color = muted, fontWeight = FontWeight.Medium, maxLines = 1)
                Text(axis.scoreText, fontSize = 12.sp, color = ink, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun BmiSpectrumCard(bmi: Double, dark: Boolean) {
    val label = when {
        bmi < 18.5 -> "偏瘦"
        bmi < 24.0 -> "正常"
        bmi < 28.0 -> "超重"
        else -> "肥胖"
    }
    val badgeColor = when {
        bmi < 18.5 -> if (dark) Color(0xFF63C4FF) else Color(0xFF2B82C9)
        bmi < 24.0 -> if (dark) Color(0xFF4BE0B4) else Color(0xFF14946E)
        bmi < 28.0 -> if (dark) Color(0xFFFFC15E) else Color(0xFFD68818)
        else -> if (dark) Color(0xFFFF8F7B) else Color(0xFFC94432)
    }
    val ratio = ((bmi - 15.0) / 17.0).coerceIn(0.0, 1.0).toFloat()

    LauncherCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("BMI 体质指数", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = profileInk, modifier = Modifier.weight(1f))
                Text(
                    String.format(Locale.US, "%.1f", bmi),
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp,
                    color = badgeColor
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(badgeColor.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(label, color = badgeColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().height(18.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .align(Alignment.Center)
                        .clip(CircleShape)
                ) {
                    Box(Modifier.weight(3.5f).fillMaxHeight().background(Color(0xFF56B4E9)))
                    Box(Modifier.weight(5.5f).fillMaxHeight().background(Color(0xFF28B485)))
                    Box(Modifier.weight(4.0f).fillMaxHeight().background(Color(0xFFF0AD4E)))
                    Box(Modifier.weight(4.0f).fillMaxHeight().background(Color(0xFFE06253)))
                }
                Box(
                    Modifier
                        .offset(x = (maxWidth * ratio) - 7.dp)
                        .size(14.dp)
                        .align(Alignment.CenterStart)
                        .clip(CircleShape)
                        .background(Color.White)
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(badgeColor)
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("偏瘦 <18.5", fontSize = 10.sp, color = profileMuted)
                Text("正常 18.5–23.9", fontSize = 10.sp, color = profileMuted)
                Text("超重 24–27.9", fontSize = 10.sp, color = profileMuted)
                Text("肥胖 ≥28", fontSize = 10.sp, color = profileMuted)
            }
        }
    }
}
