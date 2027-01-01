package cn.xjtu.launcher.feature.campus

import org.json.JSONObject
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import cn.xjtu.launcher.design.*
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.PlaylistAddCheck
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import cn.xjtu.launcher.design.components.LauncherIconButton
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.CampusData
import cn.xjtu.launcher.design.components.LauncherCard
import cn.xjtu.launcher.guides.guideTarget

internal enum class Service(val label: String, val icon: ImageVector, val kind: String, val scope: String) {
    Grades("成绩", Icons.Rounded.School, "grades", "各学期成绩、考试、学分与评教"),
    Exams("考试", Icons.Rounded.Event, "exams", "本学期考试安排"),
    Homework("作业", Icons.AutoMirrored.Rounded.Assignment, "homework", "思源学堂 · 待交作业与提交记录"),
    Classes("课表", Icons.Rounded.CalendarMonth, "", "查看周课表"),
    Selection("选课", Icons.AutoMirrored.Rounded.PlaylistAddCheck, "selection", "学业进度、课程检索与志愿预排"),
    Wallet("校园卡", Icons.Rounded.AccountBalanceWallet, "wallet", "余额与收支明细"),
    Rooms("空闲教室", Icons.Rounded.Apartment, "rooms", "按校区、楼宇和节次筛选"),
    Library("图书馆", Icons.Rounded.LocalLibrary, "seats", "3D 选座、扫码与我的预约"),
    Notices("校园公告", Icons.Rounded.Campaign, "notices", "校内通知与原文")
}

private val academicServices = listOf(Service.Grades, Service.Homework, Service.Classes)
private val tools = listOf(Service.Library, Service.Wallet, Service.Rooms, Service.Selection, Service.Notices)

@Composable
internal fun AcademicShortcuts(open: (Service) -> Unit) {
    val look = LocalLook.current
    val grades = "成绩与考试"
    val labelSize = 13.sp
    BoxWithConstraints(Modifier.fillMaxWidth().skinPanel(strong = true).padding(Spacing.caption, Spacing.related)) {
        // Share the width equally unless the longer title needs room. Leave two full touch targets.
        val preferred = with(LocalDensity.current) { labelSize.toDp() * grades.length } + Spacing.related
        val gradesWidth = maxOf(maxWidth / academicServices.size, minOf(preferred, maxWidth - 48.dp * 2))
        Row(Modifier.fillMaxWidth()) {
            academicServices.forEach { item ->
                val iconShape = RoundedCornerShape(15.dp)
                val feedback = PressFeedback(color = look.accent, scale = .96f, shape = iconShape,
                    visualWidth = 40.dp, visualHeight = 40.dp, top = Spacing.caption)
                val slot = if (item == Service.Grades) Modifier.width(gradesWidth) else Modifier.weight(1f)
                Column(slot.clickable(interactionSource = null, indication = feedback) { open(item) }
                    .padding(vertical = Spacing.caption), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(40.dp).then(if (look.glass) Modifier.skinPill(iconShape)
                        else Modifier.background(look.mist, iconShape)), contentAlignment = Alignment.Center) {
                        Icon(item.icon, null, tint = look.accent)
                    }
                    Spacer(Modifier.height(Spacing.caption))
                    Text(if (item == Service.Grades) grades else item.label, fontSize = labelSize, color = profileInk,
                        fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

private val frequentOperations = setOf("drive", "busLines", "attendance", "venueProjects", "tasks")
private val operationSynonyms = mapOf(
    "courses" to listOf("课程查询", "查课", "我的课", "课程与作业", "思源学堂", "课程号", "课程编号"),
    "activities" to listOf("课程资料", "活动与资料", "课件"), "textbooks" to listOf("找书", "教材查询"),
    "teachers" to listOf("通讯录", "老师", "校园黄页"), "departments" to listOf("院系", "部门电话"),
    "driveUsage" to listOf("网盘容量"), "busBookings" to listOf("校车预约记录", "校车订单"),
    "messages" to listOf("收件箱"), "history" to listOf("消息记录"),
    "myServices" to listOf("找服务"), "reservations" to listOf("查预约"),
    "leavePreview" to listOf("请假", "病假", "事假"), "leaveHistory" to listOf("请假进度", "审批进度"),
    "applyLeave" to listOf("填写申请", "提交请假"), "withdrawLeave" to listOf("撤销请假")
)

internal fun Service.matchesCampusSearch(term: String): Boolean {
    if (term.isEmpty()) return this != Service.Exams
    if (label.contains(term) || scope.contains(term)) return true
    return when (this) {
        Service.Wallet -> term in listOf("生活", "账单", "消费", "流水", "收支", "校园卡余额", "消费记录")
        Service.Library -> term in listOf("生活", "选座", "换座", "签到", "座位预约")
        Service.Notices -> term == "生活"
        Service.Grades -> term in listOf("教务", "成绩与考试", "学期成绩", "当前学期", "移动教务成绩")
        Service.Selection -> term in listOf("教务", "全校课程", "课程查询", "课程库", "预选", "预排课表")
        Service.Rooms, Service.Classes -> term == "教务"
        Service.Homework -> term == "学堂"
        else -> false
    }
}

// A broad search opens the task's main view. Exact catalog titles still reach individual steps.
internal fun Operation.matchesCampusSearch(term: String): Boolean {
    if (term.isEmpty()) return kind in frequentOperations
    if (kind in setOf("balance", "mobileGrades", "termGrades") &&
        (Service.Wallet.matchesCampusSearch(term) || Service.Grades.matchesCampusSearch(term))) return false
    val owner = serviceGroups.firstOrNull { kind in it.kinds }
    if (owner != null && (term == group || term == owner.title || term == section)) {
        return kind == owner.kinds.first() && kind != "balance"
    }
    if (term == group && group == "教务") return kind in setOf("attendance", "enrollment")
    if (term in operationSynonyms[kind].orEmpty()) return true
    if (term == "请假") return kind == "leavePreview"
    return title.contains(term) || (owner?.kinds?.firstOrNull() == kind && owner.title.contains(term))
}

// The parent reads the same route as Campus so it can lay out the dock on the first frame back.
internal class CampusNavigation(
    val service: MutableState<Service?>,
    val searching: MutableState<Boolean>
) {
    val history = mutableStateListOf<Destination>()
    val secondary get() = service.value != null || searching.value || history.isNotEmpty()
    val mapService get() = service.value?.takeIf { it == Service.Library || it == Service.Rooms || it == Service.Selection }
}

@Composable
internal fun rememberCampusNavigation(owner: Any?, shortcut: String? = null): CampusNavigation {
    val service = rememberSaveable(owner, shortcut) {
        mutableStateOf(when (shortcut) {
            "思源学堂" -> Service.Homework
            else -> Service.entries.firstOrNull { it.label == shortcut && it != Service.Classes }
        })
    }
    val searching = rememberSaveable(owner, shortcut) { mutableStateOf(shortcut == "搜索") }
    return remember(owner, shortcut) { CampusNavigation(service, searching) }
}

@Composable
internal fun Campus(
    wallpaper: Boolean, data: CampusData, shortcut: String? = null, closeShortcut: () -> Unit = {},
    navigation: CampusNavigation = rememberCampusNavigation(data, shortcut), openWeek: () -> Unit
) {
    var service by navigation.service
    var searching by navigation.searching
    var query by rememberSaveable { mutableStateOf("") }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun closeSearchInput() {
        if (searching) {
            focusManager.clearFocus(force = true)
            keyboard?.hide()
        }
    }
    val look = LocalLook.current
    val ink = if (wallpaper) look.foreground else profileInk
    var category by rememberSaveable { mutableStateOf("常用") }
    var menu by remember(data) { mutableStateOf(emptyList<Operation>()) }
    val history = navigation.history
    var catalogRetry by remember(data) { mutableIntStateOf(0) }
    var catalogFailed by remember(data) { mutableStateOf(false) }
    LaunchedEffect(data, catalogRetry) {
        catalogFailed = false
        menu = loadOperations()
        catalogFailed = menu.isEmpty()
    }
    val saved = rememberSaveableStateHolder()
    fun openAction(kind: String, initial: JSONObject = JSONObject()) {
        menu.firstOrNull { it.kind == kind && kind != "identity" }?.let { history.add(Destination(it, initial)) }
    }
    if (history.isNotEmpty()) {
        val target = history.last()
        fun pop() {
            if (history.lastOrNull() === target) {
                saved.removeState(target.stateKey)
                history.removeAt(history.lastIndex)
            }
        }
        BackHandler { pop() }
        CompositionLocalProvider(LocalServiceMenu provides menu) {
            saved.SaveableStateProvider(target.stateKey) {
                key(target) { OperationPage(target, data, ink, ::pop, ::openAction) }
            }
        }
        return
    }
    fun dismissService() {
        if (shortcut != null && !searching) closeShortcut() else service = null
    }
    BackHandler(service != null || searching) {
        if (shortcut != null && (service == null || !searching)) return@BackHandler closeShortcut()
        if (service != null) service = null else searching = false
    }
    fun open(item: Service) {
        closeSearchInput()
        if (item == Service.Classes) {
            searching = false
            openWeek()
        } else service = item
    }
    fun selectCategory(name: String) {
        if (name == "学堂") open(Service.Homework) else category = name
    }
    val backLabel = when {
        searching -> "返回搜索"
        shortcut != null -> "返回首页"
        else -> "返回校园"
    }
    // A fading WebView remains interactive and resizes as the dock comes back.
    navigation.mapService?.let { page ->
        CampusTool(page, ink, data.tools, backLabel, openWeek = { open(Service.Classes) },
            openCampusAction = { openAction(it) }, back = ::dismissService)
        return
    }
    Crossfade(service, label = "campusPage") { page ->
        if (page == null) saved.SaveableStateProvider("menu") {
            val split = landscape && !searching
            // Crossfade also composes the outgoing menu while a service opens.
            val activeMenu = service == null
            val categoryGuide = if (activeMenu && !searching) Modifier.guideTarget("campus.categories.1") else Modifier
            Column(Modifier.fillMaxSize().then(if (split) Modifier else Modifier.verticalScroll(rememberScrollState()))
                .padding(horizontal = if (split) 12.dp else 16.dp, vertical = if (split) 6.dp else 16.dp)) {
                if (searching) {
                    val focus = remember { FocusRequester() }
                    TextField(
                        query, { query = it },
                        Modifier.fillMaxWidth().skinPanel(print = false).focusRequester(focus)
                            .then(if (activeMenu) Modifier.guideTarget("campus.query.1") else Modifier),
                        singleLine = true, placeholder = { Text("搜索成绩、教室、思源学堂…") },
                        leadingIcon = { Icon(Icons.Rounded.Search, null) },
                        trailingIcon = {
                            LauncherIconButton({ closeSearchInput(); searching = false }) { Icon(Icons.Rounded.Close, "关闭搜索") }
                        },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent
                        )
                    )
                    LaunchedEffect(focus) { if (query.isEmpty()) focus.requestFocus() }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("校园", color = ink, style = if (split) MaterialTheme.typography.titleLarge else look.title,
                                fontWeight = FontWeight.Bold)
                            if (!split) Text("学习与生活服务", color = ink.copy(alpha = .85f), fontSize = 14.sp)
                        }
                        LauncherIconButton({ query = ""; searching = true },
                            Modifier.skinPill().then(if (activeMenu) Modifier.guideTarget("campus.search.1") else Modifier),
                            waveColor = look.accent) {
                            Icon(Icons.Rounded.Search, "搜索服务", tint = profileInk)
                        }
                    }
                }
                Spacer(Modifier.height(if (split) 6.dp else Spacing.content))
                if (!searching && !split) AcademicShortcuts(::open)
                if (!searching && !split) CategoryTabs(category, ::selectCategory, categoryGuide)
                val term = query.trim()
                val matches = when {
                    searching -> Service.entries.filter { it.matchesCampusSearch(term) }
                    split && category == "常用" -> academicServices + tools
                    split && category == "教务" -> listOf(Service.Grades, Service.Classes, Service.Selection, Service.Rooms)
                    category == "常用" -> tools
                    category == "生活" -> listOf(Service.Library, Service.Wallet, Service.Notices)
                    category == "教务" -> listOf(Service.Selection, Service.Rooms)
                    else -> emptyList()
                }
                val byPurpose = !searching && category in listOf("生活", "体育", "办事")
                val extra = menu.filter { item ->
                    when {
                        item.kind == "identity" || item.kind == "term" -> false
                        searching -> item.matchesCampusSearch(term)
                        category == "常用" -> item.kind in frequentOperations
                        byPurpose -> false
                        else -> item.group == category && item.kind !in
                            listOf("mobileGrades", "termGrades", "termExams", "credits", "evaluations", "punches")
                    }
                }
                val grouped = extra.groupBy {
                    when {
                        searching && term.isEmpty() -> "常用查询"
                        searching -> serviceGroups.firstOrNull { group -> it.kind in group.kinds }?.title ?: it.section
                        category == "常用" || category == "教务" -> ""
                        else -> it.section
                    }
                }
                @Composable fun Services() {
                    if (catalogFailed) LauncherCard {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("部分校园服务未能载入", Modifier.weight(1f))
                            cn.xjtu.launcher.design.components.LauncherTextButton({ catalogRetry++ }) { Text("重试") }
                        }
                    }
                    if (!split && !searching && matches.isNotEmpty()) Text(category + "服务", Modifier.padding(top = Spacing.page, bottom = Spacing.related), color = ink, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                    if (matches.isNotEmpty() || (extra.isEmpty() && !byPurpose)) LauncherCard {
                        Column {
                            if (!catalogFailed && matches.isEmpty() && extra.isEmpty()) Text("没有匹配的服务", Modifier.padding(20.dp), color = profileMuted)
                            matches.forEachIndexed { index, item ->
                                if (index > 0) HorizontalDivider(Modifier.padding(start = 64.dp), color = profileMuted.copy(alpha = .12f))
                                Row(Modifier.fillMaxWidth().clip(rowShape).clickable { open(item) }.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.content)) {
                                    Box(Modifier.size(36.dp).then(if (look.glass) Modifier.skinPill(cellShape) else Modifier.background(look.mist, cellShape)), contentAlignment = Alignment.Center) {
                                        Icon(item.icon, null, tint = look.accent, modifier = Modifier.size(21.dp))
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(if (!searching && item == Service.Grades) "成绩与考试" else item.label,
                                            fontWeight = FontWeight.SemiBold)
                                        Text(item.scope, color = profileMuted, fontSize = 13.sp)
                                    }
                                    Icon(Icons.Rounded.ChevronRight, null, tint = profileMuted.copy(alpha = .65f))
                                }
                            }
                            grouped[""]?.forEach { item ->
                                HorizontalDivider(Modifier.padding(start = 64.dp), color = profileMuted.copy(alpha = .12f))
                                OperationRow(item) { history.add(Destination(item)) }
                            }
                        }
                    }
                    if (byPurpose) {
                        // The full wallet includes balance, custom date ranges and coupons.
                        val items = if (category == "生活") menu.filterNot { it.kind in setOf("balance", "transactions", "coupons") } else menu
                        CampusGroups(items, category, ink) { history.add(Destination(it)) }
                    }
                    grouped.forEach { (label, entries) ->
                        if (label.isNotBlank()) {
                            Text(label, Modifier.padding(top = Spacing.section, bottom = Spacing.related), color = ink, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            LauncherCard {
                                Column {
                                    entries.forEachIndexed { index, item ->
                                        if (index > 0) HorizontalDivider(Modifier.padding(start = 64.dp), color = profileMuted.copy(alpha = .12f))
                                        OperationRow(item) {
                                            closeSearchInput()
                                            val initial = JSONObject()
                                            if (searching && item.kind == "leavePreview" && term == "病假") initial.put("type", "sick")
                                            history.add(Destination(item, initial))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (split) SplitPanes(left = .31f, first = {
                    Column(Modifier.fillMaxSize().then(categoryGuide).skinPanel(strong = true)
                        .verticalScroll(rememberScrollState()).padding(6.dp)) {
                        categories.forEach { name ->
                            Row(Modifier.fillMaxWidth().clip(rowShape)
                                .background(if (category == name) look.mist else Color.Transparent)
                                .clickable { selectCategory(name) }.heightIn(min = 46.dp).padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(name, Modifier.weight(1f), color = if (category == name) look.accent else profileInk,
                                    fontWeight = FontWeight.SemiBold)
                                if (category == name) Icon(Icons.Rounded.ChevronRight, null, tint = look.accent)
                            }
                        }
                    }
                }, second = {
                    key(category) { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { Services() } }
                }) else Services()
            }
        } else saved.SaveableStateProvider(page.name) {
            when (page) {
                Service.Homework -> HomeworkHub(data, ink, backLabel, ::dismissService, ::openAction)
                Service.Grades, Service.Exams -> AcademicHub(data, ink, menu, page, backLabel, ::dismissService, ::openAction)
                else -> CampusTool(page, ink, data.tools, backLabel, openWeek = { open(Service.Classes) },
                    openCampusAction = { openAction(it) }, back = ::dismissService)
            }
        }
    }
}
