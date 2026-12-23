package cn.xjtu.launcher.app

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
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.feature.profile.WallLayer
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlinx.coroutines.*
import cn.xjtu.launcher.data.SchoolModel
import cn.xjtu.launcher.data.campusToday
import cn.xjtu.launcher.data.rememberCourseEdits
import cn.xjtu.launcher.design.components.BottomBar
import cn.xjtu.launcher.design.components.LauncherButton
import cn.xjtu.launcher.design.components.LauncherTextButton
import cn.xjtu.launcher.feature.account.ChallengePanel
import cn.xjtu.launcher.feature.campus.Campus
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

@Composable
internal fun OnHomeEntry(visible: Boolean, enter: () -> Unit) {
    if (visible) LaunchedEffect(Unit) { enter() }
}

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
    // Re-entering home (including from a full-screen shortcut) starts a fresh day.
    // Keep the selected day intact while opening or browsing the weekly schedule.
    val homeVisible = tab == HOME && !wallOnly && !updating && overlay == null
    OnHomeEntry(homeVisible) { school.select(campusToday()) }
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
    LaunchedEffect(showWall, look.lightText) {
        val style = if (showWall && look.lightText) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0x66000000)
        enableEdgeToEdge(style, style)
    }
    BackHandler(tab != HOME && !updating) { navigate(HOME) }
    Box(Modifier.fillMaxSize().background(Color(0xffeff3f8))) {
        ThemeBackground()
        if (showWall) WallLayer(requireNotNull(image))
        if (look.glass && !wallpaper && (tab != HOME || wallOnly || updating)) {
            SeasonScene(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .fillMaxHeight(.35f).graphicsLayer { alpha = .30f })
        }
        school.servicePrompt?.let { prompt ->
            AlertDialog(
                onDismissRequest = { school.answerService(null) },
                text = { key(prompt) { ChallengePanel(prompt, false, school::answerService) } },
                confirmButton = { LauncherTextButton(onClick = { school.answerService(null) }) { Text("取消验证") } }
            )
        }
        val mapVisible = remember { mutableStateOf(false) }
        DisposableEffect(mapVisible.value) {
            val oldMode = window.attributes.softInputMode
            if (mapVisible.value) {
                window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
            }
            onDispose { window.setSoftInputMode(oldMode) }
        }
        CompositionLocalProvider(cn.xjtu.launcher.feature.campus.LocalMapVisible provides mapVisible) {
            Column(Modifier.windowInsetsPadding(if (mapVisible.value) WindowInsets.systemBars.union(WindowInsets.displayCutout) else WindowInsets.safeDrawing)) {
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
                Crossfade(tab, Modifier.weight(1f).fillMaxWidth(), label = "tab") { page ->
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
                        page == CAMPUS -> key(session) { Campus(wallpaper, requireNotNull(data), shortcut = shortcut, closeShortcut = { navigate(HOME) }) { navigate(SCHEDULE) } }
                        page == HOME -> Today(day, school::select, courses, wallpaper,
                            termStart = school.termStart(campusToday()), pins = pins, shortcut = if (session == null) null else ::launchTool,
                            events = data?.agenda.orEmpty(), changeWallpaper = { wallOnly = true },
                            status = school.status ?: data?.agendaStatus,
                            refresh = school::refreshAgenda) { navigate(SCHEDULE) }
                        else -> Week(day, school::select, courses, wallpaper, termStart = school.termStart(day), edits = edits,
                            status = school.status, refresh = school::refresh) {
                            school.select(it)
                            navigate(HOME)
                        }
                    }
                }
                if (!wallOnly && !(tab == CAMPUS && shortcut != null)) BottomBar(tab, ::navigate)
            }
        }
    }
}
