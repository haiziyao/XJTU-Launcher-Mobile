package cn.xjtu.launcher.feature.campus

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.LiveBridge
import cn.xjtu.launcher.diagnostics.Fault
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import cn.xjtu.launcher.guides.campusGuides
import cn.xjtu.launcher.guides.guideTarget
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

internal class Operation(val spec: JSONObject) {
    val kind = spec.getString("kind")
    val title = spec.getString("title")
    val group = spec.getString("group")
    val section = spec.getString("section")
    val write = spec.optBoolean("write")
    val fields = spec.getJSONArray("fields").objects()
    val source = spec.optString("source").takeIf { it.isNotBlank() }
    val prompt = spec.optString("prompt")
    val hint = when (kind) {
        "drive" -> "思源学堂 · 文件夹与文件检索"
        "busLines" -> "按日期查询校车班次"
        "attendance" -> "按日期查看课程出勤情况"
        "venueProjects" -> "场馆地点与可用时段"
        "courses" -> "思源学堂 · 活动、资料与作业"
        "openMessage" -> "打开后可能标记为已读"
        else -> when {
            prompt.isNotBlank() -> prompt
            write -> "先核对信息，再确认办理"
            kind == "orderDetails" -> "按学校体育平台出具的订单凭证核对"
            spec.optBoolean("public") -> "公开查询"
            else -> fields.filterNot { it.optBoolean("optional") }.joinToString(" · ") { it.getString("label") }
        }
    }
}

internal fun JSONArray.objects() = List(length()) { getJSONObject(it) }

// A successful empty response says nothing about a user's eligibility,
// balance or a previous write. Name the missing information, never infer it.
internal fun Operation.emptyResult(): String = when (kind) {
    "submissions" -> "暂未查到提交记录"
    "activity" -> "这项活动暂无详情"
    "balance" -> "暂未读取到校园卡余额"
    "runningTerms" -> "暂未查到可选的校园跑学期"
    "runningScore" -> "这个学期暂未查到校园跑成绩"
    "sportsStudent" -> "暂未查到体育课信息"
    "sportsWork" -> "这门体育课暂无作业"
    "sportsGrades" -> "暂未查到体育课成绩"
    "myEvents" -> "暂未查到赛事报名记录"
    "fitnessPlans" -> "暂未查到可选的体测计划"
    "fitnessYears" -> "暂未查到可选的体测年度"
    "exemptionYears" -> "暂未查到可选的免测年度"
    "fitnessTips" -> "学校暂未提供体测预约须知"
    "fitnessBooking" -> "暂未查到这个场次的体测预约"
    "scanPermission" -> "暂未获取扫码权限信息"
    "venueRestrictions" -> "学校暂未提供场馆限制信息"
    "venueOrders" -> "暂未查到场馆订单"
    else -> "暂未查到$title"
}

internal class Destination(val item: Operation, val initial: JSONObject = JSONObject()) {
    // A user can open the same service twice in the stack with different selections.
    val stateKey = java.util.UUID.randomUUID().toString()
    // Keep loaded public pages with this stack entry, never in saved state or on disk.
    var venues: VenueList? = null
}

private val learningLists = setOf("courses", "courseWork", "activities")
private val learningChildren = setOf("activity", "submissions", "attachment", "replay", "submitWork", "saveWork")
private val reportKinds = setOf("mobileGrades", "termGrades", "termExams", "evaluations", "credits")

internal fun Destination.needsCourseBrowser(): Boolean {
    if (item.kind in learningLists) return true
    val key = if (item.write) "activity" else "id"
    return item.kind in learningChildren && initial.optLong(key) <= 0
}

// Never offer to edit a selected record's ID. Only fields the user authors
// belong to the form. The remaining values are kept for parameters(), including
// the uploaded evidence token, and cannot be swapped by an input field.
internal fun Operation.userFields() = fields.filter {
    val key = it.getString("key")
    when {
        source != null || kind in learningChildren || kind == "sportsOrder" -> key in setOf("file", "comment")
        kind == "applyLeave" && key == "evidence" -> false
        else -> true
    }
}

internal fun Destination.missingSelection(): Boolean = item.source != null && item.fields.any { field ->
    val key = field.getString("key")
    !field.optBoolean("optional") && key != "file" &&
        (initial.isNull(key) || initial.optString(key).isBlank() || (field.optBoolean("numeric") && initial.optLong(key) <= 0))
}

private fun Destination.caption() = initial.optString("_context").ifBlank {
    initial.optString("_sportsTitle")
}.ifBlank { initial.optString("filename") }


internal suspend fun loadOperations(): List<Operation> = withContext(Dispatchers.IO) {
    try {
        val hidden = setOf("notices", "electricityItems", "electricityQuery", "electricityPortals", "sportsMyCourses")
        val rows = JSONObject(LiveBridge.request("""{"op":"campus","kind":"catalog"}""")).getJSONArray("data")
        rows.objects().map(::Operation).filterNot { it.kind in hidden }
    } catch (_: LinkageError) {
        emptyList()
    } catch (_: org.json.JSONException) {
        emptyList()
    }
}

internal val categories = listOf("常用", "教务", "学堂", "生活", "体育", "办事")

@Composable
internal fun CategoryTabs(category: String, select: (String) -> Unit, guide: Modifier = Modifier) {
    val look = LocalLook.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = Spacing.content).then(guide).skinPanel(print = false).padding(Spacing.caption)) {
        // Keep every destination visible even on narrow devices and with larger text.
        val cellWidth = maxOf(48.dp, with(LocalDensity.current) { 32.sp.toDp() } + 8.dp)
        val columns = if (maxWidth >= cellWidth * categories.size) categories.size else 3
        Column(Modifier.selectableGroup()) {
            categories.chunked(columns).forEach { labels ->
                Row(Modifier.fillMaxWidth()) {
                    labels.forEach { name ->
                        val selected = name == category
                        Box(Modifier.weight(1f).clip(rowShape).background(if (selected) look.accent else Color.Transparent)
                            .selectable(selected, role = Role.Tab) { select(name) }.heightIn(min = 48.dp),
                            contentAlignment = Alignment.Center) {
                            Text(name, fontSize = 14.sp, color = if (selected) look.onAccent else profileInk)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun OperationRow(item: Operation, hint: String = item.hint, open: () -> Unit) {
    val look = LocalLook.current
    val symbol = when (item.kind) {
        "drive", "driveUsage" -> Icons.Rounded.Cloud
        "busLines", "busBookings" -> Icons.Rounded.DirectionsBus
        "attendance", "punches" -> Icons.Rounded.Schedule
        "messages", "history", "unread" -> Icons.Rounded.Mail
        "venueProjects", "venueAvailability" -> Icons.Rounded.Place
        else -> when {
            item.write -> Icons.Rounded.Edit
            item.group == "体育" -> Icons.Rounded.FitnessCenter
            item.group == "学堂" -> Icons.AutoMirrored.Rounded.MenuBook
            item.group == "教务" -> Icons.Rounded.School
            else -> Icons.Rounded.Description
        }
    }
    Row(Modifier.fillMaxWidth().clip(rowShape).clickable(onClick = open).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.content)) {
        Box(Modifier.size(36.dp).then(if (look.glass) Modifier.skinPill(cellShape) else Modifier.background(look.mist, cellShape)),
            contentAlignment = Alignment.Center) { Icon(symbol, null, tint = look.accent, modifier = Modifier.size(21.dp)) }
        Column(Modifier.weight(1f)) {
            Text(item.title, fontWeight = FontWeight.SemiBold)
            if (hint.isNotBlank()) Text(hint, color = profileMuted, fontSize = 13.sp)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = profileMuted.copy(alpha = .65f))
    }
}

private fun readUpload(resolver: ContentResolver, uri: Uri): JSONObject {
    require(uri.scheme == "content")
    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: error("文件名不可用")
    val buffer = java.io.ByteArrayOutputStream()
    requireNotNull(resolver.openInputStream(uri)).use { stream ->
        val part = ByteArray(32768)
        while (true) {
            val n = stream.read(part)
            if (n < 0) break
            require(buffer.size() + n <= 6 * 1024 * 1024)
            buffer.write(part, 0, n)
        }
    }
    require(buffer.size() > 0)
    return JSONObject().put("name", name).put("mime", resolver.getType(uri) ?: "application/octet-stream")
        .put("bytes", Base64.encodeToString(buffer.toByteArray(), Base64.NO_WRAP))
}

internal fun Operation.parameters(values: Map<String, String>, file: JSONObject? = null): JSONObject {
    val result = JSONObject()
    for (f in fields) {
        val k = f.getString("key")
        if (k == "file") {
            require(file != null || f.getBoolean("optional")) { "请选择文件" }
            if (file != null) result.put(k, file)
            continue
        }
        val value = values[k].orEmpty().trim()
        if (value.isEmpty() && f.getBoolean("optional")) continue
        require(value.isNotEmpty()) { "请填写" + f.getString("label") }
        if (f.getBoolean("numeric")) {
            result.put(k, value.toLongOrNull()?.takeIf { it > 0 } ?: throw IllegalArgumentException("请填写有效的" + f.getString("label")))
        } else result.put(k, value)
    }
    if (kind == "applyLeave") validateLeavePeriod(result)
    return result
}

// Use only fixed local messages. A gateway response cannot tell us which
// account, upstream service, or network route was at fault.
internal fun campusHttpProblem(status: Int): String {
    val fallback = Fault.Campus.report(status = status)
    return when (status) {
        403 -> "本次访问未获允许，请核对登录身份和服务权限。（${Fault.Campus.id}）"
        in 500..599 -> "校园服务暂时不可用，请稍后重试。（${Fault.Campus.id}）"
        else -> fallback
    }
}

internal fun operationProblem(reply: JSONObject): String = when (val code = reply.optString("code")) {
    "Parse" -> Fault.CampusParse.report()
    "Http" -> campusHttpProblem(reply.optInt("httpStatus"))
    "Network" -> Fault.Network.report()
    "Rejected" -> "请核对所选记录和查询条件"
    else -> messageFor(code)
}

@Composable
internal fun OperationCardContent(card: JSONObject, open: (String, JSONObject) -> Unit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val title = card.optString("title")
        if (title.isNotBlank()) Text(title, fontWeight = FontWeight.SemiBold)
        val body = card.optString("text")
        if (body.isNotBlank()) Text(body, color = profileMuted, fontSize = 14.sp)
        val reference = card.optString("reference")
        if (reference.isNotBlank()) {
            var expanded by remember(card) { mutableStateOf(false) }
            LauncherTextButton({ expanded = !expanded }) { Text(if (expanded) "收起编号" else "记录编号") }
            if (expanded) Text(reference, color = profileMuted, fontSize = 13.sp)
        }
        card.getJSONArray("links").objects().forEach { link ->
            LauncherTextButton({ open(link.getString("kind"), link.getJSONObject("params")) }) {
                Text(link.getString("label"))
            }
        }
    }
}

@Composable
internal fun OperationResultCard(card: JSONObject, open: (String, JSONObject) -> Unit) {
    LauncherCard { OperationCardContent(card, open) }
}

@Composable
internal fun OperationPage(
    target: Destination, data: CampusData, ink: Color, back: () -> Unit, open: (String, JSONObject) -> Unit
) {
    val termStart = LocalCampusTermStart.current
    val item = target.item
    if (target.needsCourseBrowser()) return LearningBrowser(target, data, ink, back, open)
    if (item.kind in reportKinds && !item.write) return AcademicOperationPage(target, data, ink, back, open)
    if (item.kind == "venueProjects" || item.kind == "venueAvailability" && target.initial.optLong("project") <= 0 ||
        item.kind == "bookVenue" && target.missingSelection()) {
        return VenueDirectory(target, data, ink, back, open)
    }
    if (item.sportsList) return SportsListPage(target, data, ink, back, open)
    val menu = LocalServiceMenu.current
    if (target.missingSelection() && item.kind != "cancelFitness") {
        val origin = menu.firstOrNull { it.kind == item.source && !it.write && it.source == null }
        if (origin == null) {
            Column(Modifier.padding(16.dp)) {
                LauncherTextButton(back) { Text("返回") }
                Text("暂时无法加载可选记录，请返回校园重试。", color = ink)
            }
        } else {
            val root = remember(target, origin) { Destination(origin) }
            key(root) { OperationPage(root, data, ink, back, open) }
        }
        return
    }
    if (!item.write) when (item.kind) {
        "attendance", "punches" -> return AttendanceHub(target, data, ink, back, termStart, open)
        "transactions" -> return WalletHistoryPage(data, ink, back, open)
        "teachers", "departments", "drive", "driveUsage", "textbooks" -> return ResourceHub(target, data, ink, back, open)
        "busLines" -> return BusLinesPage(target, data, ink, back, open)
        "busBookings" -> return BusBookingsPage(target, data, ink, back, open)
        in officeQueries -> return OfficeServices(target, data, ink, back, open)
    }
    val guideId = remember(item.kind) {
        val id = "campus.operation.${item.kind}.1"
        id.takeIf { campusGuides.any { tip -> tip.id == id } }
    }
    val enrollment = !item.write && item.kind == "enrollment"
    // Other campus requests can invalidate the same identity while this page is visible.
    // New state cells detach both visible cards and late writers from the old session.
    val access = if (enrollment) data.enrollmentAccess else null
    var readAccess by remember(target, data) { mutableStateOf(access) }
    // Keep the page scope stable. Replacing it on an authentication error can
    // restart the initial load and reissue the same rejected request.
    val scope = rememberCoroutineScope()
    val values = remember {
        mutableStateMapOf<String, String>().also { map ->
            item.fields.forEach { f ->
                val k = f.getString("key")
                map[k] = target.initial.optString(k, f.getString("initial"))
            }
        }
    }
    var cards by remember(access) { mutableStateOf<List<JSONObject>?>(null) }
    var diagnosis by remember(target, data, access) { mutableStateOf<EnrollmentDiagnostics?>(null) }
    var diagnosisExpanded by remember(target, data) { mutableStateOf(false) }
    var token by remember { mutableStateOf<Long?>(null) }
    var problem by remember(access) {
        val reason = access?.invalidatedBy?.takeIf { readAccess !== access }
        mutableStateOf(when (reason) {
            null -> null
            "Rejected" -> "学籍查询未通过，请核对登录身份"
            else -> messageFor(reason)
        })
    }
    var loading by remember(access) { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    val proof = when (item.kind) {
        "orderDetails" -> "使用学校体育平台的订单凭证。场馆预约单不能用于体育订单。"
        "sportsOrder" -> if (listOf("order", "detail").all { target.initial.optString(it).isNotBlank() }) null
            else "先核对体育平台的订单明细。若学校未返回明细编号，请从同一笔学校凭证核对。"
        "fitnessExemption" -> "先在学校体育平台确认免测年度、项目及证明材料引用。"
        "cancelFitness" -> if (target.missingSelection()) "请从学校体测预约凭证核对场次、时间和地点。仅有可约场次不能证明已经预约。" else null
        else -> null
    }
    val formFields = remember(target) { if (proof != null) item.fields else item.userFields() }
    var showProof by remember(target) { mutableStateOf(false) }
    var secondStep by remember(target) { mutableStateOf(false) }
    var file by remember { mutableStateOf<JSONObject?>(null) }
    var caption by remember { mutableStateOf(item.title) }
    var captcha by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var answer by remember { mutableStateOf("") }
    val resolver = LocalContext.current.contentResolver
    var download by remember { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val content = download
        if (content != null && uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    requireNotNull(resolver.openOutputStream(uri)).use { it.write(Base64.decode(content, Base64.DEFAULT)) }
                }
                problem = "附件已保存"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { problem = "无法保存附件，请重新选择位置" }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            loading = true
            file = null
            problem = null
            try { file = withContext(Dispatchers.IO) { readUpload(resolver, uri) } }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { problem = "文件无法读取，请选择不超过 6 MB 的非空文件" }
            finally { loading = false }
        }
    }
    val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
    fun execute(confirm: Boolean = false, force: Boolean = true) {
        if (loading || finished || (proof != null && !showProof)) return
        val previousToken = token
        var expiredBeforeWrite = false
        if (enrollment) {
            if (access !== data.enrollmentAccess) return
            readAccess = access
        }
        val params = try {
            when {
                confirm -> JSONObject().put("action", "confirm").put("token", token ?: return).put("confirmed", true).put("captcha", answer)
                item.write -> JSONObject().put("action", "prepare").put("operation", item.kind).put("fields", item.parameters(values, file))
                else -> item.parameters(values, file)
            }
        } catch (e: IllegalArgumentException) { problem = e.message; return }
        loading = true
        token = null
        problem = null
        diagnosis = null
        diagnosisExpanded = false
        cards = null
        download = null
        scope.launch {
            if (enrollment && access !== data.enrollmentAccess) return@launch
            try {
                val previous = if (enrollment) data.enrollmentDiagnostics else null
                val reply = data.operation(if (item.write) "campusAction" else item.kind, params, force)
                if (enrollment && access !== data.enrollmentAccess) return@launch
                if (reply.optString("status") == "ok") {
                    // Do not expose a confirmation token until the preview is renderable.
                    val results = reply.getJSONArray("cards").objects()
                    val result = reply.optJSONObject("data")
                    if (item.write && !confirm) require(result?.has("preview") == true)
                    if (item.kind == "attachment") download = requireNotNull(result).getString("download")
                    if (item.write && result != null && result.has("preview")) {
                        require(results.isNotEmpty() && results.all { it.optJSONArray("links") != null })
                        caption = result.getString("title").also { require(it.isNotBlank()) }
                        answer = ""
                        captcha = if (result.isNull("captcha")) null else {
                            val bytes = Base64.decode(result.getString("captcha"), Base64.DEFAULT)
                            requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
                        }
                        val nextToken = result.getLong("token")
                        require(nextToken > 0 && nextToken != previousToken)
                        if (confirm) {
                            require(!secondStep && when (item.kind) {
                                "bookVenue" -> captcha != null
                                "saveWork", "submitWork" -> file != null && captcha == null
                                else -> false
                            })
                            secondStep = true
                        }
                        token = nextToken
                    }
                    cards = if (item.group == "体育" && !item.write) sportsLinks(item, reply, params, results) else results
                } else {
                    val code = reply.optString("code")
                    expiredBeforeWrite = confirm && code == "DraftExpired" && !secondStep
                    problem = when {
                        confirm && code == "DraftExpired" && secondStep -> "再次确认已过期，请先核对上一步结果，避免重复办理。"
                        confirm && code !in setOf("DraftExpired", "Business", "IdentityConflict") -> messageFor("OutcomeUnknown")
                        enrollment && code == "Rejected" -> "学籍查询未通过，请核对登录身份"
                        else -> operationProblem(reply)
                    }
                    if (enrollment && params.length() == 0 && (code == "Http" || problem == Fault.Campus.message())) {
                        // Capture only this attempt. Recomposition must never read a later query's sample.
                        diagnosis = data.enrollmentDiagnostics?.takeIf {
                            it !== previous && !it.cacheHit && it.forced == force && it.code == code &&
                                it.httpStatus == reply.optInt("httpStatus").takeIf { status -> code == "Http" && status in 100..599 }
                        }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { problem = messageFor(if (confirm) "OutcomeUnknown" else "Unavailable") }
            finally { finished = confirm && token == null && !expiredBeforeWrite; loading = false; if (item.write) scroll.scrollToItem(0) }
        }
    }
    LaunchedEffect(target, if (enrollment) data else null) {
        if (enrollment && readAccess !== access) return@LaunchedEffect
        if (!item.write && item.fields.all { it.optBoolean("optional") || !values[it.getString("key")].isNullOrBlank() }) execute(force = false)
    }
    val previewAllowed = enrollment && access === readAccess && cards.isNullOrEmpty() &&
        (problem == null || diagnosis?.code in listOf("EntryUnavailable", "Http", "Unexpected", "Unavailable") ||
            problem == Fault.Network.message() || problem == Fault.CampusParse.message())
    val preview = if (previewAllowed) data.enrollmentPreview else null
    if (preview != null) LaunchedEffect(data, preview) { data.expireEnrollmentPreview(preview) }
    if (previewAllowed && access != null && item.spec.optBoolean("enrollmentPreview")) {
        LaunchedEffect(target, data, access) {
            if (data.enrollmentPreview != null) return@LaunchedEffect
            // A fast official result needs no extra request. Never block it on the preview.
            if (loading || problem == null) delay(500)
            data.loadEnrollmentPreview(access)
        }
    }
    // Keep a single target in view. Long forms may extend past the first screen.
    val guideForm = item.write || formFields.isNotEmpty()
    val titleGuide = if (guideId != null && !guideForm && token == null && !finished)
        Modifier.guideTarget(guideId) else Modifier
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LauncherIconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = ink) }
            Text(item.title, color = ink, fontWeight = FontWeight.Bold, fontSize = 20.sp,
                modifier = Modifier.weight(1f).then(titleGuide))
            if (!item.write && (proof == null || showProof && cards != null)) LauncherIconButton({ execute() }, enabled = !loading) { Icon(Icons.Rounded.Refresh, "刷新", tint = ink) }
        }
        LazyColumn(Modifier.fillMaxWidth().imePadding(), state = scroll, contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (token != null) Spacing.page else Spacing.content)) {
            val context = target.caption()
            if (item.kind != "uploadLeave" && (context.isNotBlank() || (item.source != null && item.write && proof == null))) item {
                Column(Modifier.fillMaxWidth().skinPanel(strong = true).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(context.ifBlank { "已选择记录" }, color = profileInk, fontWeight = FontWeight.SemiBold)
                    if (token == null && !finished && item.source != null && !item.write && item.source != "courses") {
                        LauncherTextButton({ open(item.source, JSONObject()) }, enabled = !loading) { Text(item.prompt) }
                    }
                }
            }
            if (proof != null && !showProof) item {
                LauncherCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("核对学校凭证", fontWeight = FontWeight.SemiBold)
                        Text(proof, color = profileMuted)
                        when (item.kind) {
                            "cancelFitness" -> LauncherOutlinedButton({ open("fitnessPlans", JSONObject()) }) { Text("按地点和日期查场次") }
                            "fitnessExemption" -> LauncherOutlinedButton({ open("exemptionYears", JSONObject()) }) { Text("查看免测年度") }
                            "sportsOrder" -> LauncherOutlinedButton({ open("orderDetails", JSONObject()) }) { Text("查看体育订单详情") }
                        }
                        LauncherTextButton({ showProof = true }) { Text("我有学校凭证，继续核对") }
                    }
                }
            }
            if (token == null && !finished && (proof == null || showProof) && (formFields.isNotEmpty() || item.write)) item {
                LauncherCard {
                    val formGuide = if (guideId != null && guideForm) Modifier.guideTarget(guideId) else Modifier
                    Column(formGuide.padding(14.dp), verticalArrangement = Arrangement.spacedBy(Spacing.related)) {
                        if (item.kind == "runningExemption") {
                            Text("申请范围", fontWeight = FontWeight.SemiBold)
                            Text("免跑申请不指定学期。查看过的成绩和跑步记录不会改变申请范围。", color = profileMuted)
                            if (menu.any { it.kind == "runningRules" && !it.write }) {
                                LauncherTextButton({ open("runningRules", JSONObject()) }, enabled = !loading) {
                                    Text("查看校园跑规则")
                                }
                            }
                        }
                        if (item.kind == "uploadLeave") {
                            Text(context.ifBlank {
                                when (target.initial.optString("_leaveType")) {
                                    "sick" -> "病假证明"
                                    "personal" -> "事假证明"
                                    else -> "请假证明"
                                }
                            }, fontWeight = FontWeight.SemiBold)
                            Text("先核对文件名和大小。确认上传后，从回执继续填写申请。", color = profileMuted)
                        }
                        if (item.kind == "applyLeave") {
                            if (values["evidence"].isNullOrBlank()) LauncherTextButton({
                                open("uploadLeave", JSONObject().put("_leaveType", values["type"]))
                            }, enabled = !loading) { Text("先上传请假证明") }
                            else Text("已附上本次上传的证明", color = profileMuted)
                        }
                        formFields.forEach { f ->
                            val k = f.getString("key")
                            if (item.kind == "applyLeave" && (k == "start" || k == "end")) {
                                LeaveDateField(k, values, !loading) {
                                    values[k] = it
                                    cards = null
                                    problem = null
                                }
                            } else if (k == "file") {
                                LauncherOutlinedButton({ picker.launch(arrayOf("*/*")) }, enabled = !loading) {
                                    Text(file?.optString("name") ?: f.getString("label"))
                                }
                                if (file != null) LauncherTextButton({ file = null }, enabled = !loading) { Text("移除文件") }
                            } else if (k == "type") {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    for ((value, label) in listOf("personal" to "事假", "sick" to "病假"))
                                        LauncherFilterChip(values[k] == value, { values[k] = value }, { Text(label) }, !loading)
                                }
                            } else OutlinedTextField(values[k].orEmpty(), { values[k] = it; download = null; cards = null; problem = null },
                                Modifier.fillMaxWidth(), enabled = !loading, singleLine = k !in listOf("comment","reason","description"),
                                keyboardOptions = KeyboardOptions(keyboardType = if (f.getBoolean("numeric")) KeyboardType.Number else KeyboardType.Text),
                                label = { Text(f.getString("label") + if (f.optBoolean("optional")) "（选填）" else "") },
                                shape = RoundedCornerShape(16.dp))
                        }
                        LauncherButton({ execute() }, Modifier.fillMaxWidth().padding(top = Spacing.related),
                            !loading && (item.kind != "uploadLeave" || file != null)) {
                            Text(when (item.kind) {
                                "runningExemption" -> "核对免跑申请"
                                "uploadLeave" -> "核对证明文件"
                                else -> if (item.write) "核对信息" else "查询"
                            })
                        }
                    }
                }
            }
            if (preview != null) item { EnrollmentPreviewCard(preview) }
            if (enrollment && cards == null && problem == null) item {
                LauncherCard {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(Spacing.content)) {
                        Text("正在读取学籍信息…", fontWeight = FontWeight.SemiBold)
                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = LocalLook.current.accent, trackColor = LocalLook.current.mist)
                    }
                }
            } else if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            problem?.let { message ->
                item {
                    LauncherCard {
                        if (enrollment) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(Spacing.related)) {
                                Text("未能读取学籍信息", fontWeight = FontWeight.SemiBold)
                                Text(message)
                                Text("如需重新登录，请前往「我的 → 账号管理」。", color = profileMuted, fontSize = 14.sp)
                                LauncherButton({ execute() }, Modifier.fillMaxWidth(), !loading) { Text("重试") }
                                diagnosis?.let { sample ->
                                    EnrollmentDiagnosis(sample, diagnosisExpanded) { diagnosisExpanded = !diagnosisExpanded }
                                }
                            }
                        } else Column(Modifier.padding(16.dp)) {
                            Text(message)
                            if (!item.write && !loading && message != "附件已保存" && proof == null) {
                                LauncherTextButton({ execute() }) { Text("重试") }
                            }
                        }
                    }
                }
            }
            if (token != null) item { Text("请确认 · " + caption, color = ink, fontWeight = FontWeight.Bold) }
            if (cards?.isEmpty() == true && !item.write) item {
                LauncherCard {
                    Text(when {
                        preview?.fromLms == true -> "学校学籍系统暂未返回可显示的资料"
                        enrollment -> "暂无可显示的学籍信息"
                        else -> item.emptyResult()
                    }, Modifier.padding(16.dp))
                }
            }
            if (download != null) item {
                LauncherButton({
                    val name = target.initial.optString("filename").filter { it !in "/\\:" && !it.isISOControl() }
                    export.launch(if (values["id"] == target.initial.optString("id") && name.isNotBlank()) name else "课程附件")
                }, Modifier.fillMaxWidth()) { Text("保存到设备") }
            }
            items(cards.orEmpty()) { card ->
                if (enrollment && card.optString("text").isNotBlank()) {
                    EnrollmentProfileCard(card)
                } else OperationResultCard(card) { next, fields ->
                    val params = JSONObject(fields.toString())
                    if (item.kind == "uploadLeave" && next == "applyLeave") {
                        params.put("type", if (target.initial.optString("_leaveType") == "sick") "sick" else "personal")
                    } else {
                        val title = card.optString("title").ifBlank { target.caption() }
                        val context = if (item.kind == "orderDetails" && next == "sportsOrder")
                            listOf(title, card.optString("text")).filter { it.isNotBlank() }.joinToString("\n")
                        else title
                        if (context.isNotBlank()) params.put("_context", context)
                    }
                    open(next, params)
                }
            }
            if (!item.write) item { RelatedServices(item, values, open, runningTermLabel = context) }
            if (token != null) item {
                LauncherCard {
                    Column(Modifier.padding(16.dp)) {
                        Text("预览 60 秒内有效。提交后如未能确认结果，请先查询记录。", color = profileMuted)
                        captcha?.let {
                            Image(it.asImageBitmap(), "场馆验证码")
                            OutlinedTextField(answer, { input -> answer = input.take(64) }, label = { Text("验证码") })
                        }
                        LauncherButton({ execute(true) }, Modifier.fillMaxWidth().padding(top = Spacing.content), captcha == null || answer.isNotBlank()) { Text("确认" + caption) }
                        LauncherTextButton({
                            val id = token
                            token = null
                            cards = null
                            if (secondStep) {
                                finished = true
                                problem = "已放弃本次确认。请先核对上一步结果。"
                            }
                            scope.launch { runCatching { data.operation("campusAction", JSONObject().put("action","discard").put("token",id)) } }
                        }, Modifier.fillMaxWidth()) { Text("放弃此次操作") }
                    }
                }
            }
        }
    }
}
internal val LocalCampusTermStart = staticCompositionLocalOf<LocalDate?> { null }

@Composable
private fun EnrollmentProfileCard(card: JSONObject) {
    val look = LocalLook.current
    val fields = remember(card) {
        card.optString("text").lines().mapNotNull { line ->
            val parts = line.split("  ", limit = 2)
            if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                parts[0].trim() to parts[1].trim()
            } else null
        }
    }
    if (fields.isEmpty()) {
        OperationResultCard(card) { _, _ -> }
        return
    }
    val map = remember(fields) { fields.toMap() }
    val headline = listOfNotNull(map["学院"], map["校区"]).joinToString(" · ")
        .ifBlank { card.optString("title").ifBlank { "西安交通大学学籍档案" } }
    val gradeBadge = map["年级"]?.let { if (it.endsWith("级")) it else "${it}级" }
    val subLine = listOfNotNull(map["院系"], map["班级"]).joinToString(" · ")
    val orderedKeys = listOf("年级", "校区", "学院", "院系", "专业", "班级")
    val orderedFields = remember(fields) {
        val primary = orderedKeys.mapNotNull { k -> fields.firstOrNull { it.first == k } }
        val extra = fields.filter { it.first !in orderedKeys }
        primary + extra
    }

    LauncherCard {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .skinPanel(strong = true)
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(look.accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Badge, null, tint = look.accent, modifier = Modifier.size(26.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(headline, color = profileInk, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        if (gradeBadge != null) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(look.accent.copy(alpha = 0.15f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(gradeBadge, color = look.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    if (subLine.isNotBlank()) {
                        Text(subLine, color = profileMuted, fontSize = 13.sp)
                    }
                }
            }

            Column(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                orderedFields.forEachIndexed { idx, (label, value) ->
                    if (idx > 0) HorizontalDivider(color = profileMuted.copy(alpha = 0.10f))
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(label, Modifier.width(64.dp), color = profileMuted, fontSize = 13.sp)
                        Text(value, Modifier.weight(1f), color = profileInk, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
