package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.data.Record
import cn.xjtu.launcher.data.SimulatedCourse
import cn.xjtu.launcher.data.calculateGradeStats
import cn.xjtu.launcher.data.gradeRecordKey
import cn.xjtu.launcher.data.messageFor
import cn.xjtu.launcher.data.record
import cn.xjtu.launcher.data.syncLabel
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import cn.xjtu.launcher.diagnostics.Fault
import cn.xjtu.launcher.guides.PauseGuides
import cn.xjtu.launcher.guides.guideTarget
import kotlinx.coroutines.*
import org.json.JSONObject

private enum class AcademicSheet { Term, EvaluationTerm, More, Source }
private data class QueryRows(val rows: List<Record>, val updated: Long)

// Search hits and links from the academic catalog must use the same term picker
// and source confirmation as the main service. Reports render here, never re-open themselves.
@Composable
internal fun AcademicOperationPage(
    target: Destination, data: CampusData, ink: Color, back: () -> Unit, open: (String, JSONObject) -> Unit
) = key(data, target) {
    when (target.item.kind) {
        "credits", "evaluations" -> AcademicReport(target, data, ink, back, open)
        else -> AcademicHub(data, ink, LocalServiceMenu.current,
            if (target.item.kind == "termExams") Service.Exams else Service.Grades, "返回", back, open, target)
    }
}

private val Destination.academicTerm: String?
    get() = (initial.opt("term") as? String)?.trim()?.takeIf { it.isNotEmpty() }

private fun academicProblem(code: String, label: String, status: Int = 0) = when (code) {
    "Unsupported" -> "该身份暂不支持查询$label"
    "UnsupportedRoute" -> "当前登录线路不支持查询$label"
    "Rejected" -> "学校未受理本次查询，请核对学期和教务身份"
    "Parse" -> Fault.CampusParse.report()
    "Superseded", "CredentialsRequired", "SessionExpired" -> "请前往「我的」登录后重试"
    "Http" -> campusHttpProblem(status)
    "Network", "Unavailable", "Unexpected" -> Fault.Campus.report()
    else -> messageFor(code)
}

@Composable
internal fun AcademicHub(
    data: CampusData, ink: Color, menu: List<Operation>, initial: Service,
    backLabel: String, back: () -> Unit, open: (String, JSONObject) -> Unit, entry: Destination? = null
) = key(data, initial, entry) {
    val directMobile = entry?.item?.kind == "mobileGrades"
    val initialTerm = entry?.academicTerm
    val graduate = LocalAccountKey.current.endsWith(":graduate")
    var awaitingTerm by rememberSaveable { mutableStateOf(entry != null && !directMobile && initialTerm == null) }
    var awaitingSource by remember { mutableStateOf(directMobile) }
    val awaitingChoice = awaitingTerm || awaitingSource
    var tab by rememberSaveable { mutableStateOf(initial) }
    var term by rememberSaveable { mutableStateOf(initialTerm) }
    var allGrades by rememberSaveable { mutableStateOf(directMobile && initialTerm == null) }
    var currentTerm by remember { mutableStateOf<String?>(null) }
    var mobile by remember { mutableStateOf(false) }
    var mobileScope by remember { mutableStateOf(if (directMobile) initialTerm else null) }
    var sheet by remember { mutableStateOf(when {
        awaitingSource -> AcademicSheet.Source
        awaitingTerm -> AcademicSheet.Term
        else -> null
    }) }
    var selected by remember { mutableStateOf<Record?>(null) }
    val states = rememberSaveableStateHolder()
    val sources = remember { mutableStateMapOf<String, QueryRows>() }
    val grades = tab == Service.Grades
    val alternate = grades && mobile
    val kind = when {
        alternate -> "mobileGrades"
        term == null -> tab.kind
        grades -> "termGrades"
        else -> "termExams"
    }
    // Keep an explicit deep link scoped to the requested term. After an all-term
    // mobile read, switching filters reuses that result locally.
    val scopedMobile = alternate && mobileScope != null && term == mobileScope
    val specific = kind == "termGrades" || kind == "termExams" || scopedMobile
    val request = if (specific) "$kind:$term" else kind
    val primary = kind == tab.kind
    var refresh by remember(request) { mutableIntStateOf(0) }
    var loading by remember(request) { mutableStateOf(true) }
    var problem by remember(request) { mutableStateOf<String?>(null) }
    fun offered(id: String) = menu.any { it.kind == id && !it.write }

    LaunchedEffect(request, refresh, awaitingChoice) {
        if (awaitingChoice) return@LaunchedEffect
        loading = true
        problem = null
        val service = tab
        val message = if (alternate) "移动教务成绩" else service.label
        var http = 0
        try {
            val code = if (primary) {
                data.load(service.kind, interactive = true, force = refresh > 0)
            } else if (refresh == 0 && request in sources) null
            else {
                val params = JSONObject()
                if (specific) params.put("term", requireNotNull(term))
                val reply = data.operation(kind, params)
                http = reply.optInt("httpStatus")
                if (reply.optString("status") != "ok") reply.optString("code")
                else {
                    // Catalog queries use data, while the preloaded services use items.
                    val rows = withContext(Dispatchers.Default) {
                        reply.getJSONArray("data").objects().map { it.record(service.kind) }
                    }
                    ensureActive()
                    sources[request] = QueryRows(rows, System.currentTimeMillis())
                    null
                }
            }
            ensureActive()
            if (code != null) {
                if (code in setOf("SessionExpired", "CredentialsRequired", "Superseded", "IdentityConflict", "Unauthorized")) {
                    sources.clear()
                }
                problem = academicProblem(code, message, http)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            problem = Fault.CampusParse.report()
        } finally { loading = false }
    }

    // Do not hold back the first list or guess the current term from the latest posted score.
    val needTerm = currentTerm == null && !graduate && offered("term") && !loading && !awaitingChoice &&
        grades && term == null && !allGrades && problem == null && sheet == null
    LaunchedEffect(needTerm) {
        if (!needTerm) return@LaunchedEffect
        try {
            val result = data.operation("term", JSONObject())
            ensureActive()
            if (result.optString("status") == "ok") {
                currentTerm = (result.opt("data") as? String)?.trim()?.takeIf { it.isNotEmpty() }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The full list and explicit term selector remain available.
        }
    }
    val rows = if (primary) data.rows(tab.kind) else sources[request]?.rows.orEmpty()
    val filter = if (grades && !allGrades && (!specific || alternate)) term ?: currentTerm else null
    val visible = remember(rows, filter) { if (filter == null) rows else rows.filter { it.term == filter } }
    val period = term ?: if (grades && (allGrades || currentTerm == null)) "全部学期" else "本学期"
    val source = when {
        alternate -> "移动教务"
        grades -> "教务成绩"
        else -> "考试安排"
    }
    val look = LocalLook.current
    Column(Modifier.fillMaxSize().padding(horizontal = Spacing.page, vertical = Spacing.related)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
            LauncherIconButton(back, Modifier.skinPill()) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, backLabel, tint = profileInk)
            }
            Column(Modifier.weight(1f)) {
                Text("成绩与考试", color = ink, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (!landscape) Text(source + (sources[request]?.let { " · ${syncLabel(it.updated)} 更新" } ?: ""),
                    color = ink.copy(alpha = .84f), fontSize = 13.sp)
            }
            LauncherIconButton({ refresh++ }, Modifier.skinPill(), enabled = !loading) {
                Icon(Icons.Rounded.Refresh, "刷新${tab.label}", tint = look.accent)
            }
            if (menu.any { !it.write && it.kind in listOf("credits", "evaluations", "mobileGrades") }) {
                val moreGuide = if (alternate) Modifier.guideTarget("academic.mobile.1")
                    else Modifier.guideTarget("academic.services.1")
                LauncherIconButton({ sheet = AcademicSheet.More }, Modifier.skinPill().then(moreGuide)) {
                    Icon(Icons.Rounded.MoreHoriz, "更多教务服务", tint = profileInk)
                }
            }
        }
        val termGuide = Modifier.guideTarget(when {
            directMobile && alternate -> "campus.operation.mobileGrades.1"
            entry?.item?.kind == "termExams" && !grades -> "campus.operation.termExams.1"
            grades -> "academic.grades.1"
            else -> "academic.exams.1"
        })
        Row(Modifier.fillMaxWidth().padding(vertical = Spacing.related).then(termGuide).skinPanel(print = false)
            .padding(horizontal = Spacing.caption), verticalAlignment = Alignment.CenterVertically) {
            CampusFilter("成绩", grades) { tab = Service.Grades }
            CampusFilter("考试", !grades) { tab = Service.Exams }
            Row(Modifier.weight(1f).clip(rowShape).clickable { sheet = AcademicSheet.Term }
                .heightIn(min = 48.dp).padding(horizontal = Spacing.related),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                Text(period, Modifier.weight(1f, fill = false), color = look.accent,
                    fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Icon(Icons.Rounded.ExpandMore, "选择学期", tint = look.accent, modifier = Modifier.size(18.dp))
            }
        }
        if (loading && !awaitingChoice) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = Spacing.related), color = look.accent)
        problem?.let { reason ->
            LauncherCard {
                Row(Modifier.padding(Spacing.content), verticalAlignment = Alignment.CenterVertically) {
                    Text(reason + if (visible.isNotEmpty()) "，仍显示上次结果" else "", Modifier.weight(1f))
                    LauncherTextButton({ refresh++ }, enabled = !loading) { Text("重试") }
                }
            }
            Spacer(Modifier.height(Spacing.related))
        }
        if (awaitingChoice) return@Column
        if (visible.isEmpty()) {
            if (!loading && problem == null) LauncherCard {
                Text(if (grades) "${period}暂无成绩" else "${period}暂无考试安排", Modifier.padding(Spacing.action))
            }
        } else states.SaveableStateProvider("$request/$period") {
            if (grades) GradeList(visible) { selected = it }
            else AcademicAgenda(Service.Exams, visible, ink) { selected = it }
        }
    }
    selected?.let { RecordDetails(tab, it) { selected = null } }
    if (sheet != null || selected != null) PauseGuides()
    fun dismiss() { if (awaitingChoice) back() else sheet = null }
    when (sheet) {
        AcademicSheet.Term, AcademicSheet.EvaluationTerm -> {
            val evaluation = sheet == AcademicSheet.EvaluationTerm
            AcademicTermSheet(data, currentTerm, listOfNotNull(term) +
                sources.values.flatMap { source -> source.rows.mapNotNull { it.term } },
                allOption = grades && !evaluation, defaultExam = !grades && !evaluation,
                loadGrades = awaitingChoice || !grades || specific,
                lookupTerm = offered("term") && (!alternate || scopedMobile || evaluation),
                onCurrent = { currentTerm = it }, close = ::dismiss
            ) { id, allTerms ->
                if (evaluation) {
                    open("evaluations", JSONObject().put("term", requireNotNull(id)))
                } else {
                    term = id.takeUnless { !awaitingChoice && it == currentTerm }
                    allGrades = allTerms
                    if (term != mobileScope) mobileScope = null
                }
                awaitingTerm = false
                sheet = null
            }
        }
        AcademicSheet.More -> LauncherSheet("教务服务", { sheet = null }) {
            if (offered("credits")) AcademicChoice("学分与绩点", "教务系统 · 全部学期") {
                sheet = null
                open("credits", JSONObject())
            }
            if (offered("evaluations")) AcademicChoice("评教任务", term ?: currentTerm ?: "选择学期后查看") {
                val id = term ?: currentTerm
                if (id == null) sheet = AcademicSheet.EvaluationTerm
                else {
                    sheet = null
                    open("evaluations", JSONObject().put("term", id))
                }
            }
            if (mobile) AcademicChoice("切回教务成绩") {
                mobile = false
                tab = Service.Grades
                sheet = null
            } else if (offered("mobileGrades")) AcademicChoice("移动教务成绩", "备用来源 · 本科直连") {
                sheet = AcademicSheet.Source
            }
        }
        AcademicSheet.Source -> LauncherSheet("切换成绩来源", ::dismiss) {
            if (graduate) {
                Text("移动教务成绩仅支持本科生，请使用教务成绩。", color = profileMuted)
                LauncherButton(::dismiss, Modifier.fillMaxWidth()) { Text("返回") }
                return@LauncherSheet
            }
            Text("移动教务仅支持本科直连，需要单独授权。成绩单独展示，不计入教务系统的累计统计。", color = profileMuted)
            if (term != null) Text("所选学期 · $term", color = profileInk)
            LauncherButton({
                awaitingSource = false
                sheet = null
                tab = Service.Grades
                mobile = true
            }, Modifier.fillMaxWidth()) { Text("查询移动教务成绩") }
        }
        null -> Unit
    }
}

private val termCode = Regex("""[0-9]{4}-[0-9]{4}-[0-9]{1,2}""")

@Composable
private fun AcademicTermSheet(
    data: CampusData, current: String?, extraTerms: List<String>,
    allOption: Boolean, defaultExam: Boolean, loadGrades: Boolean, lookupTerm: Boolean,
    onCurrent: (String) -> Unit, close: () -> Unit, choose: (String?, Boolean) -> Unit
) {
    val owner = LocalAccountKey.current
    val terms = (data.rows("grades").mapNotNull { it.term } + extraTerms)
        .filter { it.isNotBlank() }.distinct().sortedDescending()
    LauncherSheet("选择学期", close) {
        var loading by remember { mutableStateOf(true) }
        var issue by remember { mutableStateOf<String?>(null) }
        var retry by remember { mutableIntStateOf(0) }
        var more by remember { mutableStateOf(false) }
        LaunchedEffect(retry) {
            loading = true
            issue = null
            try {
                if (lookupTerm && current == null && !owner.endsWith(":graduate")) {
                    val reply = data.operation("term", JSONObject())
                    ensureActive()
                    if (reply.optString("status") == "ok") {
                        (reply.opt("data") as? String)?.trim()?.takeIf { it.isNotEmpty() }?.let(onCurrent)
                    } else {
                        val code = reply.optString("code")
                        issue = academicProblem(code, "当前学期", reply.optInt("httpStatus"))
                        if (code in setOf("SessionExpired", "CredentialsRequired", "IdentityConflict", "Superseded")) return@LaunchedEffect
                    }
                }
                if (loadGrades && data.rows("grades").isEmpty()) {
                    data.load("grades", interactive = true)?.let { issue = academicProblem(it, "学期列表") }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                issue = Fault.CampusParse.report()
            } finally { loading = false }
        }
        if (current != null || defaultExam) AcademicChoice("本学期", current) { choose(current, false) }
        if (allOption) AcademicChoice("全部学期") { choose(null, true) }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        issue?.let {
            Text(it, color = profileMuted)
            LauncherTextButton({ retry++ }, enabled = !loading) { Text("重试") }
        }
        terms.filterNot { it == current }.forEach { id ->
            val label = if (termCode.matches(id) && id.substringAfterLast('-') in listOf("1", "2")) {
                id.substringBeforeLast('-') + " 学年 · 第 " + id.substringAfterLast('-') + " 学期"
            } else id
            AcademicChoice(label, id.takeUnless { it == label }) { choose(id, false) }
        }
        if (more) {
            OtherAcademicTerms(data, owner.endsWith(":undergrad"), terms + listOfNotNull(current)) {
                choose(it, false)
            }
        } else LauncherTextButton({ more = true }, enabled = !loading) { Text("更多学期") }
    }
}

// An exam or evaluation may precede the first grade of the term. Only on request,
// use published teaching terms for a verified undergraduate, never guess a school ID from dates.
@Composable
private fun OtherAcademicTerms(
    data: CampusData, undergraduate: Boolean, known: List<String>, choose: (String) -> Unit
) {
    var manual by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    if (undergraduate) {
        var retry by remember { mutableIntStateOf(0) }
        var loading by remember { mutableStateOf(true) }
        var issue by remember { mutableStateOf<String?>(null) }
        var terms by remember { mutableStateOf(emptyList<Pair<String, String>>()) }
        var limit by remember { mutableIntStateOf(8) }
        LaunchedEffect(retry) {
            loading = true
            issue = null
            try {
                val reply = data.tools.selection(JSONObject().put("action", "terms").put("force", retry > 0))
                ensureActive()
                if (reply.optString("status") != "ok") {
                    issue = academicProblem(reply.optString("code"), "教学学期", reply.optInt("httpStatus"))
                } else terms = reply.getJSONObject("data").getJSONArray("terms").objects().map { row ->
                    val id = row.getString("term").also { require(termCode.matches(it)) }
                    id to row.getString("name").ifBlank { id }
                }.distinctBy { it.first }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                issue = Fault.CampusParse.report()
            } finally { loading = false }
        }
        val other = terms.filterNot { it.first in known }
        when {
            loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            issue != null -> {
                Text(issue.orEmpty(), color = profileMuted)
                LauncherTextButton({ retry++ }) { Text("重新读取学期") }
            }
            other.isEmpty() -> Text("学校暂未公布其他教学学期", color = profileMuted)
            else -> {
                Text("其他教学学期", color = profileMuted)
                other.take(limit).forEach { (id, name) ->
                    AcademicChoice(name, id.takeIf { it != name }) { choose(id) }
                }
                if (limit < other.size) LauncherTextButton({ limit += 8 }) { Text("更早的学期") }
            }
        }
    }
    // Unpublished or graduate terms may be absent from both catalogs.
    if (manual) {
        OutlinedTextField(code, { code = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("教务学期代码") }, placeholder = { Text("例如 2025-2026-1") })
        LauncherButton({ choose(code.trim()) }, Modifier.fillMaxWidth(), enabled = code.isNotBlank()) {
            Text("查看该学期")
        }
    } else LauncherTextButton({ manual = true }) { Text("补充未列出的学期") }
}

@Composable
private fun AcademicReport(
    target: Destination, data: CampusData, ink: Color, back: () -> Unit, open: (String, JSONObject) -> Unit
) {
    val evaluation = target.item.kind == "evaluations"
    var term by rememberSaveable { mutableStateOf(target.academicTerm) }
    var current by remember { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf(evaluation && term == null) }
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember(term) { mutableStateOf(true) }
    var problem by remember(term) { mutableStateOf<String?>(null) }
    var summary by remember(term) { mutableStateOf<JSONObject?>(null) }
    var cards by remember(term) { mutableStateOf(emptyList<JSONObject>()) }
    val awaiting = evaluation && term == null
    val graduate = LocalAccountKey.current.endsWith(":graduate")
    LaunchedEffect(term, refresh) {
        if (awaiting) return@LaunchedEffect
        loading = true
        problem = null
        try {
            if (graduate && !evaluation) {
                problem = "当前身份暂不支持查询学分与绩点"
                return@LaunchedEffect
            }
            val params = JSONObject()
            if (evaluation) params.put("term", requireNotNull(term))
            val reply = data.operation(target.item.kind, params)
            ensureActive()
            if (reply.optString("status") != "ok") {
                summary = null
                cards = emptyList()
                problem = academicProblem(reply.optString("code"), target.item.title, reply.optInt("httpStatus"))
            } else if (evaluation) {
                cards = reply.getJSONArray("cards").objects()
            } else {
                summary = reply.getJSONObject("data").also { require(it.has("earned")) }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            problem = Fault.CampusParse.report()
        } finally { loading = false }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = Spacing.page, vertical = Spacing.related),
        verticalArrangement = Arrangement.spacedBy(Spacing.related)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
            LauncherIconButton(back, Modifier.skinPill()) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = profileInk)
            }
            Column(Modifier.weight(1f)) {
                Text(target.item.title, color = ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                if (!evaluation) Text("教务系统 · 全部学期", color = ink.copy(alpha = .84f), fontSize = 13.sp)
            }
            LauncherIconButton({ refresh++ }, Modifier.skinPill(), enabled = !loading && (evaluation || !graduate)) {
                Icon(Icons.Rounded.Refresh, "刷新" + target.item.title, tint = LocalLook.current.accent)
            }
        }
        if (evaluation) Row(Modifier.fillMaxWidth().skinPanel(print = false)
            .guideTarget("campus.operation.evaluations.1").clickable { choosing = true }
            .heightIn(min = 48.dp).padding(horizontal = Spacing.content), verticalAlignment = Alignment.CenterVertically) {
            Text("评教学期", color = profileMuted, fontSize = 13.sp)
            Text(term.orEmpty(), Modifier.weight(1f).padding(horizontal = Spacing.related),
                color = profileInk, fontWeight = FontWeight.SemiBold)
            Icon(Icons.Rounded.ExpandMore, "选择学期", tint = LocalLook.current.accent)
        }
        if (loading && !awaiting) LinearProgressIndicator(Modifier.fillMaxWidth())
        key(term) {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Spacing.related)) {
                problem?.let { message ->
                    item {
                        LauncherCard {
                            Row(Modifier.padding(Spacing.content), verticalAlignment = Alignment.CenterVertically) {
                                Text(message, Modifier.weight(1f))
                                if (evaluation || !graduate) LauncherTextButton({ refresh++ }, enabled = !loading) { Text("重试") }
                            }
                        }
                    }
                }
                if (problem == null) {
                    if (evaluation && !loading && cards.isEmpty()) item {
                        LauncherCard { Text("该学期暂无评教任务", Modifier.padding(Spacing.page)) }
                    }
                    summary?.let { report -> item { CreditSummary(report) } }
                    itemsIndexed(cards) { _, card -> OperationResultCard(card, open) }
                }
            }
        }
    }
    if (choosing) {
        PauseGuides()
        AcademicTermSheet(data, current, listOfNotNull(term), allOption = false, defaultExam = false,
            loadGrades = true, lookupTerm = true, onCurrent = { current = it },
            close = { if (awaiting) back() else choosing = false }
        ) { id, _ ->
            term = requireNotNull(id)
            choosing = false
        }
    }
}

@Composable
private fun CreditSummary(summary: JSONObject) {
    val fields = listOf("earned" to "已获学分", "gpa" to "累计绩点", "mean" to "加权均分",
        "gpaCredits" to "计入绩点的学分", "gradedCredits" to "计入均分的学分", "incomplete" to "待出分")
    LauncherCard {
        Column(Modifier.fillMaxWidth().padding(Spacing.page)) {
            fields.forEachIndexed { index, (key, label) ->
                if (index == 3) HorizontalDivider(Modifier.padding(vertical = Spacing.related), color = profileMuted.copy(.15f))
                val primary = index < 3
                val guide = if (index == 0) Modifier.guideTarget("campus.operation.credits.1") else Modifier
                Row(guide.fillMaxWidth().padding(vertical = Spacing.related), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.content)) {
                    Text(label, Modifier.weight(1f), color = if (primary) profileInk else profileMuted)
                    Text(if (summary.isNull(key)) "—" else summary.optString(key),
                        color = if (primary) LocalLook.current.accent else profileInk,
                        fontSize = if (primary) 19.sp else 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun AcademicChoice(label: String, note: String? = null, choose: () -> Unit) {
    Row(Modifier.fillMaxWidth().skinPanel(print = false).clickable(onClick = choose)
        .heightIn(min = 50.dp).padding(Spacing.content), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = profileInk, fontWeight = FontWeight.SemiBold)
            if (note != null) Text(note, fontSize = 13.sp, color = profileMuted)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = profileMuted)
    }
}

@Composable
private fun GradeList(rows: List<Record>, detail: (Record) -> Unit) {
    var simulating by rememberSaveable { mutableStateOf(false) }
    var excludedKeys by remember(rows) { mutableStateOf(emptySet<String>()) }
    var simulatedCourses by remember { mutableStateOf(emptyList<SimulatedCourse>()) }
    var showAddSimDialog by remember { mutableStateOf(false) }

    val baselineStats = remember(rows) { calculateGradeStats(rows) }
    val activeStats = remember(rows, simulating, excludedKeys, simulatedCourses) {
        if (simulating) calculateGradeStats(rows, excludedKeys, simulatedCourses) else baselineStats
    }
    val showSummary = baselineStats.gpa != null || baselineStats.earnedCredits > 0.0 || simulating

    LazyColumn(Modifier.fillMaxSize()) {
        if (showSummary) {
            item(key = "gpa-simulator-summary") {
                GradesSummaryCard(
                    baseline = baselineStats,
                    active = activeStats,
                    simulating = simulating,
                    excludedCount = excludedKeys.size,
                    simulatedCourses = simulatedCourses,
                    onToggleSimulate = {
                        simulating = !simulating
                        if (!simulating) {
                            excludedKeys = emptySet()
                            simulatedCourses = emptyList()
                        }
                    },
                    onAddSimulated = { showAddSimDialog = true },
                    onRemoveSimulated = { id -> simulatedCourses = simulatedCourses.filterNot { it.id == id } },
                    onResetSimulation = {
                        excludedKeys = emptySet()
                        simulatedCourses = emptyList()
                    }
                )
                Spacer(Modifier.height(Spacing.related))
            }
        }
        itemsIndexed(rows) { index, row ->
            val key = gradeRecordKey(row, index)
            val included = !simulating || key !in excludedKeys
            Row(
                Modifier
                    .fillMaxWidth()
                    .skinPanel(groupedShape(index, rows.size), print = false)
                    .clickable {
                        if (simulating) {
                            excludedKeys = if (included) excludedKeys + key else excludedKeys - key
                        } else {
                            detail(row)
                        }
                    }
                    .padding(Spacing.page),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.related)
            ) {
                if (simulating) {
                    PlanCheckbox(checked = included, accent = LocalLook.current.accent)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        row.title,
                        color = if (included) profileInk else profileMuted,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (row.subtitle.isNotBlank()) {
                        Text(row.subtitle, color = profileMuted, fontSize = 13.sp)
                    }
                }
                Text(
                    row.value.orEmpty(),
                    color = if (included) LocalLook.current.accent else profileMuted,
                    fontWeight = FontWeight.Bold
                )
                if (!simulating) {
                    Icon(Icons.Rounded.ChevronRight, null, tint = profileMuted, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
    if (showAddSimDialog) {
        AddSimulatedCourseDialog(
            defaultIndex = simulatedCourses.size + 1,
            onAdd = { course ->
                simulatedCourses = simulatedCourses + course
                showAddSimDialog = false
            },
            onDismiss = { showAddSimDialog = false }
        )
    }
}

@Composable
internal fun RecordDetails(service: Service, row: Record, close: () -> Unit) {
    AlertDialog(onDismissRequest = close, containerColor = LocalLook.current.dialogSurface,
        titleContentColor = profileInk, textContentColor = profileInk,
        title = { Text("${service.label}详情", style = LocalLook.current.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.content)) {
                Text(row.title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                row.fields.forEach { (label, value) ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(label, Modifier.width(80.dp), color = profileMuted)
                        Text(value, Modifier.weight(1f))
                    }
                }
            }
        },
        confirmButton = { LauncherTextButton(close) { Text("关闭") } })
}
