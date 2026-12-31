package cn.xjtu.launcher.feature.profile
import androidx.compose.foundation.background

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import cn.xjtu.launcher.platform.wallpaper.Wallpaper
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.BuildConfig
import cn.xjtu.launcher.data.AuthState
import cn.xjtu.launcher.data.accountId
import cn.xjtu.launcher.design.components.LauncherButton
import cn.xjtu.launcher.design.components.LauncherCard
import cn.xjtu.launcher.design.components.LauncherIconButton
import cn.xjtu.launcher.design.components.LauncherTextButton
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.feature.account.ChallengePanel
import cn.xjtu.launcher.feature.account.LoginPanel
import cn.xjtu.launcher.feature.account.LoginDraft
import cn.xjtu.launcher.guides.GuideLibrary
import cn.xjtu.launcher.guides.guideTarget
import androidx.compose.ui.platform.LocalDensity

private enum class ProfileStep(val title: String, val subtitle: String) {
    Main("我的", "XJTU Launcher"),
    Guides("使用教程", "按功能查看提示，选择要重看的页面"),
    About("关于与反馈", "版本、隐私与开源许可"),
    Wall("外观与壁纸", "四季主题、玻璃效果与自定义背景"),
    Fonts("字体美化", "标题与正文可分别设置"),
    Avatar("个人头像", "仅在本机显示"),
    Account("账号管理", "当前设备"),
    Login("校园登录", "账号和密码仅加密保存在本机"),
    Challenge("身份验证", "完成验证后继续同步课表")
}

@Composable
internal fun Profile(
    auth: AuthState,
    submit: (String, String, String, Boolean) -> Unit,
    answer: (String) -> Unit,
    cancel: () -> Unit,
    logout: () -> Unit,
    updates: () -> Unit,
    wall: Wallpaper,
    owner: String,
    wallOnly: Boolean,
    closeWall: () -> Unit,
    loginRequested: Boolean,
    onRequestHandled: () -> Unit,
    initialPage: String? = null,
) {
    var step by rememberSaveable(initialPage) { mutableStateOf(ProfileStep.entries.firstOrNull { it.title == initialPage } ?: ProfileStep.Main) }
    var confirmLogout by remember { mutableStateOf(false) }
    val look = LocalLook.current
    val ctx = LocalContext.current.applicationContext
    val portrait = remember(owner) { Portrait(ctx, owner) }
    LaunchedEffect(portrait) { portrait.load() }
    val heading = if (look.hasImage) look.foreground else profileInk
    val account = auth.account
    val draft = remember(owner) {
        LoginDraft(auth.policy, account != null && owner == accountId(account, true))
    }
    val loggedIn = account != null
    val name = when {
        account == null -> "登录校园账号"
        account.length < 5 -> "校园账号"
        else -> account.take(2) + "•••" + account.takeLast(2)
    }
    val challenge = auth.challenge
    LaunchedEffect(loginRequested) {
        if (loginRequested) {
            step = if (loggedIn && !auth.offline) ProfileStep.Account else ProfileStep.Login
            onRequestHandled()
        }
    }
    val current = when {
        wallOnly -> ProfileStep.Wall
        challenge != null -> ProfileStep.Challenge
        loggedIn && !auth.offline && step == ProfileStep.Login -> ProfileStep.Main
        else -> step
    }
    ShowSecondaryRoute(current != ProfileStep.Main)
    var leaving by remember { mutableStateOf(false) }
    val inFlow = current == ProfileStep.Login || current == ProfileStep.Challenge
    LaunchedEffect(inFlow, loggedIn, auth.offline) {
        if (!inFlow) {
            draft.clear()
            draft.policy = auth.policy
            leaving = false
        }
    }
    DisposableEffect(draft) { onDispose { draft.clear() } }
    fun exit() {
        leaving = false
        if (inFlow) {
            draft.clear()
            cancel()
        }
        if (wallOnly || initialPage == current.title) return closeWall()
        step = if (current == ProfileStep.Challenge && !loggedIn) ProfileStep.Login else ProfileStep.Main
    }
    fun back() {
        if (inFlow && (auth.busy || challenge != null)) leaving = true else exit()
    }
    BackHandler(enabled = current != ProfileStep.Main) { back() }
    if (leaving && inFlow) {
        AlertDialog(onDismissRequest = { leaving = false },
            title = { Text(if (challenge == null) "退出本次登录？" else "退出本次验证？") },
            text = { Text("退出会取消本次操作，并清除这一页的临时输入。") },
            confirmButton = { LauncherTextButton({ leaving = false }) {
                Text(if (challenge == null) "继续登录" else "继续验证")
            } },
            dismissButton = { LauncherTextButton({ exit() }) {
                Text(if (challenge == null) "退出登录页" else "退出验证", color = MaterialTheme.colorScheme.error)
            } })
    }

    AnimatedContent(targetState = current, label = "profile") { page ->
        val wide = landscape
        val keyboard = wide && (page == ProfileStep.Login || page == ProfileStep.Challenge) &&
            WindowInsets.ime.getBottom(LocalDensity.current) > 0
        Column(
            Modifier.fillMaxSize().then(if (wide || page == ProfileStep.Guides) Modifier else Modifier.verticalScroll(rememberScrollState()))
                .padding(horizontal = 16.dp, vertical = if (keyboard) 0.dp else if (wide) 5.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (wide) 6.dp else Spacing.related)
        ) {
            if (!keyboard) Row(verticalAlignment = Alignment.CenterVertically) {
                if (page != ProfileStep.Main) {
                    LauncherIconButton(onClick = { back() }, modifier = Modifier.background(look.surface.copy(.82f), CircleShape)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = profileInk)
                    }
                }
                Column(Modifier.padding(horizontal = 4.dp)) {
                    Text(page.title, color = heading, style = if (wide) MaterialTheme.typography.titleLarge else look.title,
                        fontWeight = FontWeight.Bold)
                    if (!wide) Text(if (page == ProfileStep.Main) "XJTU Launcher · ${look.themeLabel}" else page.subtitle,
                        color = heading.copy(alpha = .85f), fontSize = 13.sp)
                }
            }
            // On short landscape windows keep Back reachable after scrolling to the last option.
            @Composable fun SettingsBody(content: @Composable ColumnScope.() -> Unit) {
                if (wide) Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp), content = content
                ) else content()
            }
            when (page) {
                ProfileStep.About -> AboutPage(heading)
                ProfileStep.Guides -> GuideLibrary()
                ProfileStep.Wall -> SettingsBody { WallpaperPage(wall) }
                ProfileStep.Fonts -> SettingsBody { FontPage() }
                ProfileStep.Avatar -> SettingsBody {
                    key(owner) { PortraitPage(portrait, if (loggedIn) name else "本机头像") }
                }
                ProfileStep.Main -> {
                    val accountStatus = when {
                        auth.offline && auth.busy -> "正在恢复登录"
                        auth.offline -> "离线 · 管理账号"
                        loggedIn -> "已登录 · 管理账号"
                        else -> "登录后同步课表"
                    }
                    fun openAccount() { step = if (loggedIn) ProfileStep.Account else ProfileStep.Login }
                    @Composable fun Picture() {
                        Box(Modifier.skinPill().clip(CircleShape).clickable(onClickLabel = "更换头像") {
                            step = ProfileStep.Avatar
                        }.padding(3.dp)) { Avatar(portrait) }
                    }
                    @Composable fun AccountText() {
                        Text(name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = profileInk)
                        Text(accountStatus, fontSize = 13.sp, color = profileMuted)
                    }
                    @Composable fun ChangePicture() {
                        LauncherTextButton(onClick = { step = ProfileStep.Avatar }) {
                            Text("更换头像", color = look.accent)
                        }
                    }
                    @Composable fun LandscapeAccount() {
                        BoxWithConstraints(Modifier.fillMaxSize().skinPanel(strong = true)) {
                            val available = maxHeight
                            Column(
                                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                                    .heightIn(min = available).padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)
                            ) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween) {
                                    Picture()
                                    ChangePicture()
                                }
                                Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = ::openAccount)) {
                                    AccountText()
                                }
                                LauncherButton(::openAccount, Modifier.fillMaxWidth()) {
                                    Text(if (loggedIn) "管理账号" else "校园登录")
                                }
                            }
                        }
                    }
                    @OptIn(ExperimentalLayoutApi::class)
                    @Composable fun AccountCard() {
                        Box(Modifier.fillMaxWidth().skinPanel(strong = true)) {
                            // Keep the name with the avatar. Let the secondary action wrap first.
                            FlowRow(
                                Modifier.fillMaxWidth().clip(panelShape).clickable(role = Role.Button, onClick = ::openAccount)
                                    .padding(start = Spacing.content, end = Spacing.related,
                                        top = Spacing.action, bottom = Spacing.action),
                                itemVerticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
                                    Picture()
                                    Column { AccountText() }
                                }
                                ChangePicture()
                            }
                        }
                    }
                    @Composable fun Settings() {
                        Text("个性化", Modifier.padding(start = 4.dp, top = Spacing.page), heading, 17.sp, fontWeight = FontWeight.SemiBold)
                        LauncherCard {
                            Column {
                                ProfileEntry(Icons.Rounded.Image, "外观与壁纸", look.themeLabel, { step = ProfileStep.Wall },
                                    modifier = Modifier.guideTarget("profile.main.1"))
                                HorizontalDivider(Modifier.padding(start = 60.dp), color = profileMuted.copy(alpha = .12f))
                                ProfileEntry(Icons.Rounded.TextFields, "字体美化", "字体、字号与字重", { step = ProfileStep.Fonts })
                                HorizontalDivider(Modifier.padding(start = 60.dp), color = profileMuted.copy(alpha = .12f))
                                ProfileEntry(Icons.Rounded.PersonOutline, "个人头像", "本地照片或文字头像", { step = ProfileStep.Avatar })
                            }
                        }
                        Text("应用", Modifier.padding(start = 4.dp, top = Spacing.page), heading, 17.sp, fontWeight = FontWeight.SemiBold)
                        LauncherCard {
                            Column {
                                ProfileEntry(Icons.Rounded.ManageAccounts, "账号管理", "身份与登录方式", { step = ProfileStep.Account })
                                HorizontalDivider(Modifier.padding(start = 60.dp), color = profileMuted.copy(alpha = .12f))
                                ProfileEntry(Icons.Rounded.Download, "检查更新",
                                    "当前版本 ${BuildConfig.VERSION_NAME}", updates)
                                HorizontalDivider(Modifier.padding(start = 60.dp), color = profileMuted.copy(alpha = .12f))
                                ProfileEntry(Icons.Rounded.Info, "关于与反馈", "版本、隐私与开源许可", { step = ProfileStep.About })
                                HorizontalDivider(Modifier.padding(start = 60.dp), color = profileMuted.copy(alpha = .12f))
                                ProfileEntry(Icons.AutoMirrored.Rounded.MenuBook, "使用教程", "查看和重看功能提示", { step = ProfileStep.Guides })
                            }
                        }
                    }
                    if (wide) SplitPanes(left = .43f, first = { LandscapeAccount() }, second = {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) { Settings() }
                    }) else {
                        AccountCard()
                        Settings()
                    }
                }
                ProfileStep.Account -> SettingsBody {
                    LauncherCard {
                        Column(Modifier.padding(20.dp)) {
                            Text(name, fontWeight = FontWeight.SemiBold)
                            Text(when {
                                auth.offline -> auth.error ?: "离线 · 可查看本机课表"
                                loggedIn -> "退出后可切换账号或身份"
                                else -> "尚未登录"
                            }, color = profileMuted)
                            if (auth.offline && !auth.busy) {
                                LauncherTextButton(onClick = { step = ProfileStep.Login }) { Text("重新登录") }
                            }
                        }
                    }
                    if (loggedIn) {
                        LauncherCard {
                            LauncherTextButton(onClick = { confirmLogout = true }, modifier = Modifier.fillMaxWidth()) {
                                Text("退出当前账号", color = if (look.dark) MaterialTheme.colorScheme.error else Color(0xffb02c32))
                            }
                        }
                    } else LauncherButton(onClick = { step = ProfileStep.Login }, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) { Text("登录") }
                }
                ProfileStep.Login -> LoginPanel(draft, auth.busy || challenge != null, auth.error, submit)
                ProfileStep.Challenge -> if (challenge != null) {
                    key(challenge) {
                        // Keep the current one-time code across window changes, never in saved state.
                        val code = remember { mutableStateOf("") }
                        if (wide) {
                            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                if (keyboard) LauncherIconButton({ back() }) {
                                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = profileInk)
                                } else Column(Modifier.weight(.42f).fillMaxHeight().skinPanel(strong = true)
                                    .verticalScroll(rememberScrollState()).padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
                                    Text("确认校园身份", fontWeight = FontWeight.Bold, color = profileInk)
                                    Text(if (draft.lastAttempt == null) name else
                                        (if (draft.graduate) "研究生" else "本科生") + " · " +
                                            when (draft.policy) { "direct" -> "直连"; "webvpn" -> "WebVPN"; else -> "自动" },
                                        color = profileMuted)
                                    Text("退出本次验证将清除临时输入。", fontSize = 13.sp, color = profileMuted)
                                }
                                Column(Modifier.weight(.58f).verticalScroll(rememberScrollState())) {
                                    ChallengePanel(challenge, auth.busy, answer, inline = keyboard, input = code)
                                }
                            }
                        } else ChallengePanel(challenge, auth.busy, answer, input = code)
                    }
                }
            }
        }
    }
    if (confirmLogout && loggedIn) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("退出当前账号？") },
            text = { Text("将清除本机保存的账号、密码、课表和校园卡流水缓存，保留手动改课、头像和外观设置。") },
            confirmButton = {
                LauncherTextButton(onClick = {
                    confirmLogout = false
                    logout()
                    step = ProfileStep.Main
                }) { Text("确认退出") }
            },
            dismissButton = {
                LauncherTextButton(onClick = { confirmLogout = false }) { Text("取消") }
            }
        )
    }
}

@Composable
internal fun ProfileEntry(
    icon: ImageVector,
    title: String,
    subtitle: String,
    action: () -> Unit,
    checked: Boolean? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier.fillMaxWidth().clip(rowShape).clickable(role = Role.Button, onClick = action).padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(34.dp).skinPill(), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = LocalLook.current.accent, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = LocalLook.current.body)
            Text(subtitle, color = profileMuted, fontSize = 12.sp)
        }
        if (checked != null) Switch(checked = checked, onCheckedChange = null)
        else Icon(Icons.Rounded.ChevronRight, null, tint = profileMuted)
    }
}
