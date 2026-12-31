package cn.xjtu.launcher.feature.settings

import cn.xjtu.launcher.diagnostics.Fault
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.BuildConfig
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.LauncherCard
import cn.xjtu.launcher.design.components.LauncherButton
import cn.xjtu.launcher.design.components.LauncherIconButton
import cn.xjtu.launcher.design.components.LauncherTextButton
import cn.xjtu.launcher.guides.guideTarget
import cn.xjtu.launcher.platform.update.INSTALL_NOTICE
import cn.xjtu.launcher.platform.update.InstallNotice
import cn.xjtu.launcher.platform.update.MAX_APK_BYTES
import cn.xjtu.launcher.platform.update.UpdateRelease
import cn.xjtu.launcher.platform.update.installUpdate
import cn.xjtu.launcher.platform.update.isDownloadInterruption
import cn.xjtu.launcher.platform.update.manifestSource
import cn.xjtu.launcher.platform.update.parseUpdate
import cn.xjtu.launcher.platform.update.receive
import cn.xjtu.launcher.platform.update.receiveApkFile
import cn.xjtu.launcher.platform.update.transfer
import cn.xjtu.launcher.platform.update.updates
import cn.xjtu.launcher.platform.update.verifyArchive
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.*

private enum class Step(val title: String) {
    Idle("XJTU Launcher"), Checking("正在检查更新"), Latest("暂无适用的更新"),
    Found("发现新版本"), Downloading("正在下载"), CheckingFile("正在校验安装包"),
    Ready("校验通过"), Installing("正在准备安装"), Submitted("已交给系统安装"),
    Failed("更新未完成")
}

@Composable
fun Updates(back: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manual = BuildConfig.UPDATE_URL.isBlank()
    val prefs = remember(context) { context.updates }
    var address by remember { mutableStateOf(if (manual) prefs.getString("source", "").orEmpty() else "") }
    var step by remember { mutableStateOf(Step.Idle) }
    var detail by remember { mutableStateOf("") }
    var update by remember { mutableStateOf<UpdateRelease?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var ready by remember { mutableStateOf<File?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val installed = "当前版本 ${BuildConfig.VERSION_NAME} · Android"

    fun showInstallNotice() {
        if (step != Step.Idle && step != Step.Submitted) return
        val key = prefs.getString(INSTALL_NOTICE, null) ?: return
        val notice = InstallNotice.entries.firstOrNull { it.name == key } ?: return
        step = Step.Failed
        update = null
        detail = notice.message
        prefs.edit().remove(INSTALL_NOTICE).apply()
    }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == INSTALL_NOTICE) showInstallNotice()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        showInstallNotice()
        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
            ready?.delete()
        }
    }
    BackHandler { if (step != Step.Installing) back() }

    fun reset() {
        job?.cancel()
        ready?.delete()
        ready = null
        step = Step.Idle
        detail = ""
        update = null
    }

    fun run(first: Step, failure: String, task: suspend CoroutineScope.() -> Unit) {
        step = first
        detail = ""
        job = scope.launch {
            try {
                task()
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                ensureActive()
                val retry = update.takeIf { first == Step.Downloading && error.isDownloadInterruption() }
                reset()
                update = retry
                step = Step.Failed
                detail = when (first) {
                    Step.Checking -> Fault.UpdateCheck.report()
                    Step.Downloading -> {
                        val fallback = Fault.Download.report()
                        if (retry != null) "下载中断，请检查网络后重新下载。（${Fault.Download.id}）" else fallback
                    }
                    Step.Installing -> Fault.Installer.report()
                    else -> failure
                }
            }
        }
    }

    fun checkUpdates() {
        if (job?.isActive == true || step !in listOf(Step.Idle, Step.Failed, Step.Latest, Step.Submitted)) return
        reset()
        val source = runCatching { manifestSource(BuildConfig.UPDATE_URL, address) }.getOrElse {
            detail = if (manual) "请填写不含账号、参数或片段的 HTTPS 清单地址。" else Fault.UpdateCheck.report()
            return
        }
        run(Step.Checking, "请检查网络和更新清单后重试。") {
            update = withContext(Dispatchers.IO) {
                val data = ByteArrayOutputStream()
                receive(source, data, 64L * 1024) {}
                parseUpdate(data.toString("UTF-8"), source, BuildConfig.CHANNEL, context.packageName,
                    BuildConfig.VERSION_CODE, Build.VERSION.SDK_INT, Build.SUPPORTED_ABIS.toList())
            }
            if (manual) prefs.edit().putString("source", source.toString()).apply()
            step = if (update == null) Step.Latest else Step.Found
        }
    }

    fun prepare(release: UpdateRelease? = null, document: Uri? = null) {
        if (job?.isActive == true) return
        if (document == null && (release != update || step !in listOf(Step.Found, Step.Failed))) return
        progress = 0
        val first = if (document == null) Step.Downloading else Step.CheckingFile
        val failure = if (document == null) "下载或校验失败，已丢弃安装包。"
            else "请使用同签名、版本更高的XJTU Launcher APK，并确认文件完整。"
        run(first, failure) {
            val file = File.createTempFile("update-", ".apk", context.cacheDir)
            try {
                val hash = if (document != null) {
                    withContext(Dispatchers.IO) {
                        file.outputStream().use { out ->
                            require(document.scheme == "content")
                            requireNotNull(context.contentResolver.openInputStream(document)).use { input ->
                                transfer(input, out, MAX_APK_BYTES) { ensureActive() }
                            }
                        }
                    }
                } else {
                    val remote = requireNotNull(release)
                    receiveApkFile(remote, file) { count ->
                        progress = (100 * count / remote.bytes).toInt()
                    }
                }
                step = Step.CheckingFile
                val verified = withContext(Dispatchers.IO) {
                    verifyArchive(context, file, hash, release)
                }
                update = verified
                detail = "当前版本 ${BuildConfig.VERSION_NAME} → ${verified.name}（${verified.code}）"
                ready = file
                step = Step.Ready
            } finally {
                if (ready != file) file.delete()
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            reset()
            prepare(document = uri)
        }
    }

    fun install(release: UpdateRelease) {
        if (job?.isActive == true || step != Step.Ready || update != release) return
        if (!context.packageManager.canRequestPackageInstalls()) {
            detail = runCatching {
                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")))
                "允许此来源后，请返回并再次点安装。"
            }.getOrElse { "无法打开设置，请手动允许此来源安装应用。" }
            return
        }
        run(Step.Installing, "无法提交安装，请重新检查更新。") {
            val file = requireNotNull(ready)
            withContext(Dispatchers.IO) { installUpdate(context, file, release) }
            file.delete()
            ready = null
            step = Step.Submitted
            detail = "请按系统提示操作。下次启动时将核对实际版本。"
            showInstallNotice()
        }
    }

    val release = update
    val look = LocalLook.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            LauncherIconButton(onClick = back, modifier = Modifier.skinPill(), enabled = step != Step.Installing) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
            }
            Column {
                Text("检查更新", style = look.title, color = profileInk)
                Text("更新通道 · ${BuildConfig.CHANNEL}", color = profileMuted, fontSize = 13.sp)
            }
        }
        Box(Modifier.fillMaxWidth().skinPanel(strong = true)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Crossfade(step, label = "更新状态") { s ->
                    Box(Modifier.size(65.dp).skinPill(shape = RoundedCornerShape(21.dp), active = true),
                        contentAlignment = Alignment.Center) {
                        if (s in listOf(Step.Checking, Step.CheckingFile, Step.Installing)) {
                            CircularProgressIndicator(color = look.onAccent)
                        } else {
                            val glyph = when (s) {
                                Step.Failed -> Icons.Default.ErrorOutline
                                Step.Ready, Step.Latest -> Icons.Default.CheckCircle
                                Step.Found, Step.Downloading -> Icons.Default.Download
                                else -> Icons.Default.ArrowUpward
                            }
                            Icon(glyph, null, Modifier.size(32.dp), look.onAccent)
                        }
                    }
                }
                Text(step.title + if (step == Step.Found) " ${release?.name}" else "",
                    fontWeight = FontWeight.Bold, fontSize = 21.sp, color = profileInk)
                Text(detail.ifBlank { installed }, fontSize = 14.sp, textAlign = TextAlign.Center,
                    color = if (step == Step.Failed) MaterialTheme.colorScheme.error else profileMuted)
                if (manual && step in listOf(Step.Idle, Step.Failed, Step.Latest, Step.Submitted)) {
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it; reset() },
                        modifier = Modifier.fillMaxWidth(),
                        shape = rowShape,
                        label = { Text("更新清单地址") },
                        placeholder = { Text("https://…/latest.json") },
                        supportingText = { Text("仅填写可信的 HTTPS 地址，检查成功后自动记住。") },
                        singleLine = true
                    )
                }
                when (step) {
                    Step.Submitted, Step.Idle, Step.Failed, Step.Latest -> if (step == Step.Failed && release != null) {
                        LauncherButton(onClick = { prepare(release) }) {
                            Text("重新下载 · %.1f MB".format(release.bytes / 1e6))
                        }
                        LauncherTextButton(onClick = ::checkUpdates) { Text("重新检查") }
                    } else {
                        LauncherButton(
                            onClick = ::checkUpdates,
                            modifier = if (step == Step.Idle && detail.isEmpty() && (!manual || address.isNotBlank()) &&
                                LocalWindowInfo.current.isWindowFocused
                            ) Modifier.guideTarget("settings.update.1") else Modifier
                        ) {
                            Text(if (step == Step.Failed) "重新检查" else "检查更新")
                        }
                    }
                    Step.Found -> if (release != null) {
                        LauncherButton(onClick = { prepare(release) }) {
                            Text("下载 · %.1f MB".format(release.bytes / 1e6))
                        }
                    }
                    Step.Downloading -> {
                        LinearProgressIndicator(progress = { progress / 100f }, color = look.accent, trackColor = look.mist)
                        Text("$progress%", color = look.accent, fontWeight = FontWeight.SemiBold)
                    }
                    Step.Ready -> if (release != null) {
                        LauncherButton(onClick = { install(release) }) { Text("安装更新") }
                    }
                    else -> Unit
                }
                if (step in listOf(Step.Idle, Step.Failed, Step.Latest, Step.Submitted)) {
                    LauncherTextButton(onClick = {
                        runCatching {
                            picker.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream"))
                        }.onFailure { detail = "无法打开系统文件选择器。" }
                    }) { Text("选择本地 APK") }
                }
                if (step in listOf(Step.Checking, Step.Found, Step.Downloading, Step.CheckingFile, Step.Ready)) {
                    LauncherTextButton(onClick = ::reset) { Text(if (step == Step.Found) "稍后再说" else "取消") }
                }
            }
        }
        if (release != null) {
            LauncherCard {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${release.name} 更新内容", fontWeight = FontWeight.Bold)
                    Text(release.notes, color = profileMuted, fontSize = 14.sp, lineHeight = 22.sp)
                }
            }
        }
    }
}
