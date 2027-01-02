package cn.xjtu.launcher.feature.campus

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.launch
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.PlaylistAddCheck
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import cn.xjtu.launcher.guides.PauseGuides
import cn.xjtu.launcher.guides.guideTarget
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

internal enum class Service(val label: String, val icon: ImageVector, val kind: String, val scope: String) {
    Grades("成绩", Icons.Rounded.School, "grades", "各学期成绩、考试、学分与评教"),
    Exams("考试", Icons.Rounded.Event, "exams", "本学期考试安排"),
    Homework("作业", Icons.AutoMirrored.Rounded.Assignment, "homework", "思源学堂 · 待交作业与提交记录"),
    Classes("课表", Icons.Rounded.CalendarMonth, "", "查看周课表"),
    Selection("选课", Icons.AutoMirrored.Rounded.PlaylistAddCheck, "selection", "学业进度、课程检索与志愿预排"),
    Wallet("校园卡", Icons.Rounded.AccountBalanceWallet, "wallet", "余额、消费分类与充值付款码"),
    Rooms("空闲教室", Icons.Rounded.Apartment, "rooms", "按校区、楼宇和节次筛选"),
    Library("图书馆", Icons.Rounded.LocalLibrary, "seats", "2D/3D 选座、扫码与我的预约"),
    Notices("校园公告", Icons.Rounded.Campaign, "notices", "校内通知与原文")
}

private val academicServices = listOf(Service.Grades, Service.Homework, Service.Classes)
private val tools = listOf(Service.Library, Service.Wallet, Service.Rooms, Service.Selection, Service.Notices)

private enum class CampusTab(val title: String) {
    OVERVIEW("总览"),
    ACADEMICS("学业"),
    LIFE("生活与服务")
}

@Composable
internal fun AcademicShortcuts(open: (Service) -> Unit) {
    val look = LocalLook.current
    val grades = "成绩与考试"
    val labelSize = 13.sp
    BoxWithConstraints(Modifier.fillMaxWidth().skinPanel(strong = true).padding(Spacing.caption, Spacing.related)) {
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
        Service.Wallet -> term in listOf("生活", "账单", "消费", "流水", "收支", "校园卡余额", "消费记录", "付款码", "充值", "电费", "洗浴")
        Service.Library -> term in listOf("生活", "选座", "换座", "签到", "座位预约")
        Service.Notices -> term == "生活"
        Service.Grades -> term in listOf("教务", "成绩与考试", "学期成绩", "当前学期", "移动教务成绩", "绩点", "GPA")
        Service.Selection -> term in listOf("教务", "全校课程", "课程查询", "课程库", "预选", "预排课表")
        Service.Rooms, Service.Classes -> term == "教务"
        Service.Homework -> term == "学堂"
        else -> false
    }
}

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

internal class CampusNavigation(
    val service: MutableState<Service?>,
    val searching: MutableState<Boolean>,
    val calendarOpen: MutableState<Boolean> = mutableStateOf(false),
    val runningOpen: MutableState<Boolean> = mutableStateOf(false),
    val electricityOpen: MutableState<Boolean> = mutableStateOf(false),
    val sportsCourseOpen: MutableState<Boolean> = mutableStateOf(false),
    val fitnessOpen: MutableState<Boolean> = mutableStateOf(false)
) {
    val history = mutableStateListOf<Destination>()
    val secondary get() = service.value != null || searching.value || history.isNotEmpty() ||
        calendarOpen.value || runningOpen.value || electricityOpen.value ||
        sportsCourseOpen.value || fitnessOpen.value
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
    val calendarOpen = rememberSaveable(owner) { mutableStateOf(false) }
    val runningOpen = rememberSaveable(owner) { mutableStateOf(false) }
    val electricityOpen = rememberSaveable(owner) { mutableStateOf(false) }
    val sportsCourseOpen = rememberSaveable(owner) { mutableStateOf(false) }
    val fitnessOpen = rememberSaveable(owner) { mutableStateOf(false) }
    return remember(owner, shortcut) {
        CampusNavigation(service, searching, calendarOpen, runningOpen, electricityOpen, sportsCourseOpen, fitnessOpen)
    }
}

@Composable
internal fun Campus(
    wallpaper: Boolean,
    data: CampusData,
    shortcut: String? = null,
    closeShortcut: () -> Unit = {},
    navigation: CampusNavigation = rememberCampusNavigation(data, shortcut),
    termStart: LocalDate? = null,
    openWeek: () -> Unit
) {
    val context = LocalContext.current
    val accountKey = LocalAccountKey.current
    var service by navigation.service
    var searching by navigation.searching
    var showCalendarPage by navigation.calendarOpen
    var showRunningPage by navigation.runningOpen
    var showElectricityPage by navigation.electricityOpen
    var showSportsCoursePage by navigation.sportsCourseOpen
    var showFitnessPage by navigation.fitnessOpen
    var initialWalletCategory by remember { mutableStateOf<SpendingCategory?>(null) }
    var selectedTab by rememberSaveable { mutableStateOf(CampusTab.OVERVIEW) }
    var showPlanSheet by rememberSaveable { mutableStateOf(false) }
    var showCardQuickSheet by remember { mutableStateOf(false) }
    var cardWebAction by remember { mutableStateOf<CardJumpAction?>(null) }

    val planPrefs = remember(context) {
        runCatching { context.getSharedPreferences("study_plans", Context.MODE_PRIVATE) }.getOrNull()
    }
    val planStore = remember(planPrefs, accountKey) { StudyPlanStore(planPrefs, accountKey) }
    val nowMs = campusNow()
    val today = nowMs.campusTime().toLocalDate()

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
    var runningInitialTab by rememberSaveable { mutableStateOf(RunningSubTab.RECORDS) }
    val runningHubKinds = setOf("runningTerms", "runningRules", "runningScore", "runningRecords")
    val sportsCourseKinds = setOf("sportsGrades", "sportsStudent")
    val fitnessHubKinds = setOf("fitnessYears", "fitnessReport")
    fun openOperation(op: Operation, initial: JSONObject = JSONObject()) {
        closeSearchInput()
        when (op.kind) {
            in runningHubKinds -> {
                history.clear()
                runningInitialTab = if (op.kind == "runningRules") RunningSubTab.RULES else RunningSubTab.RECORDS
                showRunningPage = true
            }
            in sportsCourseKinds -> {
                history.clear()
                showFitnessPage = false
                showSportsCoursePage = true
            }
            in fitnessHubKinds -> {
                history.clear()
                showSportsCoursePage = false
                showFitnessPage = true
            }
            else -> history.add(Destination(op, initial))
        }
    }
    fun openAction(kind: String, initial: JSONObject = JSONObject()): Boolean {
        when (kind) {
            in runningHubKinds -> {
                closeSearchInput()
                history.clear()
                runningInitialTab = if (kind == "runningRules") RunningSubTab.RULES else RunningSubTab.RECORDS
                showRunningPage = true
                return true
            }
            in sportsCourseKinds -> {
                closeSearchInput()
                history.clear()
                showFitnessPage = false
                showSportsCoursePage = true
                return true
            }
            in fitnessHubKinds -> {
                closeSearchInput()
                history.clear()
                showSportsCoursePage = false
                showFitnessPage = true
                return true
            }
        }
        val op = menu.firstOrNull { it.kind == kind && kind != "identity" } ?: return false
        openOperation(op, initial)
        return true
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
                key(target) {
                    CompositionLocalProvider(LocalCampusTermStart provides termStart) {
                        OperationPage(target, data, ink, ::pop) { k, init -> openAction(k, init) }
                    }
                }
            }
        }
        return
    }

    fun dismissService() {
        initialWalletCategory = null
        showCalendarPage = false
        showRunningPage = false
        showElectricityPage = false
        showSportsCoursePage = false
        showFitnessPage = false
        if (shortcut != null && !searching) closeShortcut() else service = null
    }
    BackHandler(
        service != null || searching || showCalendarPage || showRunningPage ||
            showElectricityPage || showSportsCoursePage || showFitnessPage
    ) {
        if (shortcut != null && (service == null || !searching) &&
            !showCalendarPage && !showRunningPage && !showElectricityPage &&
            !showSportsCoursePage && !showFitnessPage
        ) {
            return@BackHandler closeShortcut()
        }
        when {
            showSportsCoursePage -> showSportsCoursePage = false
            showFitnessPage -> showFitnessPage = false
            showElectricityPage -> showElectricityPage = false
            showCalendarPage -> showCalendarPage = false
            showRunningPage -> showRunningPage = false
            service != null -> {
                initialWalletCategory = null
                service = null
            }
            else -> searching = false
        }
    }
    fun open(item: Service, walletCategory: SpendingCategory? = null) {
        closeSearchInput()
        if (item == Service.Classes) {
            searching = false
            openWeek()
        } else {
            initialWalletCategory = walletCategory
            service = item
        }
    }
    val backLabel = when {
        searching -> "返回搜索"
        shortcut != null -> "返回首页"
        else -> "返回校园"
    }

    if (showSportsCoursePage) {
        SportsCourseScreen(
            data = data,
            ink = ink,
            backLabel = if (showRunningPage) "返回校园跑" else backLabel,
            onOpenRunning = {
                showSportsCoursePage = false
                showRunningPage = true
            },
            onOpenFitness = {
                showSportsCoursePage = false
                showFitnessPage = true
            },
            back = { showSportsCoursePage = false }
        )
        return
    }

    if (showFitnessPage) {
        FitnessHubScreen(
            data = data,
            ink = ink,
            backLabel = if (showRunningPage) "返回校园跑" else backLabel,
            onOpenAction = { kind ->
                showFitnessPage = false
                openAction(kind)
            },
            back = { showFitnessPage = false }
        )
        return
    }

    if (showElectricityPage) {
        DormElectricityScreen(
            data = data,
            ink = ink,
            backLabel = backLabel,
            onOpenLedger = {
                showElectricityPage = false
                open(Service.Wallet, walletCategory = SpendingCategory.UTILITY_NET)
            },
            back = { showElectricityPage = false }
        )
        return
    }

    if (showCalendarPage) {
        CalendarInfoScreen(ink = ink, today = today, termStart = termStart, backLabel = backLabel) {
            showCalendarPage = false
        }
        return
    }

    if (showRunningPage) {
        RunningHubScreen(
            data = data,
            ink = ink,
            backLabel = backLabel,
            initialTab = runningInitialTab,
            openExemption = { openAction("runningExemption") },
            openSportsGrades = { showSportsCoursePage = true },
            openFitness = { showFitnessPage = true },
            back = { showRunningPage = false }
        )
        return
    }

    // A fading WebView remains interactive and resizes as the dock comes back.
    navigation.mapService?.let { page ->
        CampusTool(
            page, ink, data.tools, backLabel,
            openWeek = { open(Service.Classes) },
            openCampusAction = { openAction(it) },
            initialWalletCategory = initialWalletCategory,
            back = ::dismissService
        )
        return
    }

    Crossfade(service, label = "campusPage") { page ->
        if (page == null) saved.SaveableStateProvider("menu") {
            val split = landscape && !searching
            val activeMenu = service == null
            val categoryGuide = if (activeMenu && !searching) Modifier.guideTarget("campus.categories.1") else Modifier

            Column(
                Modifier
                    .fillMaxSize()
                    .then(if (searching) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(horizontal = if (split) 12.dp else 16.dp, vertical = if (split) 6.dp else 14.dp),
                verticalArrangement = Arrangement.spacedBy(if (split) 8.dp else 14.dp)
            ) {
                if (searching) {
                    val focus = remember { FocusRequester() }
                    TextField(
                        query, { query = it },
                        Modifier
                            .fillMaxWidth()
                            .skinPanel(print = false)
                            .focusRequester(focus)
                            .then(if (activeMenu) Modifier.guideTarget("campus.query.1") else Modifier),
                        singleLine = true,
                        placeholder = { Text("搜索成绩、校园卡、选课、校车、请假…") },
                        leadingIcon = { Icon(Icons.Rounded.Search, null) },
                        trailingIcon = {
                            LauncherIconButton({ closeSearchInput(); searching = false }) {
                                Icon(Icons.Rounded.Close, "关闭搜索")
                            }
                        },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        )
                    )
                    LaunchedEffect(focus) { if (query.isEmpty()) focus.requestFocus() }

                    SearchCatalogContent(
                        query = query,
                        ink = ink,
                        menu = menu,
                        catalogFailed = catalogFailed,
                        onRetryCatalog = { catalogRetry++ },
                        onOpenService = { open(it) },
                        onOpenPlan = { closeSearchInput(); showPlanSheet = true },
                        onOpenCalendar = { closeSearchInput(); showCalendarPage = true },
                        onOpenElectricity = { closeSearchInput(); showElectricityPage = true },
                        onOpenOperation = { item, initial -> openOperation(item, initial) }
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "校园",
                                color = ink,
                                style = if (split) MaterialTheme.typography.titleLarge else look.title,
                                fontWeight = FontWeight.Bold
                            )
                            if (!split) Text("学习与生活服务", color = ink.copy(alpha = .85f), fontSize = 14.sp)
                        }
                        LauncherIconButton(
                            { query = ""; searching = true },
                            Modifier.skinPill().then(if (activeMenu) Modifier.guideTarget("campus.search.1") else Modifier),
                            waveColor = look.accent
                        ) {
                            Icon(Icons.Rounded.Search, "搜索服务", tint = profileInk)
                        }
                    }

                    @Composable
                    fun CurrentTabBody(tab: CampusTab = selectedTab) {
                        when (tab) {
                            CampusTab.OVERVIEW -> OverviewTabContent(
                                ink = ink,
                                today = today,
                                nowMs = nowMs,
                                data = data,
                                planStore = planStore,
                                onOpenService = { open(it) },
                                onOpenCardAction = { cardWebAction = it },
                                onOpenPlanSheet = { showPlanSheet = true }
                            )
                            CampusTab.ACADEMICS -> AcademicsTabContent(
                                ink = ink,
                                today = today,
                                nowMs = nowMs,
                                data = data,
                                menu = menu,
                                onOpenService = { open(it) },
                                onOpenAction = { kind -> openAction(kind) },
                                onOpenCalendar = { showCalendarPage = true }
                            )
                            CampusTab.LIFE -> LifeServicesTabContent(
                                ink = ink,
                                data = data,
                                menu = menu,
                                catalogFailed = catalogFailed,
                                onRetryCatalog = { catalogRetry++ },
                                onOpenService = { svc, cat -> open(svc, cat) },
                                onOpenElectricity = { showElectricityPage = true },
                                onOpenRunning = { showRunningPage = true },
                                onOpenOperation = { op -> openOperation(op) },
                                onOpenAction = { kind -> openAction(kind) }
                            )
                        }
                    }

                    val pagerState = rememberPagerState(initialPage = selectedTab.ordinal) { CampusTab.entries.size }
                    val pagerScope = rememberCoroutineScope()
                    LaunchedEffect(pagerState.currentPage) {
                        val next = CampusTab.entries.getOrNull(pagerState.currentPage)
                        if (next != null && next != selectedTab) selectedTab = next
                    }
                    LaunchedEffect(selectedTab) {
                        if (pagerState.currentPage != selectedTab.ordinal && !pagerState.isScrollInProgress) {
                            pagerState.animateScrollToPage(selectedTab.ordinal)
                        }
                    }

                    @Composable
                    fun PagerTabBody(modifier: Modifier = Modifier) {
                        HorizontalPager(
                            state = pagerState,
                            modifier = modifier,
                            beyondViewportPageCount = 0
                        ) { pageIdx ->
                            val tab = CampusTab.entries[pageIdx]
                            Column(
                                Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(if (split) 12.dp else 14.dp)
                            ) {
                                CurrentTabBody(tab)
                            }
                        }
                    }

                    if (split) {
                        SplitPanes(
                            left = .25f,
                            first = {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .then(categoryGuide)
                                        .skinPanel(strong = true)
                                        .padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    CampusTab.entries.forEach { tab ->
                                        val active = selectedTab == tab
                                        val tabIcon = when (tab) {
                                            CampusTab.OVERVIEW -> Icons.Rounded.Dashboard
                                            CampusTab.ACADEMICS -> Icons.Rounded.School
                                            CampusTab.LIFE -> Icons.Rounded.GridView
                                        }
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(rowShape)
                                                .then(if (active) Modifier.skinPill(rowShape) else Modifier)
                                                .clickable {
                                                    selectedTab = tab
                                                    pagerScope.launch { pagerState.animateScrollToPage(tab.ordinal) }
                                                }
                                                .heightIn(min = 48.dp)
                                                .padding(horizontal = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Icon(
                                                tabIcon,
                                                null,
                                                tint = if (active) look.accent else profileMuted,
                                                modifier = Modifier.size(19.dp)
                                            )
                                            Text(
                                                tab.title,
                                                Modifier.weight(1f),
                                                color = if (active) look.accent else profileInk,
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                                                fontSize = 14.sp
                                            )
                                            if (active) Icon(Icons.Rounded.ChevronRight, null, tint = look.accent, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            },
                            second = {
                                PagerTabBody(Modifier.fillMaxSize())
                            }
                        )
                    } else {
                        CampusSegmentedTabs(
                            selected = selectedTab,
                            position = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                                .coerceIn(0f, (CampusTab.entries.size - 1).toFloat()),
                            modifier = categoryGuide,
                            onSelect = { tab ->
                                selectedTab = tab
                                pagerScope.launch { pagerState.animateScrollToPage(tab.ordinal) }
                            }
                        )
                        PagerTabBody(Modifier.fillMaxWidth().weight(1f))
                    }
                }
            }
        } else saved.SaveableStateProvider(page.name) {
            when (page) {
                Service.Homework -> HomeworkHub(data, ink, backLabel, ::dismissService) { k, init -> openAction(k, init) }
                Service.Grades, Service.Exams -> AcademicHub(
                    data = data,
                    ink = ink,
                    menu = menu,
                    initial = page,
                    backLabel = backLabel,
                    back = ::dismissService,
                    open = { k, init -> openAction(k, init) }
                )
                else -> CampusTool(
                    page, ink, data.tools, backLabel,
                    openWeek = { open(Service.Classes) },
                    openCampusAction = { openAction(it) },
                    initialWalletCategory = initialWalletCategory,
                    back = ::dismissService
                )
            }
        }
    }

    if (showPlanSheet) {
        StudyPlanSheet(
            today = today,
            store = planStore,
            data = data,
            openHomework = {
                showPlanSheet = false
                open(Service.Homework)
            },
            close = { showPlanSheet = false }
        )
    }

    if (showCardQuickSheet) {
        CardQuickActionSheet(
            hasCoupons = menu.any { it.kind == "coupons" },
            onOpenCoupons = {
                showCardQuickSheet = false
                openAction("coupons")
            },
            onOpenWalletAnalytics = {
                showCardQuickSheet = false
                open(Service.Wallet)
            },
            onOpenWeb = { action ->
                showCardQuickSheet = false
                cardWebAction = action
            },
            close = { showCardQuickSheet = false }
        )
    }

    cardWebAction?.let { action ->
        CampusWebPortalDialog(
            target = InAppWebTarget(
                title = if (action == CardJumpAction.PAYMENT_QR) "交大一卡通 · 付款码" else "交大一卡通 · 充值",
                subtitle = "应用内登录一次，之后自动保持会话",
                url = NCARD_SSO_H5_URL
            ),
            onDismiss = { cardWebAction = null }
        )
    }
}

@Composable
private fun CampusSegmentedTabs(
    selected: CampusTab,
    position: Float,
    modifier: Modifier = Modifier,
    onSelect: (CampusTab) -> Unit
) {
    val look = LocalLook.current
    BoxWithConstraints(
        modifier.fillMaxWidth().skinPanel(CircleShape, print = false).padding(5.dp)
    ) {
        val cell = maxWidth / CampusTab.entries.size
        Box(
            Modifier
                .offset(x = cell * position)
                .width(cell)
                .height(42.dp)
                .skinPill()
        )
        Row(Modifier.fillMaxWidth()) {
            CampusTab.entries.forEach { tab ->
                val active = tab == selected
                val tint by animateColorAsState(
                    targetValue = if (active) look.accent else profileInk.copy(alpha = 0.78f),
                    label = "campusTabTint"
                )
                Box(
                    Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(CircleShape)
                        .clickable { onSelect(tab) }
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        tab.title,
                        color = tint,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun OverviewTabContent(
    ink: Color,
    today: LocalDate,
    nowMs: Long,
    data: CampusData,
    planStore: StudyPlanStore,
    onOpenService: (Service) -> Unit,
    onOpenCardAction: (CardJumpAction) -> Unit,
    onOpenPlanSheet: () -> Unit
) {
    val context = LocalContext.current
    val look = LocalLook.current
    val fontScale = LocalDensity.current.fontScale
    val walletPage = data.tools.cached(ToolQuery("wallet"))
    val noticesPage = data.tools.cached(ToolQuery("notices", mapOf("channel" to "dean")))
    val homeworkRows = data.rows("homework")
    val pendingHomeworks = remember(homeworkRows, nowMs, today) {
        homeworkRows.filter { it.event.phase(nowMs, today) != EventPhase.Past }
            .agendaOrder(nowMs, today) { it.event }
    }
    val pendingHomeworkCount = pendingHomeworks.size
    val upcomingHomeworkPreview = remember(pendingHomeworks, nowMs, today) {
        pendingHomeworks.take(2).map { hw ->
            val left = hw.event?.remaining(nowMs, today).orEmpty()
            val course = hw.subtitle.substringBefore(" · ").takeIf { it.isNotBlank() }
            val name = listOfNotNull(course, hw.title).joinToString(" · ")
            name to left
        }
    }
    val todayPlans = planStore.todayItems(today)
    val carryOvers = planStore.carryOverCandidates(today)
    val lowThreshold = remember(context) { readCardLowBalanceThresholdCents(context) }

    // Parse cached balance cents if available for low-balance indicator
    val parsedBalanceCents = remember(walletPage?.summary) {
        walletPage?.summary?.removePrefix("¥")?.removePrefix("−¥")?.toDoubleOrNull()?.let { (it * 100).toLong() }
    }
    val isLowBalance = lowThreshold > 0L && parsedBalanceCents != null && parsedBalanceCents < lowThreshold

    @Composable
    fun BentoSection() {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stackVertically = maxWidth < 336.dp || fontScale >= 1.35f
            if (stackVertically) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OverviewWalletBentoCard(
                        Modifier.fillMaxWidth().heightIn(min = 228.dp),
                        today = today,
                        walletPage = walletPage,
                        isLowBalance = isLowBalance,
                        lowThreshold = lowThreshold,
                        onOpenWallet = { onOpenService(Service.Wallet) },
                        onOpenCardAction = onOpenCardAction
                    )
                    OverviewStudyPlanBentoCard(
                        Modifier.fillMaxWidth().heightIn(min = 210.dp),
                        homeworkLoaded = homeworkRows.isNotEmpty(),
                        pendingHomeworkCount = pendingHomeworkCount,
                        upcomingHomeworks = upcomingHomeworkPreview,
                        plans = todayPlans,
                        carryOverCount = carryOvers.size,
                        onTogglePlan = { planStore.toggleDone(it) },
                        onOpenHomework = { onOpenService(Service.Homework) },
                        onOpenPlanSheet = onOpenPlanSheet
                    )
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Max).heightIn(min = 236.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OverviewWalletBentoCard(
                        Modifier.weight(1f).fillMaxHeight(),
                        today = today,
                        walletPage = walletPage,
                        isLowBalance = isLowBalance,
                        lowThreshold = lowThreshold,
                        onOpenWallet = { onOpenService(Service.Wallet) },
                        onOpenCardAction = onOpenCardAction
                    )
                    OverviewStudyPlanBentoCard(
                        Modifier.weight(1f).fillMaxHeight(),
                        homeworkLoaded = homeworkRows.isNotEmpty(),
                        pendingHomeworkCount = pendingHomeworkCount,
                        upcomingHomeworks = upcomingHomeworkPreview,
                        plans = todayPlans,
                        carryOverCount = carryOvers.size,
                        onTogglePlan = { planStore.toggleDone(it) },
                        onOpenHomework = { onOpenService(Service.Homework) },
                        onOpenPlanSheet = onOpenPlanSheet
                    )
                }
            }
        }
    }

    @Composable
    fun QuickAccessSection() {
        if (!landscape) Text("高频直达", color = ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        CompositionLocalProvider(LocalContentColor provides profileInk) {
            val quickItems = listOf(
                Triple(Service.Library, "图书馆", "2D/3D选座"),
                Triple(Service.Homework, "思源学堂", "课件/作业"),
                Triple(Service.Rooms, "空闲教室", "地图/筛选"),
                Triple(Service.Grades, "成绩与考试", "GPA/倒计时")
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .skinPanel(strong = true)
                    .padding(horizontal = 6.dp, vertical = if (landscape) 8.dp else 12.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                quickItems.forEach { (svc, title, sub) ->
                    val iconShape = RoundedCornerShape(15.dp)
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onOpenService(svc) }
                            .padding(vertical = 4.dp, horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            Modifier
                                .size(if (landscape) 38.dp else 44.dp)
                                .then(
                                    if (look.glass) Modifier.skinPill(iconShape)
                                    else Modifier.background(look.mist, iconShape)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(svc.icon, null, tint = look.accent, modifier = Modifier.size(21.dp))
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            title,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        if (!landscape) {
                            Text(
                                sub,
                                color = profileMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }

    BentoSection()
    QuickAccessSection()

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onOpenService(Service.Notices) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "校园公告",
            color = ink,
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp,
            modifier = Modifier.weight(1f)
        )
        Text("全部", color = ink.copy(alpha = 0.75f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Icon(Icons.Rounded.ChevronRight, null, tint = ink.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
    }

    LauncherCard {
        val previewNotices = noticesPage?.rows.orEmpty().take(2)
        Column(Modifier.fillMaxWidth()) {
            if (previewNotices.isEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onOpenService(Service.Notices) }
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
                        Icon(Icons.Rounded.Campaign, null, tint = look.accent, modifier = Modifier.size(20.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text("查看校内最新通知与原文", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("教务处、学生处、研究生院与网信中心公告", color = profileMuted, fontSize = 12.sp)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = profileMuted.copy(alpha = 0.65f))
                }
            } else {
                previewNotices.forEachIndexed { idx, notice ->
                    if (idx > 0) {
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = profileMuted.copy(alpha = 0.12f))
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onOpenService(Service.Notices) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(look.accent.copy(alpha = 0.14f))
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text(
                                "教务通知",
                                color = look.accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                        Text(
                            notice.title,
                            modifier = Modifier.weight(1f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = profileInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(Icons.Rounded.ChevronRight, null, tint = profileMuted.copy(alpha = 0.6f), modifier = Modifier.size(17.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewWalletBentoCard(
    modifier: Modifier,
    today: LocalDate,
    walletPage: ToolPage?,
    isLowBalance: Boolean,
    lowThreshold: Long,
    onOpenWallet: () -> Unit,
    onOpenCardAction: (CardJumpAction) -> Unit
) {
    val look = LocalLook.current
    val dark = look.dark
    Surface(
        modifier = modifier
            .skinPanel(strong = true)
            .clip(panelShape)
            .clickable(onClick = onOpenWallet),
        color = Color.Transparent,
        contentColor = profileInk,
        shape = panelShape
    ) {
        Column(
            Modifier.fillMaxSize().padding(22.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        Modifier
                            .size(64.dp)
                            .then(
                                if (look.glass) Modifier.skinPill(RoundedCornerShape(18.dp))
                                else Modifier.background(look.mist, RoundedCornerShape(18.dp))
                            )
                            .clickable(onClick = onOpenWallet),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.AccountBalanceWallet,
                            contentDescription = null,
                            tint = look.accent,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    Text(
                        "校园卡",
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (isLowBalance) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (dark) Color(0xFF471E1A) else Color(0xFFFFE6DE))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            "余额低于 ${formatYuan(lowThreshold)}",
                            color = if (dark) Color(0xFFFF9A8A) else Color(0xFFB93824),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                val hasBalance = walletPage != null && walletPage.summary.isNotBlank() && walletPage.summary != "暂不可用"
                Text(
                    text = if (hasBalance) walletPage!!.summary else "查看余额",
                    fontSize = if (hasBalance) 32.sp else 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (isLowBalance) (if (dark) Color(0xFFFF8F80) else Color(0xFFC93342)) else profileInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                val subNote = when {
                    hasBalance && walletPage?.wallet != null -> "今日支出 ${walletPage.wallet.today}"
                    else -> "消费分类 · 收支明细"
                }
                Text(
                    subNote,
                    color = profileMuted,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val monthlyRaw = walletPage?.wallet?.month?.trim()
                ?.takeIf { it.isNotBlank() && it != "暂不可用" }
            val monthlyText = monthlyRaw ?: "—"
            val dailyText = monthlyRaw?.removePrefix("¥")?.removePrefix("−¥")
                ?.replace(",", "")?.toDoubleOrNull()?.let { value ->
                    val days = today.dayOfMonth.coerceAtLeast(1)
                    "¥" + String.format(Locale.US, "%.2f", value / days)
                } ?: "—"
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(look.mist.copy(alpha = if (dark) 0.55f else 0.75f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("本月支出", color = profileMuted, fontSize = 10.sp, maxLines = 1)
                    Text(
                        monthlyText,
                        color = profileInk,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("本月日均", color = profileMuted, fontSize = 10.sp, maxLines = 1)
                    Text(
                        dailyText,
                        color = look.accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(look.accent)
                        .clickable { onOpenCardAction(CardJumpAction.PAYMENT_QR) }
                        .padding(vertical = 14.dp, horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "付款码",
                        color = look.onAccent,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(look.accent.copy(alpha = if (dark) 0.22f else 0.12f))
                        .border(1.dp, look.accent.copy(alpha = 0.35f), CircleShape)
                        .clickable { onOpenCardAction(CardJumpAction.RECHARGE) }
                        .padding(vertical = 13.dp, horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "充值",
                        color = look.accent,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun OverviewStudyPlanBentoCard(
    modifier: Modifier,
    homeworkLoaded: Boolean,
    pendingHomeworkCount: Int,
    upcomingHomeworks: List<Pair<String, String>>,
    plans: List<StudyPlanItem>,
    carryOverCount: Int,
    onTogglePlan: (String) -> Unit,
    onOpenHomework: () -> Unit,
    onOpenPlanSheet: () -> Unit
) {
    val look = LocalLook.current
    val dark = look.dark
    Surface(
        modifier = modifier
            .skinPanel(strong = true)
            .clip(panelShape)
            .clickable(onClick = onOpenPlanSheet),
        color = Color.Transparent,
        contentColor = profileInk,
        shape = panelShape
    ) {
        Column(
            Modifier.fillMaxSize().padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(64.dp)
                        .then(
                            if (look.glass) Modifier.skinPill(RoundedCornerShape(18.dp))
                            else Modifier.background(look.mist, RoundedCornerShape(18.dp))
                        )
                        .clickable(onClick = onOpenPlanSheet),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.FactCheck,
                        contentDescription = null,
                        tint = look.accent,
                        modifier = Modifier.size(34.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "学习与计划",
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(look.accent.copy(alpha = 0.14f))
                        .clickable(onClick = onOpenPlanSheet),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Add,
                        contentDescription = "添加学习计划",
                        tint = look.accent,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            val hwBadge = when {
                homeworkLoaded && pendingHomeworkCount > 0 -> "待交作业 $pendingHomeworkCount 项"
                homeworkLoaded -> "近期作业已全部完成"
                carryOverCount > 0 -> "昨日 $carryOverCount 项计划待顺延"
                else -> "查看思源待办 >"
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (dark) Color(0xFF3A2D15) else Color(0xFFFFF2D9))
                    .clickable {
                        if (!homeworkLoaded && carryOverCount > 0) onOpenPlanSheet() else onOpenHomework()
                    }
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
                Text(
                    hwBadge,
                    color = if (dark) Color(0xFFFFD485) else Color(0xFF965E0E),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (plans.isEmpty() && upcomingHomeworks.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    upcomingHomeworks.forEach { (title, remaining) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(look.mist.copy(alpha = if (dark) 0.45f else 0.65f))
                                .clickable { onOpenHomework() }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                title,
                                modifier = Modifier.weight(1f),
                                color = profileInk,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (remaining.isNotBlank()) {
                                Text(
                                    remaining,
                                    color = if (dark) Color(0xFFFFB27D) else Color(0xFFC2531A),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            } else if (plans.isEmpty()) {
                Text(
                    "点右上角 + 添加今日计划，打钩查看",
                    color = profileMuted,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    plans.take(3).forEach { item ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onTogglePlan(item.id) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PlanCheckbox(
                                checked = item.done,
                                accent = look.accent,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                item.text,
                                modifier = Modifier.weight(1f, fill = false),
                                fontSize = 14.sp,
                                color = if (item.done) profileMuted else profileInk,
                                textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (item.priority && !item.done) {
                                Icon(
                                    Icons.Rounded.Flag,
                                    contentDescription = "优先",
                                    tint = if (dark) Color(0xFFFF8F7D) else Color(0xFFC94A38),
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                    if (plans.size > 3) {
                        Text(
                            "还有 ${plans.size - 3} 项计划…",
                            color = look.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AcademicsTabContent(
    ink: Color,
    today: LocalDate,
    nowMs: Long,
    data: CampusData,
    menu: List<Operation>,
    onOpenService: (Service) -> Unit,
    onOpenAction: (String) -> Boolean,
    onOpenCalendar: () -> Unit
) {
    val look = LocalLook.current
    val dark = look.dark
    val homeworkRows = data.rows("homework")
    val pendingHw = remember(homeworkRows, nowMs, today) {
        homeworkRows.count { it.event.phase(nowMs, today) != EventPhase.Past }
    }
    val gradesStats = remember(data.rows("grades")) { calculateGradeStats(data.rows("grades")) }
    val upcomingExams = remember(data.rows("exams"), nowMs, today) {
        data.rows("exams")
            .filter { it.event.phase(nowMs, today) != EventPhase.Past }
            .agendaOrder(nowMs, today) { it.event }
    }
    val teachingPlan = rememberTeachingDay(today)

    val hwTag = if (homeworkRows.isNotEmpty() && pendingHw > 0) "${pendingHw}项待交" else "课程与作业"
    val gpaTag = gradesStats.gpa?.let { String.format(Locale.US, "GPA %.2f", it) } ?: "模拟计算"
    val examTag = upcomingExams.firstOrNull()?.event?.remaining(nowMs, today) ?: "倒计时"
    val roomTag = teachingPlan?.roomStart?.let { "第${it}-${it + 1}节" } ?: "2D/3D地图"

    Text("核心学习", color = ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BentoFeatureCard(
                modifier = Modifier.weight(1f),
                title = "思源学堂",
                subtitle = "待交作业 · 课程资料 · 提交",
                badge = hwTag,
                badgeBg = look.accent.copy(alpha = 0.14f),
                badgeText = look.accent,
                icon = Icons.AutoMirrored.Rounded.Assignment,
                iconBg = look.accent.copy(alpha = 0.14f),
                iconTint = look.accent,
                onClick = { onOpenService(Service.Homework) }
            )
            BentoFeatureCard(
                modifier = Modifier.weight(1f),
                title = "成绩与GPA",
                subtitle = "绩点汇总 · 模拟计算器 · 研/本",
                badge = gpaTag,
                badgeBg = look.accent.copy(alpha = 0.14f),
                badgeText = look.accent,
                icon = Icons.Rounded.School,
                iconBg = look.accent.copy(alpha = 0.14f),
                iconTint = look.accent,
                onClick = { onOpenService(Service.Grades) }
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BentoFeatureCard(
                modifier = Modifier.weight(1f),
                title = "考试安排",
                subtitle = "升序倒计时 · 考场座位",
                badge = examTag,
                badgeBg = if (dark) Color(0xFF471E24) else Color(0xFFFFE7E5),
                badgeText = if (dark) Color(0xFFFF9A8E) else Color(0xFFC93B2B),
                icon = Icons.Rounded.Event,
                iconBg = if (dark) Color(0xFF471E24) else Color(0xFFFFECEA),
                iconTint = if (dark) Color(0xFFFF9A8E) else Color(0xFFD14836),
                onClick = { onOpenService(Service.Exams) }
            )
            BentoFeatureCard(
                modifier = Modifier.weight(1f),
                title = "空闲教室",
                subtitle = "教室地图 · 智能推荐节次",
                badge = roomTag,
                badgeBg = if (dark) Color(0xFF163834) else Color(0xFFDDF3EE),
                badgeText = if (dark) Color(0xFF5EE0CE) else Color(0xFF177A6E),
                icon = Icons.Rounded.Apartment,
                iconBg = if (dark) Color(0xFF163834) else Color(0xFFE2F5F1),
                iconTint = if (dark) Color(0xFF5EE0CE) else Color(0xFF1A877A),
                onClick = { onOpenService(Service.Rooms) }
            )
        }
    }

    Text("教务与课程资源", color = ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
    LauncherCard {
        Column(Modifier.fillMaxWidth()) {
            ServiceListRow(
                title = "选课与学业进度",
                subtitle = "培养方案进度、全校课程检索与志愿预排",
                icon = Service.Selection.icon
            ) { onOpenService(Service.Selection) }

            if (menu.any { it.kind == "courses" }) {
                HorizontalDivider(Modifier.padding(start = 64.dp), color = profileMuted.copy(alpha = 0.12f))
                ServiceListRow(
                    title = "我的课程与课件",
                    subtitle = "按课程查看活动、课件 PDF 下载与课堂回放",
                    icon = Icons.Rounded.MenuBook
                ) { onOpenAction("courses") }
            }

            if (menu.any { it.kind == "evaluations" }) {
                HorizontalDivider(Modifier.padding(start = 64.dp), color = profileMuted.copy(alpha = 0.12f))
                ServiceListRow(
                    title = "评教任务",
                    subtitle = "按学期查看并核对课程评教状态",
                    icon = Icons.Rounded.FactCheck
                ) { onOpenAction("evaluations") }
            }

            if (menu.any { it.kind == "textbooks" }) {
                HorizontalDivider(Modifier.padding(start = 64.dp), color = profileMuted.copy(alpha = 0.12f))
                ServiceListRow(
                    title = "教材查询",
                    subtitle = "从课表选课名一键查参考教材或按书名检索",
                    icon = Icons.Rounded.AutoStories
                ) { onOpenAction("textbooks") }
            }

            if (menu.any { it.kind == "drive" }) {
                HorizontalDivider(Modifier.padding(start = 64.dp), color = profileMuted.copy(alpha = 0.12f))
                ServiceListRow(
                    title = "思源网盘",
                    subtitle = "查找个人资源库文件与已用存储空间",
                    icon = Icons.Rounded.Cloud
                ) { onOpenAction("drive") }
            }

            if (menu.any { it.kind == "attendance" }) {
                HorizontalDivider(Modifier.padding(start = 64.dp), color = profileMuted.copy(alpha = 0.12f))
                ServiceListRow(
                    title = "考勤与打卡",
                    subtitle = "查看课程考勤记录与刷卡流水",
                    icon = Icons.Rounded.HowToReg
                ) { onOpenAction("attendance") }
            }

            if (menu.any { it.kind == "enrollment" }) {
                HorizontalDivider(Modifier.padding(start = 64.dp), color = profileMuted.copy(alpha = 0.12f))
                ServiceListRow(
                    title = "学籍信息",
                    subtitle = "核对学校登记的学院、专业与班级信息",
                    icon = Icons.Rounded.Badge
                ) { onOpenAction("enrollment") }
            }

            HorizontalDivider(Modifier.padding(start = 64.dp), color = profileMuted.copy(alpha = 0.12f))
            ServiceListRow(
                title = "官方校历与作息",
                subtitle = "本学期 1–20 教学周基准与夏/冬季节次时刻表",
                icon = Icons.Rounded.DateRange,
                onClick = onOpenCalendar
            )

            HorizontalDivider(Modifier.padding(start = 64.dp), color = profileMuted.copy(alpha = 0.12f))
            ServiceListRow(
                title = Service.Notices.label,
                subtitle = "教务处、研究生院、学生处与网信中心通知原文",
                icon = Service.Notices.icon
            ) { onOpenService(Service.Notices) }
        }
    }
}

@Composable
private fun LifeServicesTabContent(
    ink: Color,
    data: CampusData,
    menu: List<Operation>,
    catalogFailed: Boolean,
    onRetryCatalog: () -> Unit,
    onOpenService: (Service, SpendingCategory?) -> Unit,
    onOpenElectricity: () -> Unit,
    onOpenRunning: () -> Unit,
    onOpenOperation: (Operation) -> Unit,
    onOpenAction: (String) -> Boolean
) {
    val look = LocalLook.current
    val dark = look.dark
    val walletPage = data.tools.cached(ToolQuery("wallet"))
    val cardSub = if (walletPage != null && walletPage.summary.isNotBlank() && walletPage.summary != "暂不可用") {
        "${walletPage.summary} · 洗浴/电费分类与付款码"
    } else {
        "洗浴/电费分类 · 充值与付款码"
    }

    Text("高频校园生活", color = ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BentoFeatureCard(
                modifier = Modifier.weight(1f),
                title = "校园卡",
                subtitle = cardSub,
                badge = null,
                badgeBg = Color.Transparent,
                badgeText = look.accent,
                icon = Icons.Rounded.AccountBalanceWallet,
                iconBg = look.accent.copy(alpha = 0.14f),
                iconTint = look.accent,
                onClick = { onOpenService(Service.Wallet, null) }
            )
            BentoFeatureCard(
                modifier = Modifier.weight(1f),
                title = "图书馆",
                subtitle = "2D/3D选座 · 默认偏好楼层",
                badge = null,
                badgeBg = Color.Transparent,
                badgeText = look.accent,
                icon = Icons.Rounded.LocalLibrary,
                iconBg = if (dark) Color(0xFF23294A) else Color(0xFFE8ECFA),
                iconTint = if (dark) Color(0xFF8FA2FF) else Color(0xFF4258B8),
                onClick = { onOpenService(Service.Library, null) }
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BentoFeatureCard(
                modifier = Modifier.weight(1f),
                title = "宿舍电费",
                subtitle = "购电充值与寝室电费AA流水",
                badge = null,
                badgeBg = Color.Transparent,
                badgeText = look.accent,
                icon = Icons.Rounded.Bolt,
                iconBg = if (dark) Color(0xFF3B2C14) else Color(0xFFFFF2DB),
                iconTint = if (dark) Color(0xFFFFC15E) else Color(0xFFD68818),
                onClick = onOpenElectricity
            )
            BentoFeatureCard(
                modifier = Modifier.weight(1f),
                title = "体育与乐跑",
                subtitle = "校园跑成绩 · 体测与场馆",
                badge = null,
                badgeBg = Color.Transparent,
                badgeText = look.accent,
                icon = Icons.AutoMirrored.Rounded.DirectionsRun,
                iconBg = if (dark) Color(0xFF163832) else Color(0xFFE0F5F0),
                iconTint = if (dark) Color(0xFF5CE0C4) else Color(0xFF198C76),
                onClick = onOpenRunning
            )
        }
    }

    if (catalogFailed) {
        LauncherCard {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("部分校园服务目录未能载入", Modifier.weight(1f))
                LauncherTextButton(onRetryCatalog) { Text("重试") }
            }
        }
    }

    // Deduplicate redundant entries already surfaced as top Bento cards (校园卡 / 体育与乐跑)
    val lifeItems = remember(menu) {
        menu.filterNot { it.kind in setOf("balance", "transactions", "coupons") }
    }
    val sportsItems = remember(menu) {
        menu.filterNot { it.kind in setOf("runningTerms", "runningScore", "runningRecords", "runningRules", "runningExemption") }
    }
    CampusGroups(lifeItems, "生活", ink, onOpenOperation)
    CampusGroups(sportsItems, "体育", ink, onOpenOperation)
    CampusGroups(menu, "办事", ink, onOpenOperation)
}

@Composable
private fun BentoFeatureCard(
    modifier: Modifier,
    title: String,
    subtitle: String,
    badge: String?,
    badgeBg: Color,
    badgeText: Color,
    icon: ImageVector,
    iconBg: Color,
    iconTint: Color,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .skinPanel(strong = true)
            .clip(panelShape)
            .clickable(onClick = onClick),
        color = Color.Transparent,
        contentColor = profileInk,
        shape = panelShape
    ) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(iconBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(21.dp))
                }
                Spacer(Modifier.weight(1f))
                if (!badge.isNullOrBlank()) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(badgeBg)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            badge,
                            color = badgeText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    subtitle,
                    color = profileMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ServiceListRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    val look = LocalLook.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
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
            Icon(icon, null, tint = look.accent, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = profileInk)
            Text(subtitle, color = profileMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = profileMuted.copy(alpha = .65f))
    }
}

@Composable
private fun SearchCatalogContent(
    query: String,
    ink: Color,
    menu: List<Operation>,
    catalogFailed: Boolean,
    onRetryCatalog: () -> Unit,
    onOpenService: (Service) -> Unit,
    onOpenPlan: () -> Unit,
    onOpenCalendar: () -> Unit,
    onOpenElectricity: () -> Unit,
    onOpenOperation: (Operation, JSONObject) -> Unit
) {
    val term = query.trim()
    val matches = Service.entries.filter { it.matchesCampusSearch(term) }
    val extra = menu.filter { item ->
        item.kind != "identity" && item.kind != "term" && item.matchesCampusSearch(term)
    }
    val grouped = extra.groupBy {
        if (term.isEmpty()) "常用查询"
        else serviceGroups.firstOrNull { group -> it.kind in group.kinds }?.title ?: it.section
    }
    val matchPlan = term.isEmpty() || "学习与计划".contains(term) || "计划".contains(term)
    val matchCalendar = term.isNotEmpty() && ("官方校历".contains(term) || "作息".contains(term))
    val matchElectricity = term.isNotEmpty() && ("宿舍电费".contains(term) || "电费".contains(term) || "电量".contains(term))

    if (catalogFailed) {
        LauncherCard {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("部分校园服务未能载入", Modifier.weight(1f))
                LauncherTextButton(onRetryCatalog) { Text("重试") }
            }
        }
    }

    LauncherCard {
        Column {
            if (!catalogFailed && matches.isEmpty() && extra.isEmpty() && !matchPlan && !matchCalendar && !matchElectricity) {
                Text("没有匹配的服务", Modifier.padding(20.dp), color = profileMuted)
            }
            var count = 0
            if (matchElectricity) {
                ServiceListRow("宿舍电费", "直连一卡通查询剩余电量、在线购电与AA流水", Icons.Rounded.Bolt, onOpenElectricity)
                count++
            }
            if (matchPlan) {
                if (count > 0) HorizontalDivider(Modifier.padding(start = 64.dp), color = profileMuted.copy(alpha = .12f))
                ServiceListRow("学习与计划", "今日个人学习计划清单与作业同步", Icons.Rounded.FactCheck, onOpenPlan)
                count++
            }
            if (matchCalendar) {
                if (count > 0) HorizontalDivider(Modifier.padding(start = 64.dp), color = profileMuted.copy(alpha = .12f))
                ServiceListRow("官方校历与作息", "本学期 1–20 教学周基准与夏/冬节次时刻表", Icons.Rounded.DateRange, onOpenCalendar)
                count++
            }
            matches.forEach { item ->
                if (count > 0) HorizontalDivider(Modifier.padding(start = 64.dp), color = profileMuted.copy(alpha = .12f))
                ServiceListRow(item.label, item.scope, item.icon) { onOpenService(item) }
                count++
            }
        }
    }

    grouped.forEach { (label, entries) ->
        if (label.isNotBlank() && entries.isNotEmpty()) {
            Text(label, color = ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            LauncherCard {
                Column {
                    entries.forEachIndexed { index, item ->
                        if (index > 0) HorizontalDivider(Modifier.padding(start = 64.dp), color = profileMuted.copy(alpha = .12f))
                        OperationRow(item) {
                            val initial = JSONObject()
                            if (item.kind == "leavePreview" && term == "病假") initial.put("type", "sick")
                            onOpenOperation(item, initial)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CardQuickActionSheet(
    hasCoupons: Boolean,
    onOpenCoupons: () -> Unit,
    onOpenWalletAnalytics: () -> Unit,
    onOpenWeb: (CardJumpAction) -> Unit,
    close: () -> Unit
) {
    PauseGuides()
    val look = LocalLook.current
    LauncherSheet("校园卡快捷服务", close) { dismiss ->
        Text("应用内打开一卡通网页，登录一次后保持会话并查看付款码/充值", color = profileMuted, fontSize = 13.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LauncherButton(
                onClick = {
                    onOpenWeb(CardJumpAction.PAYMENT_QR)
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.QrCode2, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("打开付款码")
            }
            LauncherOutlinedButton(
                onClick = {
                    onOpenWeb(CardJumpAction.RECHARGE)
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.AddCard, null, tint = look.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("一卡通充值", color = look.accent)
            }
        }
        if (hasCoupons) {
            LauncherOutlinedButton(
                onClick = onOpenCoupons,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.LocalActivity, null, tint = look.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("查看电子加餐券", color = look.accent)
            }
        }
        LauncherTextButton(
            onClick = onOpenWalletAnalytics,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("进入校园卡详情（洗浴/电费分类统计与历史流水）")
        }
    }
}

@Composable
private fun ElectricityShortcutSheet(
    context: Context,
    onViewElectricityLedger: () -> Unit,
    onOpenWebPortal: () -> Unit,
    close: () -> Unit
) {
    PauseGuides()
    LauncherSheet("宿舍电费服务", close) { dismiss ->
        Text(
            "可直接筛选校园卡中的「电费网费」购电记录方便寝室室友 AA 对账，也可在应用内打开一卡通平台在线购电充值。",
            color = profileInk,
            fontSize = 14.sp,
            lineHeight = 20.sp
        )
        LauncherButton(
            onClick = onViewElectricityLedger,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("查看我的购电 / 网费流水（室友AA对账）")
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LauncherTextButton(
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("一卡通购电", "https://ncard.xjtu.edu.cn/"))
                    Toast.makeText(context, "已复制一卡通网址", Toast.LENGTH_SHORT).show()
                    dismiss()
                },
                modifier = Modifier.weight(1f)
            ) { Text("复制购电网址") }
            LauncherOutlinedButton(
                onClick = onOpenWebPortal,
                modifier = Modifier.weight(1f)
            ) { Text("应用内一卡通购电") }
        }
    }
}
