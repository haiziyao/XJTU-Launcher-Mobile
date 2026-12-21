package cn.xjtu.launcher.feature.community

import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal fun publishArticle(base: String, token: String, payload: JSONObject): Long {
    require(base.matches(Regex("http://127[.]0[.]0[.]1:[0-9]+/")))
    val connection = URL(base + "api/posts").openConnection() as HttpURLConnection
    try {
        val bytes = payload.toString().toByteArray()
        connection.apply {
            instanceFollowRedirects = false
            connectTimeout = 5000
            readTimeout = 30000
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Cookie", "charon=$token")
            setRequestProperty("Origin", base.removeSuffix("/"))
            setRequestProperty("Content-Type", "application/json")
            setFixedLengthStreamingMode(bytes.size)
        }
        connection.outputStream.use { it.write(bytes) }
        check(connection.responseCode in 200..299)
        return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            .getLong("id").also { check(it > 0) }
    } finally {
        connection.disconnect()
    }
}

@Composable
internal fun OpenLifeWriter(account: String, initial: Int, base: String, token: String, close: (Long?) -> Unit) {
    val context = LocalContext.current
    val prefs = remember(account) { CommunityPreferences(context, account) }
    val draft = remember(prefs) { prefs.draft() }
    val kinds = listOf("人物访谈", "个人自述")
    var kind by remember { mutableStateOf(draft.optString("kind", kinds.getOrNull(initial) ?: kinds.last())) }
    var title by remember { mutableStateOf(draft.optString("title")) }
    var author by remember { mutableStateOf(draft.optString("author")) }
    var body by remember { mutableStateOf(draft.optString("body")) }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val look = LocalLook.current
    fun payload() = JSONObject().put("title", title.trim()).put("body", body)
        .put("kind", kind).put("author", author.trim())
    fun save() = prefs.saveDraft(if (title.isBlank() && body.isBlank() && author.isBlank()) null else payload())
    fun leave() { if (!busy) { save(); close(null) } }
    LaunchedEffect(title, body, author, kind) { delay(450); save() }
    Dialog(::leave, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = look.milk.copy(alpha = 1f), contentColor = profileInk) {
            Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LauncherIconButton(::leave) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") }
                    Text("写一篇", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    LauncherTextButton(::leave, enabled = !busy) { Text("存草稿") }
                    LauncherButton({ confirm = true }, enabled = !busy && title.isNotBlank() && body.isNotBlank()) {
                        Text(if (busy) "发布中" else "发布")
                    }
                }
                if (failed) Text("未确认发布结果，已保留草稿。请先检查文章列表，避免重复发布。", color = MaterialTheme.colorScheme.error)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        kinds.forEach { item -> FilterChip(item == kind, { kind = item }, { Text(item) }, enabled = !busy) }
                    }
                    Column(Modifier.fillMaxWidth().skinPanel(strong = true).padding(8.dp)) {
                        val fields = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = look.accent, unfocusedIndicatorColor = look.mist,
                            focusedTextColor = profileInk, unfocusedTextColor = profileInk, cursorColor = look.accent)
                        TextField(title, { if (it.length <= 80) title = it }, Modifier.fillMaxWidth(),
                            colors = fields, enabled = !busy, singleLine = true, placeholder = { Text("文章标题") })
                        TextField(author, { if (it.length <= 20) author = it }, Modifier.fillMaxWidth(),
                            colors = fields, enabled = !busy, singleLine = true, placeholder = { Text("署名（选填，默认游客）") })
                        TextField(body, { if (it.length <= 30000) body = it }, Modifier.fillMaxWidth(),
                            colors = fields, enabled = !busy, minLines = 9, placeholder = { Text("从一个难忘的瞬间开始…") })
                    }
                    Text("草稿仅保存在本机 · ${body.length} / 30000", Modifier.padding(10.dp))
                }
            }
        }
        if (confirm) AlertDialog(onDismissRequest = { confirm = false },
            title = { Text("公开发布这篇文章？") },
            text = { Text("《$title》将以“${author.trim().ifBlank { "游客" }}”的署名出现在 OpenLife。") },
            dismissButton = { LauncherTextButton({ confirm = false }) { Text("继续编辑") } },
            confirmButton = {
                LauncherButton({
                    if (!busy) {
                        confirm = false
                        busy = true
                        failed = false
                        save()
                        val request = payload()
                        scope.launch {
                            try {
                                val id = withContext(Dispatchers.IO) { publishArticle(base, token, request) }
                                prefs.saveDraft(null)
                                close(id)
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { failed = true }
                            finally { busy = false }
                        }
                    }
                }) { Text("确认发布") }
            })
    }
}
