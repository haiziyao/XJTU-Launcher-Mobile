package cn.xjtu.launcher.feature.campus

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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

internal data class SportsCourseInfoUi(
    val courseId: String,
    val name: String,
    val teacher: String,
    val term: String,
    val time: String,
    val place: String,
    val status: String
)

internal data class SportsScoreItemUi(
    val name: String,
    val originalScore: String,
    val weight: String,
    val score: String
)

internal data class SportsCourseGradeUi(
    val courseId: String,
    val courseName: String,
    val totalScore: String?,
    val grade: String?,
    val items: List<SportsScoreItemUi>
)

internal data class SportsHomeworkItemUi(
    val name: String,
    val endTime: String,
    val status: String
)

internal fun parseSportsCourses(reply: JSONObject): List<SportsCourseInfoUi> {
    val arr = reply.optJSONArray("data") ?: return emptyList()
    return buildList {
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val name = row.optString("name").trim()
            val id = row.optString("course_id").trim()
            if (name.isEmpty() && id.isEmpty()) continue
            add(
                SportsCourseInfoUi(
                    courseId = id,
                    name = name.ifEmpty { "体育课程 #$id" },
                    teacher = row.optString("teacher").trim(),
                    term = row.optString("term").trim(),
                    time = row.optString("time").trim(),
                    place = row.optString("place").trim(),
                    status = row.optString("status").trim()
                )
            )
        }
    }
}

internal fun parseSportsGrades(reply: JSONObject): List<SportsCourseGradeUi> {
    val arr = reply.optJSONArray("data") ?: return emptyList()
    return buildList {
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val itemsArr = row.optJSONArray("items")
            val scoreItems = buildList {
                if (itemsArr != null) {
                    for (j in 0 until itemsArr.length()) {
                        val it = itemsArr.optJSONObject(j) ?: continue
                        val sName = it.optString("name").trim().ifEmpty { "分项 ${j + 1}" }
                        val orig = it.optString("original_score").trim().takeIf { v -> v != "null" }.orEmpty()
                        val wt = it.optString("weight").trim().takeIf { v -> v != "null" }.orEmpty()
                        val sc = it.optString("score").trim().takeIf { v -> v != "null" }.orEmpty()
                        add(SportsScoreItemUi(sName, orig, wt, sc))
                    }
                }
            }
            add(
                SportsCourseGradeUi(
                    courseId = row.optString("course_id").trim().takeIf { it != "null" }.orEmpty(),
                    courseName = row.optString("name").trim().takeIf { it != "null" }.orEmpty().ifEmpty { "体育课成绩" },
                    totalScore = row.optString("total_score").trim().takeIf { it.isNotEmpty() && it != "null" },
                    grade = row.optString("grade").trim().takeIf { it.isNotEmpty() && it != "null" },
                    items = scoreItems
                )
            )
        }
    }
}

private fun parseSportsStudentSummary(reply: JSONObject): List<Pair<String, String>> {
    val obj = reply.optJSONObject("data") ?: return emptyList()
    val fields = listOf(
        "name" to "姓名",
        "class_name" to "班级/场次",
        "grade" to "年级",
        "course_name" to "课程",
        "school" to "学院"
    )
    return fields.mapNotNull { (k, label) ->
        val v = obj.optString(k).trim().takeIf { it.isNotEmpty() && it != "null" } ?: return@mapNotNull null
        label to v
    }
}

private fun parseSportsHomework(reply: JSONObject): List<SportsHomeworkItemUi> {
    val arr = reply.optJSONArray("data") ?: return emptyList()
    return buildList {
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val name = row.optString("name").trim()
            if (name.isEmpty()) continue
            add(
                SportsHomeworkItemUi(
                    name = name,
                    endTime = row.optString("end_time").trim().takeIf { it != "null" }.orEmpty(),
                    status = row.optString("time_status").trim().takeIf { it != "null" }.orEmpty()
                )
            )
        }
    }
}

@Composable
internal fun SportsCourseScreen(
    data: CampusData,
    ink: Color,
    backLabel: String = "返回",
    onOpenRunning: () -> Unit,
    onOpenFitness: () -> Unit,
    back: () -> Unit
) {
    val look = LocalLook.current
    val dark = look.dark
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var problem by remember { mutableStateOf<String?>(null) }

    var courses by remember { mutableStateOf<List<SportsCourseInfoUi>>(emptyList()) }
    var grades by remember { mutableStateOf<List<SportsCourseGradeUi>>(emptyList()) }
    var studentPairs by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var homework by remember { mutableStateOf<List<SportsHomeworkItemUi>>(emptyList()) }
    var h5Target by remember { mutableStateOf<String?>(null) }
    var openingH5 by remember { mutableStateOf(false) }

    // Also pull any published PE courses from jwxt grades already loaded locally
    val jwxtPeGrades = remember(data.rows("grades")) {
        data.rows("grades").filter { row ->
            "体育" in row.title
        }
    }

    LaunchedEffect(data, reload) {
        loading = true
        problem = null
        try {
            coroutineScope {
                val cDef = async { runCatching { data.operation("sportsMyCourses", JSONObject(), force = reload > 0) }.getOrNull() }
                val gDef = async { runCatching { data.operation("sportsGrades", JSONObject(), force = reload > 0) }.getOrNull() }
                val sDef = async { runCatching { data.operation("sportsStudent", JSONObject(), force = reload > 0) }.getOrNull() }

                val cReply = cDef.await()
                val gReply = gDef.await()
                val sReply = sDef.await()

                val loadedCourses = if (cReply?.optString("status") == "ok") parseSportsCourses(cReply) else emptyList()
                val loadedGrades = if (gReply?.optString("status") == "ok") parseSportsGrades(gReply) else emptyList()
                val loadedStudent = if (sReply?.optString("status") == "ok") parseSportsStudentSummary(sReply) else emptyList()

                courses = loadedCourses
                grades = loadedGrades
                studentPairs = loadedStudent

                if (cReply?.optString("status") != "ok" && gReply?.optString("status") != "ok" && sReply?.optString("status") != "ok") {
                    problem = (gReply ?: sReply ?: cReply)?.let(::operationProblem) ?: messageFor("Unavailable")
                }

                val courseId = loadedCourses.firstOrNull { it.courseId.isNotEmpty() && it.courseId != "0" }?.courseId
                    ?: loadedGrades.firstOrNull { it.courseId.isNotEmpty() && it.courseId != "0" }?.courseId
                if (courseId != null) {
                    val wReply = runCatching {
                        data.operation("sportsWork", JSONObject().put("course", courseId), force = reload > 0)
                    }.getOrNull()
                    if (wReply?.optString("status") == "ok") {
                        homework = parseSportsHomework(wReply)
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            problem = messageFor("Unavailable")
        } finally {
            loading = false
        }
    }

    fun openSportsH5() {
        if (openingH5) return
        openingH5 = true
        scope.launch {
            try {
                val reply = runCatching { data.operation("sportsH5", JSONObject(), force = true) }.getOrNull()
                h5Target = reply?.takeIf { it.optString("status") == "ok" }
                    ?.optString("url")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: SPORTS_SSO_H5_URL
            } finally {
                openingH5 = false
            }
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
                Text("体育课与成绩", color = ink, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text("课程信息 · 成绩构成 · 作业一览", color = ink.copy(alpha = 0.72f), fontSize = 12.sp)
            }
            LauncherIconButton({ reload++ }, enabled = !loading) {
                Icon(Icons.Rounded.Refresh, "刷新", tint = ink)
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
            problem?.let { err ->
                item {
                    LauncherCard {
                        Row(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.Info, null, tint = Color(0xFFD68818), modifier = Modifier.size(20.dp))
                            Text(err, Modifier.weight(1f), color = profileInk, fontSize = 13.sp, lineHeight = 19.sp)
                            LauncherTextButton({ reload++ }) { Text("重试") }
                        }
                    }
                }
            }

            // Section 1: Enrolled PE Course Info + Student Profile
            if (courses.isNotEmpty() || studentPairs.isNotEmpty()) {
                item {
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
                                        listOf(look.accent.copy(alpha = if (dark) 0.14f else 0.08f), Color.Transparent)
                                    )
                                )
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (courses.isNotEmpty()) {
                                courses.forEachIndexed { idx, course ->
                                    if (idx > 0) HorizontalDivider(color = profileMuted.copy(alpha = 0.14f))
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Box(
                                            Modifier
                                                .size(40.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(look.accent.copy(alpha = 0.15f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Rounded.SportsBasketball, null, tint = look.accent, modifier = Modifier.size(22.dp))
                                        }
                                        Column(Modifier.weight(1f)) {
                                            Text(course.name, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = profileInk)
                                            val meta = listOf(course.teacher, course.place, course.time).filter(String::isNotEmpty).joinToString(" · ")
                                            if (meta.isNotEmpty()) {
                                                Text(meta, fontSize = 12.sp, color = profileMuted, maxLines = 2)
                                            }
                                        }
                                        if (course.term.isNotEmpty()) {
                                            Box(
                                                Modifier
                                                    .clip(CircleShape)
                                                    .background(look.mist)
                                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                            ) {
                                                Text(course.term, color = look.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Rounded.Badge, null, tint = look.accent, modifier = Modifier.size(20.dp))
                                    Text("体育档案信息", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = profileInk)
                                }
                            }

                            if (studentPairs.isNotEmpty()) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(look.mist.copy(alpha = if (dark) 0.45f else 0.7f))
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    studentPairs.take(3).forEach { (label, valText) ->
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(label, fontSize = 11.sp, color = profileMuted)
                                            Text(
                                                valText,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = profileInk,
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

            // Section 2: PE Course Scores (tyxylp)
            if (grades.isNotEmpty()) {
                items(grades) { gradeCard ->
                    SportsGradeBreakdownCard(gradeCard)
                }
            }

            // Section 2b: JWXT published PE course grades
            if (jwxtPeGrades.isNotEmpty()) {
                item {
                    Text("教务系统体育成绩", color = ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.height(6.dp))
                    LauncherCard {
                        Column(Modifier.fillMaxWidth()) {
                            jwxtPeGrades.forEachIndexed { idx, row ->
                                if (idx > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = profileMuted.copy(alpha = 0.12f))
                                Row(
                                    Modifier.fillMaxWidth().padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(row.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = profileInk)
                                        Text(row.subtitle, fontSize = 12.sp, color = profileMuted)
                                    }
                                    Text(
                                        row.value.orEmpty(),
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 20.sp,
                                        color = look.accent
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Empty state when no PE grades published yet
            if (!loading && grades.isEmpty() && jwxtPeGrades.isEmpty()) {
                item {
                    LauncherCard {
                        Column(
                            Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(look.accent.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.EmojiEvents, null, tint = look.accent, modifier = Modifier.size(28.dp))
                            }
                            Text(
                                "本学期体育课成绩暂未公布",
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = profileInk
                            )
                            Text(
                                "期末由体育中心统一登分，平时可先核对校园跑次数、体测达标情况或前往体育网页版查看详情。",
                                color = profileMuted,
                                fontSize = 13.sp,
                                lineHeight = 19.sp
                            )
                            Spacer(Modifier.height(2.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LauncherButton(
                                    onClick = onOpenRunning,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.DirectionsRun, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("校园跑进度", maxLines = 1)
                                }
                                LauncherOutlinedButton(
                                    onClick = { openSportsH5() },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (openingH5) "打开中…" else "网页核对", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            // Section 3: PE Homework
            if (homework.isNotEmpty()) {
                item {
                    Text("体育课作业", color = ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.height(6.dp))
                    LauncherCard {
                        Column(Modifier.fillMaxWidth()) {
                            homework.forEachIndexed { idx, hw ->
                                if (idx > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = profileMuted.copy(alpha = 0.12f))
                                Row(
                                    Modifier.fillMaxWidth().padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Rounded.Assignment, null, tint = look.accent, modifier = Modifier.size(20.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(hw.name, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = profileInk)
                                        if (hw.endTime.isNotEmpty()) {
                                            Text("截止：${hw.endTime}", fontSize = 12.sp, color = profileMuted)
                                        }
                                    }
                                    if (hw.status.isNotEmpty()) {
                                        Text(hw.status, fontSize = 11.sp, color = look.accent, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Quick jump to Fitness test report
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickSportChip(Modifier.weight(1f), "校园跑进度", Icons.AutoMirrored.Rounded.DirectionsRun, onOpenRunning)
                    QuickSportChip(Modifier.weight(1f), "体测报告", Icons.Rounded.MonitorHeart, onOpenFitness)
                }
            }
        }
    }

    h5Target?.let { url ->
        CampusWebPortalDialog(
            target = InAppWebTarget(
                title = "交大体育平台 · 成绩与课程",
                subtitle = "应用内查看官方体育课成绩页",
                url = url
            ),
            onDismiss = { h5Target = null }
        )
    }
}

@Composable
private fun SportsGradeBreakdownCard(card: SportsCourseGradeUi) {
    val look = LocalLook.current
    val dark = look.dark
    val scoreNum = card.totalScore?.toDoubleOrNull()
    val targetSweep = if (scoreNum != null) ((scoreNum / 100.0).coerceIn(0.0, 1.0)).toFloat() * 360f else 0f
    val animSweep by animateFloatAsState(targetSweep, tween(600), label = "peScoreRing")
    val ringColor = when {
        scoreNum == null -> look.accent
        scoreNum >= 90 -> if (dark) Color(0xFF4CE0B3) else Color(0xFF14946E)
        scoreNum >= 80 -> look.accent
        scoreNum >= 60 -> if (dark) Color(0xFF5FC7FF) else Color(0xFF1E7FB8)
        else -> if (dark) Color(0xFFFF8E7A) else Color(0xFFC94432)
    }

    LauncherCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.size(86.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize().padding(4.dp)) {
                        val stroke = 9.dp.toPx()
                        val d = size.minDimension - stroke
                        val topLeft = Offset((size.width - d) / 2f, (size.height - d) / 2f)
                        drawArc(
                            color = ringColor.copy(alpha = 0.16f),
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = Size(d, d),
                            style = Stroke(stroke, cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = ringColor,
                            startAngle = -90f,
                            sweepAngle = animSweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = Size(d, d),
                            style = Stroke(stroke, cap = StrokeCap.Round)
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            card.totalScore ?: "—",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = profileInk
                        )
                        Text("总评", fontSize = 10.sp, color = profileMuted)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(card.courseName, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = profileInk)
                    card.grade?.let { g ->
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(ringColor.copy(alpha = 0.15f))
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                        ) {
                            Text(g, color = ringColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text(
                        "含 ${card.items.size} 项评分构成",
                        color = profileMuted,
                        fontSize = 12.sp
                    )
                }
            }

            if (card.items.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    card.items.forEach { item ->
                        val ratio = item.score.toDoubleOrNull()?.let { (it / 100.0).coerceIn(0.0, 1.0).toFloat() }
                            ?: item.originalScore.toDoubleOrNull()?.let { (it / 100.0).coerceIn(0.0, 1.0).toFloat() }
                            ?: 0f
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(look.mist.copy(alpha = if (dark) 0.45f else 0.72f))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(item.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = profileInk, modifier = Modifier.weight(1f))
                                if (item.weight.isNotEmpty()) {
                                    Text("权重 ${item.weight}", fontSize = 11.sp, color = profileMuted)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(
                                    item.score.ifEmpty { item.originalScore.ifEmpty { "—" } },
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = ringColor
                                )
                            }
                            if (item.originalScore.isNotEmpty() && item.score.isNotEmpty() && item.originalScore != item.score) {
                                Text("原始成绩：${item.originalScore}", fontSize = 11.sp, color = profileMuted)
                            }
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(CircleShape)
                                    .background(ringColor.copy(alpha = 0.14f))
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(ratio)
                                        .fillMaxHeight()
                                        .clip(CircleShape)
                                        .background(ringColor)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
