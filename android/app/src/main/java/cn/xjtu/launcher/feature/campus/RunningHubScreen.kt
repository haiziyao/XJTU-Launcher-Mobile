package cn.xjtu.launcher.feature.campus

import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import org.json.JSONObject
import java.util.Locale

internal data class RunningTermOption(val id: String, val name: String)

internal data class RunningSummaryUi(
    val totalCount: Int,
    val totalDistanceKm: Double,
    val runACount: Int,
    val runADistanceKm: Double,
    val morningCount: Int,
    val morningDistanceKm: Double,
    val activityBCount: Int,
    val activityBDistanceKm: Double,
    val durationText: String,
    val scoreText: String?
)

internal data class RunningRecordItemUi(
    val title: String,
    val distanceText: String,
    val durationText: String,
    val subInfo: String,
    val statusBadge: String
)

internal fun formatRunningDuration(secondsRaw: String?): String {
    val sec = secondsRaw?.trim()?.toLongOrNull()?.takeIf { it > 0L } ?: return "0分"
    val hours = sec / 3600L
    val mins = (sec % 3600L) / 60L
    val remSec = sec % 60L
    return when {
        hours > 0L -> "${hours}小时${mins}分"
        mins > 0L -> "${mins}分${remSec}秒"
        else -> "${remSec}秒"
    }
}

private fun formatRunningStartTime(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotEmpty() && it != "null" } ?: return null
    val seconds = value.toLongOrNull() ?: return value
    val millis = if (seconds < 100_000_000_000L) seconds * 1000L else seconds
    return runCatching {
        java.text.SimpleDateFormat("M/d HH:mm", Locale.CHINA).format(java.util.Date(millis))
    }.getOrDefault(value)
}

private fun runningProblem(reply: JSONObject): String =
    if (reply.optString("code") == "Http" && reply.optInt("httpStatus") == 502) {
        "学校体育平台暂时不可用（HTTP 502）。\n这通常是学校平台临时故障，恢复后点重试即可。"
    } else {
        operationProblem(reply)
    }

internal fun parseRunningSummary(data: JSONObject?): RunningSummaryUi {
    if (data == null) {
        return RunningSummaryUi(0, 0.0, 0, 0.0, 0, 0.0, 0, 0.0, "0分", null)
    }
    val totalNum = data.optString("count").toDoubleOrNull()?.toInt() ?: 0
    val totalDist = data.optString("distance").toDoubleOrNull() ?: 0.0
    val morningNum = data.optString("morning_count").toDoubleOrNull()?.toInt() ?: 0
    val morningDist = data.optString("morning_distance").toDoubleOrNull() ?: 0.0
    val actNum = data.optString("activity_count").toDoubleOrNull()?.toInt() ?: 0
    val actDist = data.optString("activity_distance").toDoubleOrNull() ?: 0.0
    val aCount = (totalNum - actNum).coerceAtLeast(0)
    val aDist = (totalDist - actDist).coerceAtLeast(0.0)
    val durationText = formatRunningDuration(data.optString("duration_sec"))
    val scoreText = data.optString("score").trim().takeIf { it.isNotEmpty() && it != "null" }
    return RunningSummaryUi(
        totalCount = totalNum,
        totalDistanceKm = totalDist,
        runACount = aCount,
        runADistanceKm = aDist,
        morningCount = morningNum,
        morningDistanceKm = morningDist,
        activityBCount = actNum,
        activityBDistanceKm = actDist,
        durationText = durationText,
        scoreText = scoreText
    )
}

internal fun sanitizeRunningRulesText(raw: String?): List<String> {
    val defaultRules = listOf(
        "本科生体育课平时锻炼出勤分 A、B 两类，各 10 分；公开细则为两类各需 20 次满分（A20 + B20）。A 类超出可抵 B 类，B 类不可抵 A 类。",
        "A 类包括步道乐跑、教学训练营、社团日常训练等；B 类包括校级体育竞赛、体育类赛事志愿者等需活动后审核的项目。",
        "步道乐跑单次有效一般要求：男生 ≥2 km、配速 2′30″–7′30″/km；女生 ≥2 km、配速 3′30″–10′/km。",
        "每天最多 1 次、每周最多 4 次计入体育成绩；超出部分仅记录。参加对象为有体育课的学生。",
        "具体时段、地点、学期满分次数和免跑政策以体育中心本学期通知及乐跑平台为准；研究生体育研修为积分制，不适用上述次数规则。"
    )
    if (raw.isNullOrBlank() || ("{{" in raw && "}}" in raw)) return defaultRules
    val lines = raw.lines()
        .map { it.trim().replace(Regex("^[0-9]+[.、)\\s]+"), "").trim() }
        .filter { it.length >= 6 && "{{" !in it && !it.startsWith("学校平台暂未返回") }
    return if (lines.size >= 2) lines else defaultRules
}

private fun parseRunningRecordRows(reply: JSONObject): List<RunningRecordItemUi> {
    val dataObj = reply.optJSONObject("data")
    val recordsArr = dataObj?.optJSONArray("records")
    val cardsArr = reply.optJSONArray("cards")
    val out = mutableListOf<RunningRecordItemUi>()
    if (recordsArr != null && recordsArr.length() > 0) {
        for (i in 0 until recordsArr.length()) {
            val row = recordsArr.optJSONObject(i) ?: continue
            val timeStr = listOf("run_time", "start_time", "createTime", "created_at", "date")
                .firstNotNullOfOrNull { k ->
                    formatRunningStartTime(row.optString(k).trim().takeIf { it.isNotEmpty() && it != "null" })
                }
                ?: "跑步打卡记录 #${i + 1}"
            val distRaw = listOf(
                "distance", "original_distance", "score_distance", "run_distance", "total_distance",
                "mileage", "dis", "km"
            )
                .firstNotNullOfOrNull { k -> row.optString(k).trim().takeIf { it.isNotEmpty() && it != "null" } }
            val distText = distRaw?.let { if ("公里" in it || "km" in it.lowercase()) it else "$it km" } ?: "有效打卡"
            val durRaw = listOf(
                "duration", "run_duration", "use_time", "used_time", "total_time", "time", "seconds"
            )
                .firstNotNullOfOrNull { k -> row.optString(k).trim().takeIf { it.isNotEmpty() && it != "null" } }
            val durText = durRaw?.let {
                if (it.all(Char::isDigit)) formatRunningDuration(it) else it
            }.orEmpty()
            val area = listOf("areaName", "location", "place", "name", "title")
                .firstNotNullOfOrNull { k -> row.optString(k).trim().takeIf { it.isNotEmpty() && it != "null" } }
                .orEmpty()
            val status = listOf("status", "state", "record_status")
                .firstNotNullOfOrNull { k -> row.optString(k).trim().takeIf { it.isNotEmpty() && it != "null" } }
                ?: "有效计次"
            out += RunningRecordItemUi(
                title = timeStr,
                distanceText = distText,
                durationText = durText,
                subInfo = area,
                statusBadge = when (status) {
                    "1", "normal", "NORMAL", "true" -> "有效计次"
                    "0", "invalid" -> "未计次"
                    else -> status
                }
            )
        }
        return out
    }
    if (cardsArr != null) {
        for (i in 0 until cardsArr.length()) {
            val c = cardsArr.optJSONObject(i) ?: continue
            val t = c.optString("title").trim()
            val body = c.optString("text").trim()
            if (t.isEmpty() && body.isEmpty()) continue
            out += RunningRecordItemUi(
                title = t.ifEmpty { "跑步记录 #${i + 1}" },
                distanceText = "",
                durationText = "",
                subInfo = body.replace('\n', ' '),
                statusBadge = "记录"
            )
        }
    }
    return out
}

private fun launchBudaoLepaoOrWeb(context: Context, openInAppH5: () -> Unit) {
    val intent = context.packageManager.getLaunchIntentForPackage("com.lptiyu.tanke")
    if (intent != null && runCatching {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.isSuccess
    ) return
    openInAppH5()
}

internal enum class RunningSubTab(val label: String) {
    RECORDS("跑步明细"),
    RULES("计分与打卡规则")
}

@Composable
internal fun RunningHubScreen(
    data: CampusData,
    ink: Color,
    backLabel: String = "返回校园",
    initialTab: RunningSubTab = RunningSubTab.RECORDS,
    openExemption: () -> Unit,
    openSportsGrades: () -> Unit,
    openFitness: () -> Unit,
    back: () -> Unit
) {
    val context = LocalContext.current
    val look = LocalLook.current
    val dark = look.dark
    val graduate = LocalAccountKey.current.endsWith(":graduate")
    var reload by remember { mutableIntStateOf(0) }
    var terms by remember { mutableStateOf<List<RunningTermOption>>(emptyList()) }
    var selectedTermId by rememberSaveable { mutableStateOf<String?>(null) }
    var summary by remember { mutableStateOf<RunningSummaryUi?>(null) }
    var records by remember { mutableStateOf<List<RunningRecordItemUi>>(emptyList()) }
    var recordPage by remember { mutableIntStateOf(1) }
    var hasMoreRecords by remember { mutableStateOf(false) }
    var loadingMoreRecords by remember { mutableStateOf(false) }
    var rulesLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var problem by remember { mutableStateOf<String?>(null) }
    var subTab by rememberSaveable(initialTab) { mutableStateOf(initialTab) }
    var h5Target by remember { mutableStateOf<String?>(null) }
    var openingH5 by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun openSportsH5() {
        if (openingH5) return
        openingH5 = true
        scope.launch {
            try {
                val reply = runCatching {
                    data.operation("sportsH5", JSONObject(), force = true)
                }.getOrNull()
                val url = reply?.takeIf { it.optString("status") == "ok" }
                    ?.optString("url")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: SPORTS_SSO_H5_URL
                h5Target = url
            } finally {
                openingH5 = false
            }
        }
    }

    // 1. Load terms + rules
    LaunchedEffect(data, reload) {
        loading = true
        problem = null
        try {
            coroutineScope {
                val termsDeferred = async { data.operation("runningTerms", JSONObject(), force = reload > 0) }
                val rulesDeferred = async { data.operation("runningRules", JSONObject(), force = reload > 0) }
                val termsReply = termsDeferred.await()
                val rulesReply = rulesDeferred.await()
                val rawRuleStr = rulesReply.optString("data").takeIf { rulesReply.optString("status") == "ok" }
                rulesLines = sanitizeRunningRulesText(rawRuleStr)

                if (termsReply.optString("status") != "ok") {
                    problem = runningProblem(termsReply)
                    loading = false
                    return@coroutineScope
                }
                val arr = termsReply.optJSONArray("data")
                val seenNames = linkedSetOf<String>()
                val loadedTerms = buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val id = obj.optString("id").trim()
                            if (id.isNotEmpty()) {
                                val name = obj.optString("name").trim().ifEmpty { "学期 $id" }
                                if (seenNames.add(name)) {
                                    add(RunningTermOption(id, name))
                                }
                            }
                        }
                    }
                }
                terms = loadedTerms
                if (loadedTerms.isNotEmpty() && loadedTerms.none { it.id == selectedTermId }) {
                    selectedTermId = loadedTerms.first().id
                } else if (loadedTerms.isEmpty()) {
                    summary = parseRunningSummary(null)
                    records = emptyList()
                    loading = false
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            problem = messageFor("Unavailable")
            loading = false
        }
    }

    // 2. Load score + first page of records whenever selectedTermId changes
    LaunchedEffect(data, selectedTermId, reload) {
        val termId = selectedTermId ?: return@LaunchedEffect
        loading = true
        problem = null
        recordPage = 1
        try {
            coroutineScope {
                val scoreDef = async {
                    data.operation("runningScore", JSONObject().put("term", termId), force = reload > 0)
                }
                val recDef = async {
                    data.operation("runningRecords", JSONObject().put("term", termId).put("page", 1), force = reload > 0)
                }
                val scoreReply = scoreDef.await()
                val recReply = recDef.await()

                if (scoreReply.optString("status") == "ok") {
                    summary = parseRunningSummary(scoreReply.optJSONObject("data"))
                } else {
                    problem = runningProblem(scoreReply)
                }

                if (recReply.optString("status") == "ok") {
                    val parsed = parseRunningRecordRows(recReply)
                    records = parsed
                    hasMoreRecords = parsed.size >= 10
                } else {
                    records = emptyList()
                    hasMoreRecords = false
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            problem = messageFor("Unavailable")
        } finally {
            loading = false
        }
    }

    LaunchedEffect(loadingMoreRecords) {
        if (!loadingMoreRecords) return@LaunchedEffect
        val termId = selectedTermId ?: run {
            loadingMoreRecords = false
            return@LaunchedEffect
        }
        val next = recordPage + 1
        try {
            val reply = data.operation("runningRecords", JSONObject().put("term", termId).put("page", next), force = true)
            if (reply.optString("status") == "ok") {
                val batch = parseRunningRecordRows(reply)
                if (batch.isEmpty()) {
                    hasMoreRecords = false
                } else {
                    recordPage = next
                    records = records + batch
                    hasMoreRecords = batch.size >= 10
                }
            } else {
                hasMoreRecords = false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            hasMoreRecords = false
        } finally {
            loadingMoreRecords = false
        }
    }

    val emerald = if (dark) Color(0xFF47E0B8) else Color(0xFF129A77)
    val skyBlue = if (dark) Color(0xFF63A8FF) else Color(0xFF1E6AE1)
    val amber = if (dark) Color(0xFFFFC15E) else Color(0xFFD9831A)

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LauncherIconButton(back, Modifier.skinPill()) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, backLabel, tint = profileInk)
            }
            Column(Modifier.weight(1f)) {
                Text("校园跑 · 智慧体育", color = ink, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text("乐跑达标进度、晨跑明细与打卡平台", color = ink.copy(alpha = 0.78f), fontSize = 12.sp)
            }
            LauncherIconButton({ reload++ }, Modifier.skinPill(), enabled = !loading) {
                Icon(Icons.Rounded.Refresh, "刷新", tint = look.accent)
            }
        }

        if (terms.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                terms.take(6).forEach { term ->
                    val selected = term.id == selectedTermId
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(if (selected) emerald else look.mist.copy(alpha = 0.75f))
                            .clickable { selectedTermId = term.id }
                            .padding(horizontal = 13.dp, vertical = 7.dp)
                    ) {
                        Text(
                            term.name,
                            color = if (selected) Color.White else profileInk,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }

        if (loading) {
            LinearProgressIndicator(
                Modifier.fillMaxWidth(),
                color = emerald,
                trackColor = look.mist
            )
        }

        val errorOnly = !loading && problem != null && summary == null && records.isEmpty()
        if (errorOnly) {
            LauncherCard {
                Column(
                    Modifier.fillMaxWidth().skinPanel(strong = true).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.CloudOff, null, tint = look.accent, modifier = Modifier.size(34.dp))
                    Text("暂时无法读取校园跑数据", color = profileInk, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(problem.orEmpty(), color = profileMuted, fontSize = 13.sp)
                    LauncherTextButton({ reload++ }) { Text("重试") }
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {
            if (problem != null) {
                item {
                    LauncherCard {
                        Row(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(problem.orEmpty(), Modifier.weight(1f), color = profileInk, fontSize = 13.sp)
                            LauncherTextButton({ reload++ }, enabled = !loading) { Text("重试") }
                        }
                    }
                }
            }

            // Hero Progress Dashboard Card
            item {
                val uiSummary = summary ?: parseRunningSummary(null)
                val targetGoal: Int? = if (graduate) null else 40
                val ratio = targetGoal?.let {
                    (uiSummary.totalCount.toFloat() / it.toFloat()).coerceIn(0f, 1f)
                } ?: if (uiSummary.totalCount > 0) 1f else 0f
                val animatedRatio by animateFloatAsState(
                    targetValue = ratio,
                    animationSpec = tween(durationMillis = 650),
                    label = "run_arc"
                )

                Column(
                    Modifier
                        .fillMaxWidth()
                        .skinPanel(strong = true)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // Circular Gauge Ring
                        Box(
                            Modifier.size(124.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            val trackColor = emerald.copy(alpha = if (dark) 0.18f else 0.13f)
                            Canvas(Modifier.fillMaxSize().padding(8.dp)) {
                                val stroke = 11.dp.toPx()
                                val diameter = size.minDimension - stroke
                                val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
                                val arcSize = Size(diameter, diameter)
                                drawArc(
                                    color = trackColor,
                                    startAngle = 135f,
                                    sweepAngle = 270f,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                                )
                                if (animatedRatio > 0f) {
                                    drawArc(
                                        brush = Brush.linearGradient(
                                            colors = listOf(emerald, skyBlue),
                                            start = Offset(0f, size.height),
                                            end = Offset(size.width, 0f)
                                        ),
                                        startAngle = 135f,
                                        sweepAngle = 270f * animatedRatio,
                                        useCenter = false,
                                        topLeft = topLeft,
                                        size = arcSize,
                                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                                    )
                                }
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("有效总次数", color = profileMuted, fontSize = 11.sp)
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text(
                                        "${uiSummary.totalCount}",
                                        color = profileInk,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 30.sp,
                                        lineHeight = 34.sp
                                    )
                                    Text(
                                        " 次",
                                        color = profileMuted,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(bottom = 4.dp)
                                    )
                                }
                                val validScore = uiSummary.scoreText?.takeIf { s ->
                                    s.any(Char::isDigit)
                                }
                                val ringCaption = when {
                                    validScore != null -> "当前 $validScore 分"
                                    targetGoal != null && uiSummary.totalCount >= targetGoal -> "已达标 ✓"
                                    targetGoal != null -> "进度 ${uiSummary.totalCount}/$targetGoal"
                                    else -> String.format(Locale.US, "%.2f km", uiSummary.totalDistanceKm)
                                }
                                Text(
                                    ringCaption,
                                    color = emerald,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // Right 2x2 KPI metrics
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RunningMetricTile(
                                    modifier = Modifier.weight(1f),
                                    label = "A类跑步",
                                    value = "${uiSummary.runACount} 次",
                                    sub = "含晨跑 ${uiSummary.morningCount} 次",
                                    accent = emerald,
                                    dark = dark
                                )
                                RunningMetricTile(
                                    modifier = Modifier.weight(1f),
                                    label = "B类活动",
                                    value = "${uiSummary.activityBCount} 次",
                                    sub = String.format(Locale.US, "%.1f 公里", uiSummary.activityBDistanceKm),
                                    accent = amber,
                                    dark = dark
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RunningMetricTile(
                                    modifier = Modifier.weight(1f),
                                    label = "有效总里程",
                                    value = String.format(Locale.US, "%.2f km", uiSummary.totalDistanceKm),
                                    sub = String.format(Locale.US, "晨跑 %.2f km", uiSummary.morningDistanceKm),
                                    accent = skyBlue,
                                    dark = dark
                                )
                                RunningMetricTile(
                                    modifier = Modifier.weight(1f),
                                    label = "累计有效时长",
                                    value = uiSummary.durationText,
                                    sub = targetGoal?.let { "公开满分参考 $it 次" } ?: "研究生体育研修",
                                    accent = look.accent,
                                    dark = dark
                                )
                            }
                        }
                    }

                    // Primary Check-in / Platform Launch Row
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            Modifier
                                .weight(1.35f)
                                .clip(CircleShape)
                                .background(emerald)
                                .clickable(enabled = !openingH5) { openSportsH5() }
                                .padding(vertical = 11.dp, horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.DirectionsRun,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    if (openingH5) "正在打开乐跑平台…" else "去打卡 · 乐跑平台",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    maxLines = 1
                                )
                            }
                        }

                        Box(
                            Modifier
                                .weight(0.85f)
                                .clip(CircleShape)
                                .background(look.mist)
                                .clickable {
                                    launchBudaoLepaoOrWeb(context) { openSportsH5() }
                                }
                                .padding(vertical = 11.dp, horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.PhoneAndroid,
                                    contentDescription = null,
                                    tint = look.accent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    "步道乐跑 App",
                                    color = look.accent,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    // Quick shortcuts to PE Grade / Fitness / Exemption
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QuickSportChip(Modifier.weight(1f), "体育课成绩", Icons.Rounded.EmojiEvents, openSportsGrades)
                        QuickSportChip(Modifier.weight(1f), "体测成绩", Icons.Rounded.MonitorHeart, openFitness)
                        QuickSportChip(Modifier.weight(1f), "免跑申请", Icons.Rounded.AssignmentLate, openExemption)
                    }
                }
            }

            // Sub-tab switcher: 跑步明细 | 计分与打卡规则
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .skinPanel(CircleShape, print = false)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    RunningSubTab.entries.forEach { tab ->
                        val active = subTab == tab
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .then(if (active) Modifier.background(look.accent, CircleShape) else Modifier)
                                .clickable { subTab = tab }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                tab.label,
                                color = if (active) look.onAccent else profileInk.copy(alpha = 0.8f),
                                fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }

            if (subTab == RunningSubTab.RECORDS) {
                if (records.isEmpty() && !loading) {
                    item {
                        LauncherCard {
                            Column(
                                Modifier.fillMaxWidth().padding(22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.DirectionsRun,
                                    null,
                                    tint = profileMuted.copy(alpha = 0.6f),
                                    modifier = Modifier.size(32.dp)
                                )
                                Text("本学期暂无乐跑打卡记录", fontWeight = FontWeight.SemiBold, color = profileInk)
                                Text(
                                    "点击上方「去打卡 · 乐跑平台」可拉起步道乐跑或进入学校智慧体育页面查看场地打卡点。",
                                    color = profileMuted,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                } else {
                    items(records) { rec ->
                        LauncherCard {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(emerald.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.DirectionsRun,
                                        null,
                                        tint = emerald,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(rec.title, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = profileInk)
                                    val paceText = remember(rec.distanceText, rec.durationText) {
                                        val km = Regex("""([0-9]+(?:\.[0-9]+)?)""").find(rec.distanceText)?.groupValues?.get(1)?.toDoubleOrNull()
                                        val parts = rec.durationText.split(":").mapNotNull { it.trim().toIntOrNull() }
                                        val totalSec = when (parts.size) {
                                            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
                                            2 -> parts[0] * 60 + parts[1]
                                            else -> 0
                                        }
                                        if (km != null && km >= 0.2 && totalSec > 0) {
                                            val secPerKm = (totalSec / km).toInt()
                                            val m = secPerKm / 60
                                            val s = secPerKm % 60
                                            if (m in 2..20) String.format(Locale.US, "配速 %d'%02d\"/km", m, s) else ""
                                        } else ""
                                    }
                                    val meta = listOf(rec.distanceText, rec.durationText, paceText, rec.subInfo)
                                        .filter { it.isNotBlank() }
                                        .joinToString(" · ")
                                    if (meta.isNotEmpty()) {
                                        Text(
                                            meta,
                                            color = profileMuted,
                                            fontSize = 12.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(emerald.copy(alpha = 0.14f))
                                        .padding(horizontal = 9.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        rec.statusBadge,
                                        color = emerald,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                    if (hasMoreRecords) {
                        item {
                            LauncherOutlinedButton(
                                onClick = { loadingMoreRecords = true },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !loadingMoreRecords
                            ) {
                                Text(if (loadingMoreRecords) "正在加载更多跑步记录…" else "加载更多跑步记录")
                            }
                        }
                    }
                }
            } else {
                item {
                    LauncherCard {
                        Column(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.Verified, null, tint = emerald, modifier = Modifier.size(19.dp))
                                Text(
                                    "西安交通大学课外体育锻炼（乐跑）规则",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = profileInk
                                )
                            }
                            Text(
                                if (graduate) "研究生体育研修规则以研究生院、体育中心通知为准。"
                                else "本科生公开规则摘要，具体以体育中心本学期通知及乐跑平台为准。",
                                color = profileMuted,
                                fontSize = 12.sp
                            )
                            rulesLines.forEachIndexed { idx, line ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Box(
                                        Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(emerald.copy(alpha = 0.15f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            "${idx + 1}",
                                            color = emerald,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        line,
                                        color = profileInk.copy(alpha = 0.9f),
                                        fontSize = 13.sp,
                                        lineHeight = 19.sp,
                                        modifier = Modifier.weight(1f)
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

    h5Target?.let { url ->
        CampusWebPortalDialog(
            target = InAppWebTarget(
                title = "交大智慧体育 · 乐跑平台",
                subtitle = "应用内打开 · 首次可在此登录并保持会话",
                url = url
            ),
            onDismiss = {
                h5Target = null
                reload++
            }
        )
    }
}

@Composable
private fun RunningMetricTile(
    modifier: Modifier,
    label: String,
    value: String,
    sub: String,
    accent: Color,
    dark: Boolean
) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = if (dark) 0.15f else 0.09f))
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Text(label, color = profileMuted, fontSize = 10.sp, maxLines = 1)
        Text(value, color = profileInk, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
        Text(sub, color = accent, fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun QuickSportChip(
    modifier: Modifier,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    val look = LocalLook.current
    Row(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(look.mist.copy(alpha = 0.7f))
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, tint = look.accent, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = profileInk, maxLines = 1)
    }
}
