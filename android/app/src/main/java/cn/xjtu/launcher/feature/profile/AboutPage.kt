package cn.xjtu.launcher.feature.profile

import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.BuildConfig
import cn.xjtu.launcher.LauncherApplication
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import cn.xjtu.launcher.diagnostics.*
import cn.xjtu.launcher.guides.guideTarget
import kotlinx.coroutines.*

private const val fields = "自动上报只含错误码、应用版本及可用的访问通道和 HTTP 状态码，不含账号、密码、验证码或页面内容。"

@Composable
internal fun AboutPage(heading: Color) {
    val context = LocalContext.current.applicationContext
    val gate = (context as? LauncherApplication)?.feedback
    val wide = landscape
    var panel by remember { mutableStateOf<String?>(null) }
    @Composable fun Version() {
        LauncherCard {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(Icons.Rounded.School, null, tint = LocalLook.current.accent)
                Text("XJTU Launcher", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text("Android ${Build.VERSION.RELEASE} · ${BuildConfig.VERSION_NAME}", color = profileMuted, fontSize = 13.sp)
            }
        }
    }
    @Composable fun Information() {
        Text("应用信息", color = heading, fontWeight = FontWeight.Bold)
        LauncherCard {
            Column {
                ProfileEntry(Icons.Rounded.PrivacyTip, "隐私说明", "账号、课表、校园卡和反馈数据", { panel = "隐私说明" })
                ProfileEntry(Icons.Rounded.Code, "开源许可", "组件版本和版权声明", { panel = "开源许可" })
            }
        }
    }
    @Composable fun Feedback() {
        Text("问题反馈", color = heading, fontWeight = FontWeight.Bold)
        LauncherCard {
            Column {
                ProfileEntry(Icons.Rounded.Feedback, "反馈问题", "发送前核对反馈内容", { panel = "反馈问题" },
                    modifier = Modifier.guideTarget("profile.about.1"))
                if (gate != null) FeedbackSetting(gate)
            }
        }
        Text(fields, color = heading, fontSize = 12.sp, lineHeight = 19.sp)
    }
    if (wide) SplitPanes(first = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Version()
            Information()
        }
    }, second = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) { Feedback() }
    }) else {
        Version()
        Feedback()
        Information()
    }
    when (panel) {
        "隐私说明" -> LauncherSheet("隐私说明", { panel = null }) {
            Text("账号、密码和课表加密保存在本机。查看校园卡时，本机会加密缓存已查询的流水，方便下次查看。退出账号会清除登录凭据、课表和流水缓存。")
            Text("选课清单、收藏和预排志愿按账号加密保存在本机。退出登录后仍会保留，预排不会提交到学校。")
            Text("自动上报须经你同意。$fields")
            Text("手动反馈仅发送预览中的内容。反馈发送到 Launcher 官网，按当前策略保留 12 个月。关闭自动上报后不再发送新报告，已发出的报告无法撤回。")
        }
        "开源许可" -> LauncherSheet("开源许可", { panel = null }) {
            val notices by produceState<List<Pair<String, String>>?>(null) {
                value = withContext(Dispatchers.IO) {
                    listOf("组件清单" to "OpenSource.txt", "OpenLife" to "openlife/NOTICE.txt",
                        "地图 · Three.js" to "seat-plugin/vendor/three/LICENSE",
                        "地图 · Lucide" to "seat-plugin/vendor/lucide/LICENSE").mapNotNull { (name, path) ->
                            runCatching { name to context.assets.open(path).bufferedReader().use { it.readText() } }.getOrNull()
                        }
                }
            }
            var selected by remember { mutableStateOf<String?>(null) }
            if (notices == null) CircularProgressIndicator()
            if (notices?.isEmpty() == true) Text("未能加载随应用提供的许可文件。")
            notices.orEmpty().forEach { (name, text) ->
                LauncherTextButton({ selected = if (selected == name) null else name }) {
                    Text(name)
                    Icon(if (selected == name) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                }
                if (name == selected) text.chunkedParagraphs().forEach {
                    Text(it, fontSize = 12.sp, lineHeight = 17.sp, color = profileInk)
                }
            }
        }
        "反馈问题" -> FeedbackForm({ panel = null })
    }
}

private fun String.chunkedParagraphs() = lineSequence().chunked(50).map { it.joinToString("\n") }.toList()

@Composable
internal fun FeedbackForm(close: () -> Unit, send: (ManualFeedback) -> Boolean = ::submitManualFeedback) {
    var body by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<ManualFeedback?>(null) }
    var sending by remember { mutableStateOf(false) }
    var outcome by remember { mutableStateOf<Boolean?>(null) }
    val scope = rememberCoroutineScope()
    val current = preview
    LauncherSheet(if (current == null) "反馈问题" else "反馈预览", close, canDismiss = !sending) { dismiss ->
        if (current == null) {
            val draft = ManualFeedback(body.trim(), contact.trim())
            OutlinedTextField(body, { body = it }, Modifier.fillMaxWidth(),
                label = { Text("遇到的问题") }, minLines = 3, maxLines = 6, isError = draft.issueCount > 1800,
                supportingText = {
                    Text(if (draft.issueCount > 1800) "超出 ${draft.issueCount - 1800} 个字，请精简后再预览"
                         else "请填写 10 至 1800 个字")
                })
            OutlinedTextField(contact, { contact = it }, Modifier.fillMaxWidth(),
                label = { Text("联系方式（选填）") }, singleLine = true, isError = draft.contactCount > 100,
                supportingText = if (draft.contactCount > 100) ({ Text("联系方式最多 100 个字") }) else null)
            Text("请勿填写账号、密码、验证码或其他敏感信息。", color = profileMuted, fontSize = 13.sp)
            LauncherButton({ preview = draft; outcome = null }, Modifier.fillMaxWidth(), enabled = draft.valid) { Text("预览反馈") }
        } else if (outcome == true) {
            Text("反馈已发送，谢谢你的帮助。")
            LauncherButton(dismiss, Modifier.fillMaxWidth()) { Text("完成") }
        } else {
            Text("遇到的问题", color = profileMuted)
            Text(current.issue)
            Text("应用版本　${current.version}")
            Text("联系方式　${current.contact.ifBlank { "未填写" }}")
            Text("确认后将以上内容发送至 Launcher 官网，保留 12 个月。手动反馈不会更改自动上报设置。",
                fontSize = 13.sp, color = profileMuted)
            if (outcome == false) Text("未能确认发送结果。请稍后再试，避免重复发送。", color = MaterialTheme.colorScheme.error)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LauncherTextButton({ preview = null }, Modifier.weight(1f), enabled = !sending) { Text("返回修改") }
                LauncherButton({
                    if (!sending && outcome == null) {
                        sending = true
                        scope.launch {
                            outcome = withContext(Dispatchers.IO) { runCatching { send(current) }.getOrDefault(false) }
                            sending = false
                        }
                    }
                }, Modifier.weight(1f), enabled = !sending && outcome == null) {
                    Text(if (sending) "发送中…" else "确认发送")
                }
            }
        }
    }
}
