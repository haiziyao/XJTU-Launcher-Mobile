package cn.xjtu.launcher.feature.community

import cn.xjtu.launcher.diagnostics.Fault
import android.net.Uri
import android.webkit.*
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import org.json.JSONObject

// Only the bundled writer may request a draft or a system file dialog.
@Composable
internal fun rememberWriterChrome(base: String, account: String): WebChromeClient {
    val ctx = LocalContext.current
    val prefs = remember(account) { CommunityPreferences(ctx, account) }
    val scope = rememberCoroutineScope()
    var pendingImport by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var pendingExport by remember { mutableStateOf<String?>(null) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pendingImport?.onReceiveValue(uri?.let { arrayOf(it) })
        pendingImport = null
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        val contents = pendingExport
        pendingExport = null
        if (contents != null && uri != null) scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    requireNotNull(ctx.contentResolver.openOutputStream(uri)).use { it.write(contents.toByteArray()) }
                }.isSuccess
            }
            Toast.makeText(ctx, if (saved) "已导出" else Fault.Export.report(), Toast.LENGTH_SHORT).show()
        }
    }
    DisposableEffect(base) {
        onDispose { pendingImport?.onReceiveValue(null); pendingImport = null }
    }
    return remember(base, account) {
        object : WebChromeClient() {
            private fun writer(url: String?) = url?.substringBefore('#')?.substringBefore('?') == base + "write"

            override fun onJsPrompt(view: WebView, url: String, message: String, defaultValue: String?, result: JsPromptResult): Boolean {
                val value = defaultValue.orEmpty()
                if (!writer(url) || !writer(view.url) || value.length > 512000) {
                    result.cancel()
                    return true
                }
                val reply = runCatching {
                    when (message) {
                        "ol.read" -> {
                            val data = prefs.draft()
                            if (data.opt("kind") is String) data.put("kind", if (data.optString("kind") == "人物访谈") 0 else 1)
                            if (data.length() == 0) "null" else data.toString()
                        }
                        "ol.save" -> {
                            val data = JSONObject(value)
                            require(data.opt("raw") is String && data.optInt("kind", -1) in 0..1)
                            prefs.saveDraft(data)
                            "ok"
                        }
                        "ol.clear" -> { prefs.saveDraft(null); "ok" }
                        "ol.export" -> {
                            pendingExport = value
                            export.launch("OpenLife.md")
                            "ok"
                        }
                        else -> null
                    }
                }.getOrNull()
                if (reply == null) result.cancel() else result.confirm(reply)
                return true
            }

            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                if (!writer(view.url) || pendingImport != null) return false
                pendingImport = callback
                try { importer.launch(arrayOf("text/*", "application/octet-stream")) }
                catch (_: Exception) { pendingImport = null; callback.onReceiveValue(null) }
                return true
            }
        }
    }
}
