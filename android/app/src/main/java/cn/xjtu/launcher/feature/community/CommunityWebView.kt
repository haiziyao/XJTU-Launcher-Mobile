package cn.xjtu.launcher.feature.community

import cn.xjtu.launcher.diagnostics.Fault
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
import cn.xjtu.launcher.design.skinPanel
import cn.xjtu.launcher.design.components.LauncherButton
import cn.xjtu.launcher.design.components.LauncherTextButton
import cn.xjtu.launcher.guides.guideTarget
import java.io.SequenceInputStream
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay
import org.json.JSONObject

internal const val chatSite = "chat.hub.xjtu.cn"
internal const val openLife = "openlife.hub.xjtu.cn"
private val gateway = Executors.newSingleThreadExecutor()

// Only the bundled page type is kept. The WebView exposes no native coordinates
// for its toolbar, so target the page without reading its content or draft.
private enum class CommunityGuide { Chat, Catalog, Saved, Article, Writer }

private fun communityGuide(host: String, path: String): CommunityGuide? {
    val route = path.substringBefore('?').substringBefore('#')
    return when {
        host == chatSite && route.isEmpty() && !path.contains("action=rename") -> CommunityGuide.Chat
        host != openLife -> null
        route == "write" -> CommunityGuide.Writer
        route.startsWith("article/") && articleId.matches(route.removePrefix("article/")) -> CommunityGuide.Article
        route.isNotEmpty() -> null
        path == "?saved=1" -> CommunityGuide.Saved
        else -> CommunityGuide.Catalog
    }
}

private const val darkChat = """
    html:root dialog { background:var(--solid); color:var(--ink) }
    html:root dialog input { background:var(--soft); border-color:var(--line) }
    html:root .mine p, #composer button, html:root dialog button[type=submit] { color:var(--on-accent) }
    html:root .avatar[data-tone], html:root .avatar { background:var(--soft); color:var(--accent) }
"""

private const val darkReader = """
    html:root { color:var(--ink); background:transparent; --gray:var(--muted) }
    html:root body::before { display:none }
    html:root .prose, html:root .prose blockquote {
        --accent:var(--blue); --tone:var(--soft); --hi:#725800; color:var(--ink)
    }
    html:root .prose h1, html:root .prose h2, html:root .prose h3 { color:var(--ink) }
    html:root .prose .meta { color:var(--muted) }
    html:root .prose pre, html:root .prose .hljs { background:var(--soft); color:var(--ink) }
    html:root .prose .hljs span { color:inherit }
    html:root .prose .hljs .hljs-comment { color:var(--muted) }
    html:root .prose .hljs .hljs-keyword, html:root .prose .hljs .hljs-title { color:var(--blue) }
    html:root .prose .hljs .hljs-string { color:#80dab3 }
    html:root .prose .hljs .hljs-number { color:#ffc16f }
    html:root .by b, html:root .line .k1, html:root #reactions [aria-pressed=true] {
        color:var(--accent); background:var(--soft)
    }
    html:root dialog { background:var(--solid); color:var(--ink) }
"""

private const val darkWriter = """
    html:root .pane, html:root .mid, html:root .paper article, html:root #phone,
    html:root .actions button:not(.blue), html:root .pill {
        background:var(--surface); border-color:var(--line); box-shadow:none
    }
    html:root .mid .active, html:root #phone button, html:root .toolbar select,
    html:root #tools button:hover, html:root #sync:hover { background:var(--soft); color:var(--accent) }
    html:root .mobilePreview #editmobile, html:root body:not(.mobilePreview) #showmobile {
        background:transparent; color:var(--muted)
    }
    html:root button.blue { background:var(--accent); color:var(--on-accent) }
    html:root #fields input, html:root #fields textarea { background:var(--soft); border-color:var(--line) }
    html:root .cm-content { caret-color:var(--accent) }
    html:root .cm-content .cm-line span { color:var(--ink) }
    html:root .cm-cursor { border-left-color:var(--ink) }
    html:root .cm-selectionBackground { background:var(--line)!important }
"""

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
    var guide by remember { mutableStateOf<CommunityGuide?>(null) }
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
            if (alive.get() && loading && error == null) error = Fault.Page.report()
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
                        else -> Fault.Site.report()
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
                Text(failure, color = look.inkColor, textAlign = TextAlign.Center)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LauncherTextButton(onClick = { back() }, waveColor = look.accent) {
                        Text("返回", color = look.accent)
                    }
                    LauncherButton(
                        onClick = retry,
                        colors = ButtonDefaults.buttonColors(containerColor = look.accentFill, contentColor = Color.White)
                    ) { Text("重试") }
                }
            }
        } else {
            val writer = if (host == openLife && base != null) rememberWriterChrome(base, account) else null
            if (base != null) AndroidView(
                modifier = Modifier.fillMaxSize().then(when (if (loading) null else guide) {
                    CommunityGuide.Chat -> Modifier.guideTarget("community.chat.1")
                    CommunityGuide.Catalog -> Modifier.guideTarget("community.catalog.1")
                    CommunityGuide.Saved -> Modifier.guideTarget("community.saved.1")
                    CommunityGuide.Article -> Modifier.guideTarget("community.read.1")
                    CommunityGuide.Writer -> Modifier.guideTarget("community.write.1")
                    null -> Modifier
                }),
                factory = { ctx ->
                    fun css(color: Color) = "#%06x".format(color.toArgb() and 0xffffff)
                    val prefs = CommunityPreferences(ctx, account)
                    val heading = if (look.hasImage) look.foreground else look.inkColor
                    val alpha = if (look.glass || look.hasImage) look.panel.alpha.coerceAtLeast(.55f) else .94f
                    val surface = css(look.surface) + "%02x".format((alpha * 255).toInt())
                    val software = android.os.Build.HARDWARE in setOf("goldfish", "ranchu")
                    val theme = """
                        html:root {
                            color-scheme: ${if (look.dark) "dark" else "light"};
                            --blue: ${css(look.accent)}; --accent: ${css(look.accent)};
                            --on-accent: ${css(look.onAccent)}; --solid: ${css(look.surface)};
                            --heading: ${css(heading)}; --ink: ${css(look.inkColor)}; --muted: ${css(look.mutedColor)};
                            --surface: $surface; --soft: ${css(if (look.dark) look.mist else look.milk)}d9;
                            --line: ${if (look.dark) "#ffffff20" else "#324d721c"}; --glass: ${if (look.glass) 1 else 0};
                        }
                        ${if (!look.dark) "" else if (host == chatSite) darkChat else darkReader}
                        ${if (software) "* { backdrop-filter:none!important; -webkit-backdrop-filter:none!important }" else ""}
                    """.trimIndent()
                    // The packaged writer has no theme placeholder. Extend its local stylesheet
                    // in memory so the draft and editor never need to be reloaded.
                    val writerCss = if (host == openLife && look.dark) (theme + darkWriter).toByteArray() else null
                    val entry = base + target.path
                    val reader = if (host == openLife) OpenLifeReader(ctx.assets, theme, prefs.readerId) else null
                    val chat = if (host == chatSite) ChatDocument(ctx, prefs, theme, entry) else null
                    WebView(ctx).apply {
                        browser = this
                        layoutParams = android.view.ViewGroup.LayoutParams(-1, -1)
                        settings.useWideViewPort = true
                        setBackgroundColor(android.graphics.Color.TRANSPARENT)
                        webChromeClient = chat ?: writer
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
                            private var navigating = true

                            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                                if (!alive.get() || browser !== view) return
                                navigating = true
                                guide = null
                            }

                            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                                // OpenLife also uses history.pushState to open an article in place.
                                if (!navigating && alive.get() && browser === view && url.startsWith(base)) {
                                    guide = communityGuide(host, url.removePrefix(base))
                                }
                            }

                            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                                if (alive.get() && browser === view) {
                                    browser = null
                                    error = Fault.Renderer.report()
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
                                if (url.startsWith(base)) return false
                                return true
                            }

                            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                                if (alive.get() && request.url.toString().startsWith(base)) {
                                    if (chat != null) return chat.intercept(request)
                                    val response = reader?.intercept(request) ?: return null
                                    if (writerCss != null && request.url.encodedPath == "/_reader/story.css" &&
                                        response.mimeType == "text/css") {
                                        response.data = SequenceInputStream(response.data, writerCss.inputStream())
                                    }
                                    return response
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
                                    error = Fault.Resource.report(status = response.statusCode)
                                } else if (request.isForMainFrame) {
                                    error = Fault.Page.report(status = response.statusCode)
                                }
                            }

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, problem: WebResourceError) {
                                if (!alive.get() || browser !== view) return
                                if (startupAsset(request)) error = Fault.Resource.report()
                                else if (request.isForMainFrame) error = Fault.Page.report()
                            }

                            override fun onPageFinished(view: WebView, url: String) {
                                if (!alive.get() || browser !== view || !url.startsWith(base)) return
                                navigating = false
                                guide = communityGuide(host, url.removePrefix(base))
                                if (host == openLife) pageFinished = true else loading = false
                            }
                        }
                        // Only the disposable gateway capability reaches WebView. Campus cookies stay in Rust.
                        cookies.setCookie(base, "charon=$token; HttpOnly; SameSite=Strict; Path=/") { ok ->
                            if (alive.get() && browser === this) {
                                if (ok) post {
                                    if (alive.get() && isAttachedToWindow && browser === this) loadUrl(entry)
                                } else error = Fault.Cookie.report()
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
            if (loading) {
                Row(
                    Modifier.padding(20.dp).skinPanel().padding(horizontal = 26.dp, vertical = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = look.accent, strokeWidth = 2.dp)
                    Text("正在打开 $siteName", color = look.inkColor)
                }
            }
        }
    }
}
