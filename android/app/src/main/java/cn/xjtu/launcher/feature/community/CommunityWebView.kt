package cn.xjtu.launcher.feature.community

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cn.xjtu.launcher.LiveBridge
import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.design.profileInk
import cn.xjtu.launcher.design.skinPanel
import cn.xjtu.launcher.design.components.LauncherButton
import cn.xjtu.launcher.design.components.LauncherTextButton
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay
import org.json.JSONObject

internal const val chatSite = "chat.hub.xjtu.cn"
internal const val openLife = "openlife.hub.xjtu.cn"
private val gateway = Executors.newSingleThreadExecutor()

internal fun siteRequest(input: JSONObject): JSONObject? = try {
    JSONObject(LiveBridge.request(input.toString()))
} catch (_: Exception) {
    null
} catch (_: LinkageError) {
    null
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun CommunityWebView(session: Long, target: Destination, account: String, retry: () -> Unit, home: () -> Unit) {
    val host = target.host
    val alive = remember { AtomicBoolean(true) }
    var origin by remember { mutableStateOf<String?>(null) }
    var browser by remember { mutableStateOf<WebView?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var pageFinished by remember { mutableStateOf(false) }
    // OpenLife builds its entire catalog asynchronously, after the HTML has loaded.
    if (host == openLife && loading && error == null) {
        LaunchedEffect(pageFinished) {
            if (pageFinished) {
                repeat(100) {
                    val view = browser ?: return@LaunchedEffect
                    // Only a boolean crosses into the app. Never extract page or account data.
                    view.evaluateJavascript(
                        "!!(document.body && !document.body.hidden && document.body.innerText.trim())"
                    ) { visible ->
                        if (alive.get() && browser === view && visible == "true") loading = false
                    }
                    delay(250)
                }
            } else {
                delay(60000)
            }
            if (alive.get() && loading && error == null) error = "OpenLife 加载超时，请重试"
        }
    }
    val token = remember { UUID.randomUUID().toString() }
    DisposableEffect(Unit) {
        val main = Handler(Looper.getMainLooper())
        gateway.execute {
            if (!alive.get()) return@execute
            val result = siteRequest(JSONObject().put("op", "openSite").put("session", session)
                .put("host", host).put("token", token))
            main.post {
                if (!alive.get()) return@post
                val port = result?.optInt("port") ?: 0
                if (result?.optString("status") == "ok" && port in 1..65535) {
                    origin = "http://127.0.0.1:$port"
                } else {
                    error = when (result?.optString("code")) {
                        "SessionExpired", "CredentialsRequired", "Superseded" -> "会话已失效，请重新登录"
                        else -> "无法连接社区，请检查网络或稍后重试"
                    }
                }
            }
        }
        onDispose {
            alive.set(false)
            gateway.execute {
                siteRequest(JSONObject().put("op", "closeSite").put("session", session).put("token", token))
            }
        }
    }

    var writing by remember { mutableStateOf<Int?>(null) }
    fun back() {
        val view = browser
        when {
            view != null && view.canGoBack() -> view.goBack()
            else -> home()
        }
    }
    BackHandler { back() }

    val look = LocalLook.current
    val siteName = when (host) {
        openLife -> "OpenLife"
        else -> "Chat"
    }
    Box(
        Modifier.fillMaxSize(),
        Alignment.Center
    ) {
        val base = origin?.plus("/")
        val failure = error
        if (failure != null) {
            Column(
                Modifier.widthIn(max = 410.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(22.dp).skinPanel(strong = true).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(siteName, color = look.accent, fontWeight = FontWeight.SemiBold)
                Text(failure, color = profileInk, textAlign = TextAlign.Center)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LauncherTextButton(onClick = { back() }, waveColor = look.accent) {
                        Text("返回", color = look.accent)
                    }
                    LauncherButton(
                        onClick = retry,
                        colors = ButtonDefaults.buttonColors(containerColor = look.accent, contentColor = Color.White)
                    ) { Text("重试") }
                }
            }
        } else {
            if (base != null) AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    fun css(color: Color) = "#%06x".format(color.toArgb() and 0xffffff)
                    val prefs = CommunityPreferences(ctx, account)
                    val heading = if (look.hasImage) look.foreground else profileInk
                    val alpha = if (look.glass || look.hasImage) look.panel.alpha.coerceAtLeast(.55f) else .94f
                    val software = android.os.Build.HARDWARE in setOf("goldfish", "ranchu")
                    val theme = """
                        html:root {
                            --blue: ${css(look.accent)}; --accent: ${css(look.accent)};
                            --heading: ${css(heading)}; --ink: ${css(profileInk)}; --muted: #545f73;
                            --surface: rgba(255,255,255,$alpha); --soft: ${css(look.milk)}d9;
                            --line: #324d721c; --glass: ${if (look.glass) 1 else 0};
                        }
                        ${if (software) "* { backdrop-filter:none!important; -webkit-backdrop-filter:none!important }" else ""}
                    """.trimIndent()
                    val entry = base + target.path
                    val reader = if (host == openLife) OpenLifeReader(ctx.assets, theme, prefs.readerId) else null
                    val chat = if (host == chatSite) ChatDocument(ctx, prefs, theme, entry) else null
                    WebView(ctx).apply {
                        browser = this
                        layoutParams = android.view.ViewGroup.LayoutParams(-1, -1)
                        settings.useWideViewPort = true
                        setBackgroundColor(android.graphics.Color.TRANSPARENT)
                        if (chat != null) webChromeClient = chat
                        if (software) {
                            setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
                        }
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.cacheMode = WebSettings.LOAD_NO_CACHE
                        settings.domStorageEnabled = true
                        settings.javaScriptEnabled = true
                        val cookies = CookieManager.getInstance()
                        cookies.setAcceptThirdPartyCookies(this, false)
                        webViewClient = object : WebViewClient() {
                            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                                if (alive.get() && browser === view) {
                                    browser = null
                                    error = "页面进程已退出，请重新加载"
                                }
                                return true
                            }

                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                if (!alive.get()) return true
                                val url = request.url.toString()
                                if (request.isForMainFrame && url == base + "_community/back") {
                                    home()
                                    return true
                                }
                                if (host == openLife && request.isForMainFrame && url.startsWith(base) && request.url.path == "/write") {
                                    writing = request.url.getQueryParameter("kind")?.toIntOrNull() ?: -1
                                    return true
                                }
                                if (url.startsWith(base)) return false
                                return true
                            }

                            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                                if (alive.get() && request.url.toString().startsWith(base)) {
                                    return if (chat != null) chat.intercept(request) else reader?.intercept(request)
                                }
                                return WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), null)
                            }

                            private fun startupAsset(request: WebResourceRequest): Boolean =
                                loading && (request.url.toString().startsWith(base + "_community/") ||
                                    (request.url.toString().startsWith(base + "assets/") ||
                                        request.url.toString().startsWith(base + "_reader/")) &&
                                    request.url.lastPathSegment in listOf("browse.js", "home.css", "story.css"))

                            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                                if (!alive.get() || browser !== view) return
                                if (startupAsset(request)) {
                                    error = "$siteName 资源加载失败（HTTP ${response.statusCode}）"
                                } else if (request.isForMainFrame) {
                                    error = "站点暂不可用（HTTP ${response.statusCode}）"
                                }
                            }

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, problem: WebResourceError) {
                                if (!alive.get() || browser !== view) return
                                if (startupAsset(request)) error = "$siteName 资源加载失败，请重试"
                                else if (request.isForMainFrame) error = "无法加载网页，请检查连接"
                            }

                            override fun onPageFinished(view: WebView, url: String) {
                                if (!alive.get() || browser !== view || !url.startsWith(base)) return
                                if (host == openLife) pageFinished = true else loading = false
                            }
                        }
                        // Only the disposable gateway capability reaches WebView. Campus cookies stay in Rust.
                        cookies.setCookie(base, "charon=$token; HttpOnly; SameSite=Strict; Path=/") { ok ->
                            if (alive.get() && browser === this) {
                                if (ok) post {
                                    if (alive.get() && isAttachedToWindow && browser === this) loadUrl(entry)
                                } else error = "无法建立社区会话"
                            }
                        }
                    }
                },
                onRelease = { view ->
                    if (browser === view) view.stopLoading()
                    browser = null
                    view.destroy()
                    // Other local WebViews keep their own preferences.
                    WebStorage.getInstance().deleteOrigin(base.removeSuffix("/"))
                    CookieManager.getInstance().setCookie(base, "charon=; Max-Age=0; HttpOnly; Path=/")
                }
            )
            val kind = writing
            if (kind != null && base != null) {
                OpenLifeWriter(account, kind, base, token) { id ->
                    writing = null
                    if (id != null) browser?.loadUrl(base + "article/" + id)
                }
            }
            if (loading && kind == null) {
                Row(
                    Modifier.padding(20.dp).skinPanel().padding(horizontal = 26.dp, vertical = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = look.accent, strokeWidth = 2.dp)
                    Text("正在打开 $siteName", color = profileInk)
                }
            }
        }
    }
}
