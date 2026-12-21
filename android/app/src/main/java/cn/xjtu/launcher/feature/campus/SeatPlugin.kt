package cn.xjtu.launcher.feature.campus

import android.annotation.SuppressLint
import android.webkit.*
import cn.xjtu.launcher.design.LocalLook
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import cn.xjtu.launcher.data.CampusTools
import kotlinx.coroutines.launch
import org.json.JSONObject

internal val LocalMapVisible = staticCompositionLocalOf { mutableStateOf(false) }

private const val ORIGIN = "https://seat-plugin.invalid/"

// The document is served from packaged files only. No login session or native
// command channel is exposed to scripts, including the confirmation token.
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun SeatPlugin(tools: CampusTools, choose: (String, String, String) -> Unit, back: () -> Unit) {
    // Keep the canvas dimensions stable during the keyboard animation.
    val visible = LocalMapVisible.current
    DisposableEffect(visible) {
        visible.value = true
        onDispose { visible.value = false }
    }
    val scope = rememberCoroutineScope()
    val look = LocalLook.current
    val software = android.os.Build.HARDWARE in setOf("ranchu", "goldfish")
    val page = ORIGIN + "index.html?season=${look.season}&glass=${look.glass}&photo=${look.hasImage}&opacity=${look.opacity}" +
        if (software) "&software=1" else ""
    AndroidView(modifier = Modifier.fillMaxSize(), factory = { context ->
        WebView(context).apply {
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
            settings.useWideViewPort = true
            layoutParams = android.view.ViewGroup.LayoutParams(-1, -1)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            settings.domStorageEnabled = true
            settings.javaScriptEnabled = true
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    val path = request.url.toString().substringBefore("?").removePrefix(ORIGIN)
                    val mime = when (path.substringAfterLast('.')) {
                        "html" -> "text/html"
                        "js" -> "application/javascript"
                        "css" -> "text/css"
                        else -> null
                    }
                    if (mime != null && request.url.toString().startsWith(ORIGIN) &&
                        path.matches(Regex("[A-Za-z0-9_./-]+")) && ".." !in path) {
                        val stream = runCatching { context.assets.open("seat-plugin/$path") }.getOrNull()
                        if (stream != null) return WebResourceResponse(mime, "utf-8", stream)
                    }
                    return WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), null)
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    if (!request.isForMainFrame || view.url != page || uri.scheme != "seat-plugin") return true
                    if (uri.host == "back" && request.hasGesture()) { back(); return true }
                    val floor = uri.getQueryParameter("floor") ?: return true
                    val area = uri.getQueryParameter("area") ?: return true
                    when (uri.host) {
                        "pick" -> if (request.hasGesture()) choose(floor, area, uri.getQueryParameter("seat") ?: return true)
                        "read" -> {
                            val id = uri.getQueryParameter("id")?.toIntOrNull() ?: return true
                            scope.launch {
                                val result = tools.booking(JSONObject().put("action", "snapshot")
                                    .put("floor", floor).put("area", area))
                                val free = result.optJSONObject("data")?.optJSONArray("free")
                                val needsLogin = result.optString("code") == "LibraryLogin"
                                if (view.isAttachedToWindow) view.evaluateJavascript("window.seatReply($id,$free,$needsLogin)", null)
                            }
                        }
                    }
                    return true
                }
            }
            post { if (isAttachedToWindow) loadUrl(page) }
        }
    }, onRelease = { it.stopLoading(); it.destroy() }, update = {})
}
