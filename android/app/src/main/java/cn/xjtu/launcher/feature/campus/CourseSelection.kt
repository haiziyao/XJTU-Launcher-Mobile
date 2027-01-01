package cn.xjtu.launcher.feature.campus

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cn.xjtu.launcher.data.CampusTools
import cn.xjtu.launcher.data.SelectionStorage
import cn.xjtu.launcher.data.selectionMessage
import cn.xjtu.launcher.design.Appearance
import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.design.components.LauncherTextButton
import cn.xjtu.launcher.guides.guideTarget
import kotlinx.coroutines.*
import org.json.JSONObject

private const val ORIGIN = "https://selection.launcher.invalid/"
private const val ENTRY = ORIGIN + "index.html"
private val assets = mapOf(
    "index.html" to "text/html", "style.css" to "text/css", "etched_3.png" to "image/png",
    "app.js" to "text/javascript", "channel.js" to "text/javascript", "model.js" to "text/javascript",
    "phonetic.js" to "text/javascript", "icons.js" to "text/javascript"
)

private class SelectionChannel(val receive: (JSONObject) -> Unit) {
    @JavascriptInterface fun postMessage(wire: String) {
        selectionMessage(wire)?.let(receive)
    }
}

// The wallpaper stays behind the WebView. Only resolved colors and material flags enter the page.
private fun Appearance.selectionStyle(): String {
    fun css(color: Color) = "#%08x".format(Integer.rotateLeft(color.toArgb(), 8)) // ARGB → RGBA
    val colors = JSONObject().apply {
        put("--ink", css(inkColor))
        put("--muted", css(mutedColor))
        put("--blue", css(accent))
        put("--on-accent", css(onAccent))
        put("--mist", css(mist))
        put("--solid", css(surface))
        put("--panel", css(panel))
        put("--dialog", css(dialogSurface))
        put("--heading", css(if (hasImage) foreground else inkColor))
        put("--caption", css(if (hasImage) foreground else mutedColor))
    }
    return """
        (() => {
            const root = document.documentElement;
            root.dataset.launcher = '${if (glass) "glass" else "plain"}';
            root.dataset.scheme = '${if (dark) "dark" else "light"}';
            for (const [name, value] of Object.entries($colors)) root.style.setProperty(name, value);
        })()
    """.trimIndent()
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun CourseSelection(tools: CampusTools, owner: String, openWeek: (() -> Unit)? = null, back: () -> Unit) {
    val latestBack by rememberUpdatedState(back)
    val latestWeek by rememberUpdatedState(openWeek)
    val context = LocalContext.current
    var failed by remember { mutableStateOf(false) }
    if (failed || owner.isBlank()) {
        Column(Modifier.fillMaxSize().padding(24.dp)) {
            Text(if (owner.isBlank()) "请先登录校园账号" else "选课页面无法显示，请更新系统 WebView 后重试。")
            LauncherTextButton(back) { Text("返回") }
        }
        return
    }

    val storage = remember(owner) { SelectionStorage(context, owner) }
    val scope = rememberCoroutineScope()
    var viewer by remember { mutableStateOf<WebView?>(null) }
    val style = LocalLook.current.selectionStyle()
    LaunchedEffect(viewer, style) {
        val web = viewer ?: return@LaunchedEffect
        if (web.url == ENTRY) web.evaluateJavascript(style) {
            if (viewer === web) web.alpha = 1f
        }
    }
    BackHandler {
        val web = viewer
        if (web == null) latestBack()
        else web.evaluateJavascript("window.selectionHost && selectionHost.back()") { closed ->
            if (closed != "true" && web === viewer) latestBack()
        }
    }
    AndroidView(modifier = Modifier.fillMaxSize().guideTarget("services.selection.1"), factory = { ctx ->
        WebView(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(-1, -1)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            alpha = 0f // Reveal only after the host palette replaces the standalone page colors.
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            settings.useWideViewPort = true
            settings.javaScriptEnabled = true
            val web = this
            addJavascriptInterface(SelectionChannel { message ->
                // Local writes run on the ordered WebView bridge thread. Finish a confirmed
                // plan edit even when the user immediately backs out of the page.
                val action = message.getString("action")
                val local = if (action == "read" || action == "save") {
                    runCatching { storage.access(message) }.getOrElse {
                        JSONObject().put("status", "error").put("code", "Storage")
                    }
                } else null
                scope.launch {
                    if (viewer !== web || web.url != ENTRY) return@launch
                    if (action == "exit") {
                        val navigate = if (message.optString("destination") == "personal-week") latestWeek else null
                        (navigate ?: latestBack).invoke()
                        return@launch
                    }
                    val serial = message.getInt("serial")
                    message.remove("serial")
                    val result = try {
                        local ?: tools.selection(message)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        JSONObject().put("status", "error").put("code", "Unavailable")
                    }
                    val quote = withContext(Dispatchers.Default) {
                        JSONObject.quote(result.toString()).replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
                    }
                    ensureActive()
                    if (viewer === web && web.url == ENTRY && web.isAttachedToWindow) {
                        web.evaluateJavascript("selectionHost.accept($serial,$quote)", null)
                        // Let the list and selection window start without waiting for the academic calendar.
                        if (action == "terms" && result.optString("status") == "ok") {
                            val term = try {
                                tools.teachingTerm()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                            if (term != null && viewer === web && web.url == ENTRY && web.isAttachedToWindow) {
                                web.evaluateJavascript("selectionHost.teachingTerm($serial,${JSONObject.quote(term)})", null)
                            }
                        }
                    }
                }
            }, "CourseHost")
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    val url = request.url.toString()
                    val name = url.removePrefix(ORIGIN)
                    val type = assets[name]
                    if (request.method == "GET" && url.startsWith(ORIGIN) && type != null &&
                        request.isForMainFrame == (url == ENTRY)) {
                        val stream = runCatching { ctx.assets.open("selection/$name") }.getOrNull()
                        if (stream != null) return WebResourceResponse(type, if (type == "image/png") null else "utf-8", stream)
                    }
                    return WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), null)
                }
                override fun onPageFinished(view: WebView, url: String) {
                    if (url != ENTRY || view.url != ENTRY || viewer != null) return
                    viewer = view
                    val graduate = owner.endsWith(":graduate")
                    val personalWeek = latestWeek != null
                    view.evaluateJavascript(
                        "!!(window.selectionHost && typeof HTMLDialogElement !== 'undefined' && " +
                            "selectionHost.start({postgraduate:$graduate,personalWeek:$personalWeek}))"
                    ) { ok -> if (viewer === view && ok != "true") failed = true }
                }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    viewer = null
                    failed = true
                    return true
                }
            }
            post { if (isAttachedToWindow) loadUrl(ENTRY) }
        }
    }, onRelease = {
        viewer = null
        it.removeJavascriptInterface("CourseHost")
        it.stopLoading()
        it.destroy()
    }, update = {})
}
