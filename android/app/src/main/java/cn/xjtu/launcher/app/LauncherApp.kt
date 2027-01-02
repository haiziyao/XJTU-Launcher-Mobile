package cn.xjtu.launcher.app

import android.graphics.drawable.ColorDrawable
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.guides.GuideHost
import androidx.compose.ui.platform.LocalWindowInfo
import cn.xjtu.launcher.feature.profile.WallLayer
import androidx.compose.ui.graphics.asAndroidBitmap
import java.time.LocalDate
import kotlinx.coroutines.*
import cn.xjtu.launcher.data.SchoolModel
import cn.xjtu.launcher.data.campusNow
import cn.xjtu.launcher.data.campusTime
import cn.xjtu.launcher.data.rememberCourseEdits
import cn.xjtu.launcher.design.components.BottomBar
import cn.xjtu.launcher.design.components.SideBar
import cn.xjtu.launcher.design.landscape
import cn.xjtu.launcher.design.LocalSecondaryRoute
import cn.xjtu.launcher.design.LocalAccountKey
import cn.xjtu.launcher.design.components.LauncherButton
import cn.xjtu.launcher.design.components.LauncherTextButton
import cn.xjtu.launcher.feature.account.ChallengePanel
import cn.xjtu.launcher.feature.campus.Campus
import cn.xjtu.launcher.feature.campus.LocalRoomCourses
import cn.xjtu.launcher.feature.campus.LocalTextbookCourses
import cn.xjtu.launcher.feature.campus.rememberCampusNavigation
import cn.xjtu.launcher.feature.community.Community
import cn.xjtu.launcher.feature.community.CommunityFeed
import cn.xjtu.launcher.feature.home.*
import cn.xjtu.launcher.feature.community.CommunityWebView
import cn.xjtu.launcher.feature.community.chatPage
import cn.xjtu.launcher.feature.community.lifePage
import cn.xjtu.launcher.feature.profile.Profile
import cn.xjtu.launcher.feature.schedule.Week
import cn.xjtu.launcher.feature.settings.Updates
import cn.xjtu.launcher.platform.wallpaper.rememberWallpaper

// A visit is also the composition key. An interrupted tab animation may reuse the old pane.
internal class HomeVisit(val agenda: LocalDate? = null)

@Composable
internal fun rememberHomeVisit(
    visible: Boolean, today: LocalDate, requested: LocalDate?, enter: (LocalDate) -> Unit
): HomeVisit {
    var previous by remember { mutableStateOf(HomeVisit()) }
    if (!visible) return previous
    // Give Today its final key immediately, even if the outgoing tab is still composed.
    val visit = remember(today) { HomeVisit(requested) }
    LaunchedEffect(visit) {
        previous = visit
        enter(visit.agenda ?: today)
    }
    return visit
}

// Keep the minute tick local. The rest of the app only observes a change of campus date.
@Composable
private fun ObserveCampusDay(school: SchoolModel) {
    val current = campusNow().campusTime().toLocalDate()
    LaunchedEffect(school, current) { school.updateToday(current) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ComponentActivity.LauncherApp(school: SchoolModel) {
    val wall = rememberWallpaper()
    val image = wall.image
    val look = LocalLook.current
    var wallOnly by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(image) {
        look.hasImage = image != null
        if (image != null) look.brightness = withContext(Dispatchers.Default) {
            val bitmap = image.asAndroidBitmap()
            var sum = 0f
            for (x in 0..9) for (y in 0..9) {
                val c = Color(bitmap.getPixel(x * bitmap.width / 10, y * bitmap.height / 25))
                sum += .213f * c.red + .715f * c.green + .072f * c.blue
            }
            sum / 100
        }
    }
    val wallpaper = image != null
    val session = school.session
    val community = remember(session) { session?.let { CommunityFeed(it) } }
    LaunchedEffect(community) {
        if (community != null) {
            delay(1400)
            community.refresh()
        }
    }
    val edits = rememberCourseEdits(school.accountKey)
    val courses = edits.apply(school.courses)
    val tab = school.tab
    val data = school.campusData
    LaunchedEffect(data, tab) { school.preload() }
    val auth = school.auth
    val day = school.day
    var shortcut by rememberSaveable { mutableStateOf<String?>(null) }
    val preferences = remember { getSharedPreferences("home", 0) }
    var pins by remember { mutableStateOf(pinnedIds(preferences.getString("pinned", null))) }
    var overlay by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(session) { if (session == null) overlay = null }
    var updating by rememberSaveable { mutableStateOf(false) }
    val homeVisible = tab == HOME && !wallOnly && !updating && overlay == null
    ObserveCampusDay(school)
    val today = school.today
    // Only an explicit date tap in the weekly grid overrides a normal return to today.
    var requestedDay by remember { mutableStateOf<LocalDate?>(null) }
    val homeVisit = rememberHomeVisit(homeVisible, today, requestedDay) {
        requestedDay = null
        school.select(it)
    }
    fun navigate(target: Int) {
        if (tab == PROFILE && target != PROFILE) school.cancel()
        if (target != CAMPUS) shortcut = null
        overlay = null
        wallOnly = false
        school.tab = target
    }
    fun launchTool(id: String) {
        when (id) {
            "搜索", "聊天室", "OpenLife", "我的收藏", "字体美化", "个人头像", "账号管理" -> overlay = id
            "检查更新" -> updating = true
            "外观与壁纸" -> wallOnly = true
            "课表" -> navigate(SCHEDULE)
            "社区" -> navigate(COMMUNITY)
            else -> { shortcut = id; navigate(CAMPUS) }
        }
    }
    val showWall = wallpaper && !updating
    val background = look.background
    val lightSystemIcons = if (showWall) look.lightText else look.dark
    LaunchedEffect(background, lightSystemIcons) {
        window.setBackgroundDrawable(ColorDrawable(background.toArgb()))
        val style = if (lightSystemIcons) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0x66000000)
        enableEdgeToEdge(style, style)
    }
    BackHandler(tab != HOME && !updating) { navigate(HOME) }
    Box(Modifier.fillMaxSize().background(background)) {
        ThemeBackground()
        if (showWall) WallLayer(requireNotNull(image))
        if (look.glass && !wallpaper && (tab != HOME || wallOnly || updating)) {
            SeasonScene(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .fillMaxHeight(.35f).graphicsLayer { alpha = .30f })
        }
        school.servicePrompt?.let { prompt ->
            var leaving by remember(prompt) { mutableStateOf(false) }
            AlertDialog(
                onDismissRequest = { leaving = true },
                text = { key(prompt) { ChallengePanel(prompt, false, school::answerService) } },
                confirmButton = { LauncherTextButton(onClick = { leaving = true }) { Text("取消验证") } }
            )
            if (leaving) AlertDialog(
                onDismissRequest = { leaving = false },
                title = { Text("退出本次验证？") },
                text = { Text("将停止本次请求，并清除临时验证码。") },
                confirmButton = { LauncherTextButton({ leaving = false }) { Text("继续验证") } },
                dismissButton = { LauncherTextButton({ school.answerService(null) }) { Text("退出验证") } }
            )
        }
        val mapVisible = remember { mutableStateOf(false) }
        val campus = rememberCampusNavigation(session, shortcut)
        // Only the active map owns keyboard insets. WebView disposal never controls navigation.
        val mapOpen = tab == CAMPUS && campus.mapService != null && mapVisible.value
        if (mapOpen) DisposableEffect(window) {
            val oldMode = window.attributes.softInputMode
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
            onDispose { window.setSoftInputMode(oldMode) }
        }
        GuideHost(
            enabled = school.servicePrompt == null && auth.challenge == null &&
                LocalWindowInfo.current.isWindowFocused && !WindowInsets.isImeVisible
        ) {
            CompositionLocalProvider(cn.xjtu.launcher.feature.campus.LocalMapVisible provides mapVisible) {
                Column(Modifier.windowInsetsPadding(if (mapOpen) WindowInsets.systemBars.union(WindowInsets.displayCutout) else WindowInsets.safeDrawing)) {
                    if (updating) {
                        Updates { updating = false }
                        return@Column
                    }
                    val panel = overlay
                    if (panel != null && session != null) {
                        val close = { overlay = null }
                        BackHandler { close() }
                        when (panel) {
                            "搜索" -> ShortcutPicker(shortcutCatalog, pins, { ids ->
                                pins = ids.toList()
                                preferences.edit().putString("pinned", ids.joinToString("|")).apply()
                            }, close)
                            "聊天室", "OpenLife", "我的收藏" -> {
                                var attempt by remember { mutableIntStateOf(0) }
                                val target = if (panel == "聊天室") chatPage("lobby") else lifePage(if (panel == "我的收藏") "saved" else "")
                                key(attempt) { CommunityWebView(session, target, school.accountKey, { attempt++ }, close) }
                            }
                            else -> Profile(auth, school::login, school::answer, school::cancel, school::logout,
                                { updating = true }, wall, school.accountKey, false, close, false, {}, panel)
                        }
                        return@Column
                    }
                    val nested = remember { labels.map { mutableStateOf(false) } }
                    val secondary = if (tab == CAMPUS) shortcut != null || campus.secondary else nested[tab].value
                    val primary = !wallOnly && !secondary
                    val rail = landscape
                    Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (rail && primary) SideBar(tab, ::navigate)
                        // A map shortcut closes directly to Home, without composing the campus catalog in between.
                        key(shortcut != null && campus.mapService != null) {
                            Crossfade(tab, Modifier.weight(1f).fillMaxHeight(), label = "tab") { page ->
                                CompositionLocalProvider(LocalSecondaryRoute provides nested[page], LocalAccountKey provides school.accountKey,
                                    LocalRoomCourses provides courses, LocalTextbookCourses provides school.courses) {
                                    when {
                                        page == PROFILE || wallOnly -> Profile(auth, school::login, school::answer, school::cancel,
                                            school::logout, { updating = true }, wall, school.accountKey, wallOnly, { wallOnly = false },
                                            school.loginRequested, { school.loginRequested = false })
                                        session == null && !(auth.offline && page in HOME..SCHEDULE) -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                                            LauncherButton({
                                                school.loginRequested = true
                                                navigate(PROFILE)
                                            }) { Text("登录校园账号 · 同步课表") }
                                        }
                                        page == COMMUNITY -> key(session) { Community(requireNotNull(community), school.accountKey) }
                                        page == CAMPUS -> key(session) {
                                            Campus(
                                                wallpaper = wallpaper,
                                                data = requireNotNull(data),
                                                shortcut = shortcut,
                                                closeShortcut = { navigate(HOME) },
                                                navigation = campus,
                                                termStart = school.termStart(today)
                                            ) { navigate(SCHEDULE) }
                                        }
                                        page == HOME -> key(homeVisit) {
                                            Today(day, school::select, courses, wallpaper, today = today, initialAgenda = homeVisit.agenda,
                                                termStart = school.termStart(today), pins = pins, shortcut = if (session == null) null else ::launchTool,
                                                events = data?.agenda.orEmpty(), changeWallpaper = { wallOnly = true },
                                                status = school.status, agendaStatus = if (data == null) "考试和作业尚未同步，登录后可查看" else data.agendaStatus,
                                                pendingExams = data?.rows("exams").orEmpty().count { it.event == null },
                                                pendingTasks = data?.rows("homework").orEmpty().count { it.event == null },
                                                refresh = school::refreshAgenda) { navigate(SCHEDULE) }
                                        }
                                        else -> Week(day, school::select, courses, wallpaper, termStart = school.termStart(day), edits = edits,
                                            status = school.status, refresh = school::refresh, today = today,
                                            syncedAt = school.savedAt(day), loading = school.syncing,
                                            termFor = school::termStart, termRanges = school.termRanges()) {
                                            requestedDay = it
                                            navigate(HOME)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (!rail && primary) BottomBar(tab, ::navigate)
                }
            }
        }
    }
}
