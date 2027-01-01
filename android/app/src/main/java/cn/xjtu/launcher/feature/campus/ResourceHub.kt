package cn.xjtu.launcher.feature.campus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import cn.xjtu.launcher.diagnostics.Fault
import cn.xjtu.launcher.guides.guideTarget
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

// Only school-provided courses. The room planner also contains personal additions and edits.
internal val LocalTextbookCourses = compositionLocalOf<List<Course>> { emptyList() }

internal data class ResourceBatch(val rows: List<JSONObject>, val total: Long?, val more: Boolean)

internal fun resourceBatch(kind: String, reply: JSONObject, page: Int): ResourceBatch {
    val root = reply.optJSONObject("data")
    val entries = when (kind) {
        "teachers" -> root?.getJSONArray("teacherData")
        "departments", "textbooks" -> reply.getJSONArray("data")
        else -> root?.getJSONArray("items")
    }
    val rows = requireNotNull(entries).objects()
    if (kind == "textbooks") {
        // The library returns the current page only, with no catalog total.
        require(rows.all { it.bookTitle() != null })
        return ResourceBatch(rows, null, rows.size == 20 && page < 200)
    }
    val total = root?.optLong(if (kind == "teachers") "totalnum" else "total", -1L)?.takeIf { it >= 0 }
    val size = if (kind == "teachers") 20 else 30
    val more = kind != "departments" && rows.isNotEmpty() && page < 10000 &&
        (total?.let { (page - 1L) * size + rows.size < it } ?: (rows.size == size))
    return ResourceBatch(rows, total, more)
}

internal fun resourceParams(folder: Long?, keyword: String, page: Int) = JSONObject().apply {
    if (folder != null && folder > 0) put("folder", folder)
    if (keyword.isNotBlank()) put("keyword", keyword.trim())
    put("page", page)
}

private fun JSONObject.valueOfField(key: String) =
    if (isNull(key)) null else optString(key).trim().takeIf { it.isNotBlank() }

private fun JSONObject.bookTitle() = valueOfField("title") ?: valueOfField("bookName") ?: valueOfField("name")

private val bookFields = listOf(
    "author" to "作者", "publisher" to "出版社", "isbn" to "ISBN", "price" to "价格",
    "content" to "简介", "id" to "编号"
)

private fun sizeLabel(n: Long): String = when {
    n < 0 -> "大小未提供"
    n < 1024 -> "$n B"
    n < 1048576 -> String.format(Locale.ROOT, "%.1f KB", n / 1024.0)
    n < 1073741824 -> String.format(Locale.ROOT, "%.1f MB", n / 1048576.0)
    else -> String.format(Locale.ROOT, "%.2f GB", n / 1073741824.0)
}

// Keep the current folder underneath its search results. Closing search or going up
// one level restores previously loaded rows and scroll position without another read.
private class DriveFolder(val id: Long?, val name: String, term: String = "") {
    private val contents = ResourceFrame("drive", id)
    var filtered by mutableStateOf(term.trim().takeIf { it.isNotEmpty() }?.let { ResourceFrame("drive", id, it) })
    val current get() = filtered ?: contents
}

private class ResourceFrame(val kind: String, val folder: Long? = null, term: String = "") {
    val scroll = LazyListState()
    var draft by mutableStateOf(term)
    var keyword by mutableStateOf(term)
    var result by mutableStateOf<ResourceBatch?>(null)
    var error by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var page by mutableIntStateOf(1)
    var change by mutableIntStateOf(0)
    var loaded = -1

    fun search(term: String) {
        draft = term
        if (kind == "departments") return
        if (term.trim() == keyword) return
        result = null
        keyword = term.trim()
        error = null
        page = 1
        change++
    }

    suspend fun load(data: CampusData) {
        if (loaded == change || ((kind == "teachers" || kind == "textbooks") && keyword.isBlank())) return
        val request = change
        val currentPage = page
        busy = true
        error = null
        try {
            val params = if (kind == "departments") JSONObject() else resourceParams(folder, keyword, page)
            val response = data.operation(kind, params)
            currentCoroutineContext().ensureActive()
            if (change != request) return
            if (response.optString("status") != "ok") {
                error = operationProblem(response)
                return
            }
            val batch = resourceBatch(kind, response, currentPage)
            result = if (currentPage == 1) batch else batch.copy(rows = result?.rows.orEmpty() + batch.rows)
            loaded = request
            if (currentPage == 1) scroll.scrollToItem(0)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            if (change == request) {
                val malformed = e is org.json.JSONException || e is IllegalArgumentException
                error = if (kind == "textbooks" && malformed) Fault.CampusParse.report() else "暂时无法读取列表，请重试"
            }
        } finally {
            // Restoring a tab or folder must not implicitly retry a failed search.
            if (change == request && error != null) loaded = request
            if (change == request || keyword.isBlank()) busy = false
        }
    }
}

@Composable
private fun ResourceSearch(
    frame: ResourceFrame, hint: String, close: () -> Unit, clear: () -> Unit, submit: () -> Unit
) {
    val look = LocalLook.current
    val focus = remember(frame) { FocusRequester() }
    val local = frame.kind == "departments"
    val limit = if (frame.kind == "textbooks") 128 else 100
    Row(Modifier.fillMaxWidth().skinPanel(print = false).padding(end = 4.dp).heightIn(min = 50.dp),
        verticalAlignment = Alignment.CenterVertically) {
        LauncherIconButton(close) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "收起搜索", tint = profileInk)
        }
        BasicTextField(frame.draft, { if (it.length <= limit) frame.draft = it },
            Modifier.weight(1f).focusRequester(focus), singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = profileInk),
            cursorBrush = SolidColor(look.accent),
            keyboardOptions = KeyboardOptions(imeAction = if (local) ImeAction.Done else ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }, onDone = { close() }),
            decorationBox = { inner ->
                Box {
                    if (frame.draft.isEmpty()) Text(hint, color = profileMuted, fontSize = 15.sp)
                    inner()
                }
            })
        if (frame.draft.isNotEmpty()) LauncherIconButton(clear) {
            Icon(Icons.Rounded.Close, "清空", tint = profileMuted)
        }
        if (!local) LauncherTextButton(submit, enabled = frame.draft.isNotBlank()) { Text("搜索") }
    }
    LaunchedEffect(focus) { focus.requestFocus() }
}

@Composable
private fun TextbookStart(
    target: Destination, ink: Color, scroll: LazyListState, choose: (String) -> Unit, open: (String, JSONObject) -> Unit
) {
    val source = LocalTextbookCourses.current
    val titles = remember(source) {
        source.sortedWith(compareBy({ it.date }, { it.start })).map { it.title.trim() }
            .filter { it.length in 1..128 && it.none(Char::isISOControl) }.distinct()
    }
    val files = LocalServiceMenu.current.firstOrNull { it.kind == "attachment" }
    LazyColumn(Modifier.fillMaxSize(), state = scroll, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (titles.isEmpty()) item {
            LauncherCard {
                Column(Modifier.padding(Spacing.page), verticalArrangement = Arrangement.spacedBy(Spacing.related)) {
                    Text("课表里暂时没有可用的课程", fontWeight = FontWeight.SemiBold)
                    Text("可以直接按书名检索，或到思源学堂查看老师上传的资料。", color = profileMuted)
                    if (files != null) LauncherTextButton({ open(files.kind, JSONObject()) }) {
                        Text("查看课程文件")
                    }
                }
            }
        } else {
            item {
                Column(Modifier.padding(horizontal = Spacing.related, vertical = Spacing.content),
                    verticalArrangement = Arrangement.spacedBy(Spacing.caption)) {
                    Text("按课名找书 · ${titles.size} 门", color = ink, fontWeight = FontWeight.Bold)
                    Text("点选课程，用课名搜索书名。搜索结果不代表老师指定的教材。", color = ink, fontSize = 14.sp)
                }
            }
            itemsIndexed(titles) { index, name ->
                val shape = groupedShape(index, titles.size)
                val accent = LocalLook.current.accent
                // The row owns the full touch target, including the first/last
                // item's asymmetric corners. The artwork and press retain the group shape.
                Row(Modifier.fillMaxWidth().clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = PressFeedback(accent, shape = shape),
                    role = Role.Button, onClickLabel = "用课名查书"
                ) { choose(name) }.skinPanel(shape, strong = true, print = false).heightIn(min = 56.dp)
                    .padding(horizontal = Spacing.page, vertical = Spacing.related),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.related), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), color = profileInk, fontWeight = FontWeight.Medium)
                    Icon(Icons.Rounded.Search, null, tint = accent, modifier = Modifier.size(20.dp))
                }
            }
        }
        item {
            Spacer(Modifier.height(Spacing.page))
            RelatedServices(target.item, emptyMap(), open)
        }
    }
}

@Composable
internal fun ResourceHub(
    target: Destination, data: CampusData, ink: Color, back: () -> Unit, open: (String, JSONObject) -> Unit
) {
    val drive = target.item.kind in setOf("drive", "driveUsage")
    val textbooks = target.item.kind == "textbooks"
    val directory = !drive && !textbooks
    val look = LocalLook.current
    val initial = target.initial
    val lookup = remember(data, target) {
        if (textbooks) ResourceFrame("textbooks") else ResourceFrame("teachers", term = initial.optString("keyword"))
    }
    val departments = remember(data, target) { ResourceFrame("departments") }
    var department by remember(target) { mutableStateOf(target.item.kind == "departments") }
    val trail = remember(data, target) {
        mutableStateListOf(DriveFolder(initial.optLong("folder").takeIf { it > 0 },
            if (initial.optLong("folder") > 0) "当前文件夹" else "全部文件", initial.optString("keyword")))
    }
    val folder = trail.last()
    val frame = if (drive) folder.current else if (department) departments else lookup
    val startScroll = remember(data, target) { LazyListState() }
    var editing by remember(data, target, folder) { mutableStateOf(false) }
    var selected by remember(frame) { mutableStateOf<JSONObject?>(null) }
    val focus = LocalFocusManager.current
    val keyword = if (department) frame.draft.trim() else frame.keyword
    val active = keyword.isNotBlank()
    fun closeSearch() {
        focus.clearFocus()
        editing = false
    }
    fun resetSearch() {
        closeSearch()
        if (drive) folder.filtered = null else frame.search("")
    }
    fun submit(value: String) {
        val term = value.trim()
        if (term.isEmpty()) return
        closeSearch()
        if (drive && folder.filtered == null) {
            frame.draft = ""
            folder.filtered = ResourceFrame("drive", folder.id, term)
        } else frame.search(term)
    }
    fun up() {
        when {
            editing -> closeSearch()
            active -> resetSearch()
            drive && trail.size > 1 -> trail.removeAt(trail.lastIndex)
            else -> back()
        }
    }
    BackHandler(editing || active || (drive && trail.size > 1), onBack = ::up)
    val browse = directory && !department && lookup.keyword.isBlank()
    val listing = if (browse) departments else frame
    LaunchedEffect(listing, listing.change) { listing.load(data) }
    var usage by remember(data) { mutableStateOf<String?>(null) }
    var usageAttempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(drive, usageAttempt) {
        if (drive) {
            usage = try {
                val response = data.operation("driveUsage", JSONObject())
                if (response.optString("status") == "ok") {
                    "已用 " + sizeLabel(response.getJSONObject("data").getLong("bytes"))
                } else "重查用量"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { "重查用量" }
        }
    }
    val rows = listing.result?.rows.orEmpty()
    val publishers = remember(textbooks, rows) {
        if (textbooks) rows.mapNotNull { it.valueOfField("publisher") }.distinct() else emptyList()
    }
    var publisher by remember(frame, frame.keyword) { mutableStateOf<String?>(null) }
    val selectedPublisher = publisher?.takeIf { publishers.size > 1 && it in publishers }
    val filter = if (department) keyword else ""
    val shown = remember(rows, filter, selectedPublisher) {
        when {
            selectedPublisher != null -> rows.filter { it.valueOfField("publisher") == selectedPublisher }
            filter.isNotEmpty() -> rows.filter { row ->
                listOf("name", "phone").any { row.valueOfField(it)?.contains(filter, true) == true }
            }
            else -> rows
        }
    }
    LaunchedEffect(filter) { if (department) departments.scroll.scrollToItem(0) }
    Column(Modifier.fillMaxSize().imePadding().padding(16.dp, 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (editing) {
            val hint = when {
                drive -> "在当前文件夹搜索"
                textbooks -> "输入书名或部分书名"
                department -> "输入院系、部门或电话"
                else -> "输入教师姓名"
            }
            ResourceSearch(frame, hint, ::closeSearch, {
                if (active && !department) resetSearch() else frame.draft = ""
            }) { submit(frame.draft) }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
                val upGuide = if (drive && trail.size > 1 && !active) Modifier.guideTarget("academic.folder.1") else Modifier
                val backLabel = when {
                    active && textbooks -> "返回教材检索"
                    active -> "清除搜索"
                    drive && trail.size > 1 -> "上一级"
                    else -> "返回"
                }
                LauncherIconButton(::up, Modifier.skinPill().then(upGuide)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, backLabel, tint = profileInk)
                }
                val title = when {
                    drive -> "思源网盘"
                    textbooks -> "教材检索"
                    else -> "校园通讯录"
                }
                Text(title, Modifier.weight(1f), style = look.title, color = ink, fontWeight = FontWeight.Bold)
                val searchGuide = when {
                    drive -> "academic.drive.1"
                    textbooks -> "campus.operation.textbooks.1"
                    department -> "academic.departments.1"
                    else -> "academic.teachers.1"
                }
                val searchLabel = when {
                    drive -> "搜索文件"
                    textbooks -> "按书名检索"
                    department -> "搜索院系或电话"
                    else -> "搜索教师"
                }
                val search = Modifier.skinPill().guideTarget(searchGuide)
                if (textbooks && !active) {
                    LauncherTextButton({ editing = true }, search) { Text(searchLabel) }
                } else {
                    LauncherIconButton({ editing = true }, search) {
                        Icon(Icons.Rounded.Search, searchLabel, tint = look.accent)
                    }
                    val refreshGuide = if (drive && trail.size == 1) Modifier.guideTarget("academic.usage.1") else Modifier
                    LauncherIconButton({ listing.page = 1; listing.change++; usageAttempt++ },
                        Modifier.skinPill().then(refreshGuide), enabled = !listing.busy) {
                        Icon(Icons.Rounded.Refresh, "刷新", tint = look.accent)
                    }
                }
            }
            if (directory) {
                Row(Modifier.fillMaxWidth().skinPanel(print = false), horizontalArrangement = Arrangement.SpaceEvenly) {
                    CampusFilter("找老师", !department) {
                        department = false
                        if (lookup.keyword.isBlank()) editing = true
                    }
                    CampusFilter("院系与部门", department) { department = true }
                }
            }
        }
        if (textbooks && !active) {
            TextbookStart(target, ink, startScroll, ::submit, open)
            return@Column
        }
        LazyColumn(Modifier.weight(1f), state = listing.scroll, verticalArrangement = Arrangement.spacedBy(7.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val heading = when {
                        drive && active -> "${folder.name} · “$keyword”"
                        drive -> folder.name
                        textbooks -> "“$keyword”" + when {
                            rows.isEmpty() -> ""
                            selectedPublisher != null -> " · 已筛出 ${shown.size} / ${rows.size} 本"
                            else -> " · 已加载 ${rows.size} 本"
                        }
                        browse -> "院系与部门电话"
                        department && active -> "“$keyword” · ${shown.size} 项"
                        department -> "院系与部门 · " + shown.size
                        else -> "“$keyword”" + (listing.result?.total?.let { " · $it 位教师" } ?: "")
                    }
                    Text(heading, Modifier.weight(1f), color = ink, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (active && !editing) LauncherTextButton(::resetSearch) {
                        Text(if (textbooks) "重新选书" else "清除搜索", color = ink)
                    }
                    else if (drive && trail.size > 1) LauncherTextButton({ while (trail.size > 1) trail.removeAt(trail.lastIndex) }) { Text("回到根目录", color = ink) }
                    else if (drive && usage != null) LauncherTextButton({ usageAttempt++ }) { Text(usage.orEmpty(), color = ink) }
                }
            }
            if (textbooks) item {
                Text("搜索结果不代表老师指定的教材，请核对书名、作者和版本。", color = ink,
                    fontSize = 14.sp, modifier = Modifier.padding(bottom = Spacing.caption))
            }
            if (publishers.size > 1) item {
                LazyRow(Modifier.fillMaxWidth().skinPanel(print = false), contentPadding = PaddingValues(horizontal = 5.dp)) {
                    item { CampusFilter("全部出版社", selectedPublisher == null) { publisher = null } }
                    items(publishers) { name -> CampusFilter(name, name == selectedPublisher) { publisher = name } }
                }
            }
            if (listing.busy && rows.isEmpty()) item { LinearProgressIndicator(Modifier.fillMaxWidth(), color = look.accent) }
            if (listing.error == null && !listing.busy && listing.result != null && shown.isEmpty()) item {
                LauncherCard {
                    val empty = when {
                        drive && frame.keyword.isBlank() -> "文件夹为空"
                        textbooks -> "没有找到匹配的教材。试试去掉版次、卷册或书名号。"
                        listing === departments && !active -> "暂无院系与部门电话，可以按姓名找老师。"
                        else -> "没有匹配结果，请换个关键词"
                    }
                    Text(empty, Modifier.padding(18.dp), color = profileMuted)
                }
            }
            items(shown) { row ->
                val isFolder = drive && row.optBoolean("is_folder")
                val name = if (textbooks) requireNotNull(row.bookTitle()) else row.valueOfField("name") ?: "名称未提供"
                val subtitle = when {
                    isFolder -> "文件夹"
                    drive -> sizeLabel(row.optLong("size", -1))
                    textbooks -> listOfNotNull(row.valueOfField("author"), row.valueOfField("publisher")).joinToString(" · ")
                    listing === departments -> row.valueOfField("phone") ?: "暂未提供电话"
                    else -> listOfNotNull(row.valueOfField("department"), row.valueOfField("professionalTitle"),
                        row.valueOfField("office") ?: row.valueOfField("position")).distinct().joinToString(" · ")
                }
                val canOpen = when {
                    listing === departments -> row.valueOfField("phone") != null
                    textbooks -> bookFields.any { row.valueOfField(it.first) != null }
                    else -> true
                }
                LauncherCard {
                    val action = if (!canOpen) Modifier else Modifier.clickable {
                        focus.clearFocus()
                        val id = row.optLong("id")
                        if (isFolder && id > 0 && trail.none { it.id == id }) trail.add(DriveFolder(id, name))
                        else selected = row
                    }
                    Row(Modifier.fillMaxWidth().then(action).padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val symbol = when {
                            isFolder -> Icons.Rounded.Folder
                            drive -> Icons.Rounded.Description
                            textbooks -> Icons.AutoMirrored.Rounded.MenuBook
                            listing === departments -> Icons.Rounded.Business
                            else -> Icons.Rounded.Person
                        }
                        Box(Modifier.size(40.dp).background(look.mist, cellShape), contentAlignment = Alignment.Center) {
                            Icon(symbol, null, tint = look.accent)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(name, fontWeight = FontWeight.SemiBold, maxLines = if (canOpen) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
                            if (subtitle.isNotBlank()) Text(subtitle, color = profileMuted, fontSize = 13.sp,
                                maxLines = if (textbooks) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
                        }
                        if (canOpen) Icon(Icons.Rounded.ChevronRight, null, tint = profileMuted)
                    }
                }
            }
            if (listing.error != null) item {
                LauncherCard {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(listing.error.orEmpty(), Modifier.weight(1f))
                        LauncherTextButton({ listing.change++ }) { Text("重试") }
                    }
                }
            } else if (listing.result?.more == true) item {
                LauncherOutlinedButton({ listing.page++; listing.change++ }, Modifier.fillMaxWidth(), enabled = !listing.busy) {
                    Text(if (listing.busy) "正在加载…" else "加载更多")
                }
            }
            if (drive && trail.size == 1) item {
                Row {
                    LauncherTextButton({ open("textbooks", JSONObject()) }) { Text("教材检索", color = ink) }
                    LauncherTextButton({ open("storage", JSONObject()) }) { Text("学堂存储", color = ink) }
                }
            }
            if (textbooks) item { RelatedServices(target.item, emptyMap(), open) }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
    selected?.let { row ->
        val title = if (textbooks) row.bookTitle() else row.valueOfField("name")
        LauncherSheet(title ?: "详情", { selected = null }) {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (drive) {
                        Text("位置　" + trail.joinToString(" / ") { it.name })
                        Text(if (row.optBoolean("is_folder")) "文件夹" else "大小　" + sizeLabel(row.optLong("size", -1)))
                    } else {
                        val fields = if (textbooks) bookFields else listOf("department" to "院系", "professionalTitle" to "职称", "position" to "职务",
                            "phone" to "电话", "email" to "邮箱", "office" to "办公地点", "research" to "研究方向",
                            "degree" to "学位", "discipline" to "学科", "nameEn" to "英文名")
                        fields.forEach { (k, label) ->
                            row.valueOfField(k)?.let { value -> Text("$label　$value", color = profileInk) }
                        }
                    }
                }
            }
        }
    }
}
