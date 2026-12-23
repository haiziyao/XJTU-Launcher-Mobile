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
import cn.xjtu.launcher.design.components.LauncherButton
import cn.xjtu.launcher.design.components.LauncherCard
import cn.xjtu.launcher.design.components.LauncherIconButton
import cn.xjtu.launcher.design.components.LauncherTextButton
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.feature.account.ChallengePanel
import cn.xjtu.launcher.feature.account.LoginPanel

private enum class ProfileStep(val title: String, val subtitle: String) {
    Main("我的", "XJTU Launcher"),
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
    val pending by rememberUpdatedState(auth.busy || challenge != null)
    val cancelCurrent by rememberUpdatedState(cancel)
    DisposableEffect(Unit) {
        onDispose { if (pending) cancelCurrent() }
    }
    fun back() {
        if (wallOnly || initialPage == current.title) return closeWall()
        if (current == ProfileStep.Login || current == ProfileStep.Challenge) cancel()
        step = if (current == ProfileStep.Challenge && !loggedIn) ProfileStep.Login else ProfileStep.Main
    }
    BackHandler(enabled = current != ProfileStep.Main) { back() }

    AnimatedContent(targetState = current, label = "profile") { page ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (page != ProfileStep.Main) {
                    LauncherIconButton(onClick = { back() }, modifier = Modifier.background(Color.White.copy(.82f), CircleShape)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = profileInk)
                    }
                }
                Column(Modifier.padding(horizontal = 4.dp)) {
                    Text(page.title, color = heading, style = look.title)
                    Text(if (page == ProfileStep.Main) "XJTU Launcher · ${look.themeLabel}" else page.subtitle,
                        color = heading.copy(alpha = .85f), fontSize = 13.sp)
                }
            }
            when (page) {
                ProfileStep.Wall -> WallpaperPage(wall)
                ProfileStep.Fonts -> FontPage()
                ProfileStep.Avatar -> key(owner) { PortraitPage(portrait, if (loggedIn) name else "本机头像") }
                ProfileStep.Main -> {
                    Box(Modifier.fillMaxWidth().skinPanel(strong = true)) {
                        Row(
                            Modifier.fillMaxWidth().clip(panelShape).clickable(role = Role.Button) {
                                step = if (loggedIn) ProfileStep.Account else ProfileStep.Login
                            }.padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(13.dp)
                        ) {
                            Box(Modifier.skinPill().clip(CircleShape).clickable(onClickLabel = "更换头像") {
                                step = ProfileStep.Avatar
                            }.padding(3.dp)) { Avatar(portrait) }
                            Column(Modifier.weight(1f)) {
                                Text(name,
                                    fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = profileInk)
                                Text(when {
                                    auth.offline && auth.busy -> "正在恢复登录"
                                    auth.offline -> "离线 · 管理账号"
                                    loggedIn -> "已登录 · 管理账号"
                                    else -> "登录后同步课表"
                                },
                                    fontSize = 13.sp, color = profileMuted)
                            }
                            LauncherTextButton(onClick = { step = ProfileStep.Avatar }) {
                                Text("更换头像", color = look.accent)
                            }
                        }
                    }
                    Text("个性化", Modifier.padding(start = 4.dp), heading, 17.sp, fontWeight = FontWeight.SemiBold)
                    LauncherCard {
                        Column {
                            ProfileEntry(Icons.Rounded.Image, "外观与壁纸", look.themeLabel, { step = ProfileStep.Wall })
                            HorizontalDivider(Modifier.padding(start = 60.dp), color = profileMuted.copy(alpha = .12f))
                            ProfileEntry(Icons.Rounded.TextFields, "字体美化", "字体、字号与字重", { step = ProfileStep.Fonts })
                            HorizontalDivider(Modifier.padding(start = 60.dp), color = profileMuted.copy(alpha = .12f))
                            ProfileEntry(Icons.Rounded.PersonOutline, "个人头像", "本地照片或文字头像", { step = ProfileStep.Avatar })
                        }
                    }
                    Text("应用", Modifier.padding(start = 4.dp), heading, 17.sp, fontWeight = FontWeight.SemiBold)
                    LauncherCard {
                        Column {
                            ProfileEntry(Icons.Rounded.ManageAccounts, "账号管理", "身份与登录方式", { step = ProfileStep.Account })
                            HorizontalDivider(Modifier.padding(start = 60.dp), color = profileMuted.copy(alpha = .12f))
                            ProfileEntry(Icons.Rounded.Download, "检查更新",
                                "当前版本 ${BuildConfig.VERSION_NAME}", updates)
                            (ctx as? cn.xjtu.launcher.LauncherApplication)?.feedback?.let { gate ->
                                HorizontalDivider(Modifier.padding(start = 19.dp), color = profileMuted.copy(alpha = .12f))
                                cn.xjtu.launcher.diagnostics.FeedbackSetting(gate)
                            }
                        }
                    }
                }
                ProfileStep.Account -> {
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
                                Text("退出当前账号", color = Color(0xffb02c32))
                            }
                        }
                    } else LauncherButton(onClick = { step = ProfileStep.Login }, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) { Text("登录") }
                }
                ProfileStep.Login -> LoginPanel(auth.busy || challenge != null, auth.error, submit, auth.policy)
                ProfileStep.Challenge -> if (challenge != null) {
                    key(challenge) { ChallengePanel(challenge, auth.busy, answer) }
                }
            }
        }
    }
    if (confirmLogout && loggedIn) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("退出当前账号？") },
            text = { Text("将清除本机保存的账号、密码和课表缓存，保留手动改课、头像和外观设置。") },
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
    checked: Boolean? = null
) {
    Row(
        Modifier.fillMaxWidth().clip(rowShape).clickable(role = Role.Button, onClick = action).padding(horizontal = 14.dp, vertical = 12.dp),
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
