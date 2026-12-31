package cn.xjtu.launcher.feature.campus

import android.annotation.SuppressLint
import android.webkit.*
import cn.xjtu.launcher.design.LocalLook
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import cn.xjtu.launcher.data.CampusTools
import cn.xjtu.launcher.data.SeatCode
import cn.xjtu.launcher.diagnostics.Fault
import cn.xjtu.launcher.guides.guideTarget
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

internal val LocalMapVisible = staticCompositionLocalOf { mutableStateOf(false) }

private const val ORIGIN = "https://seat-plugin.invalid/"

// A missing snapshot is not necessarily a technical failure. In particular,
// a changed area or an occupied booking desk must not count as malformed seat data.
internal data class SeatSnapshot(
    val free: JSONArray? = null, val needsLogin: Boolean = false, val denied: Boolean = false,
    val fault: Fault? = null
)

internal fun seatSnapshot(reply: JSONObject): SeatSnapshot {
    if (reply.optString("status") == "ok") {
        val free = reply.optJSONObject("data")?.optJSONArray("free")
        if (free != null && (0 until free.length()).all { !(free.opt(it) as? String).isNullOrBlank() }) {
            return SeatSnapshot(free = free)
        }
        return SeatSnapshot(fault = Fault.SeatData)
    }
    if (reply.optString("status") != "error") return SeatSnapshot(fault = Fault.SeatData)
    return when (reply.optString("code")) {
        "LibraryLogin", "CredentialsRequired", "SessionExpired" -> SeatSnapshot(needsLogin = true)
        "LibraryDenied" -> SeatSnapshot(denied = true)
        "Parse", "Network", "Unavailable", "Http", "Unexpected", "LibraryUnknown", "" -> SeatSnapshot(fault = Fault.SeatData)
        "Bridge" -> SeatSnapshot(fault = Fault.Bridge)
        "BridgeResponse" -> SeatSnapshot(fault = Fault.BridgeResponse)
        else -> SeatSnapshot()
    }
}

// Scope the native colors to library controls. Leave the drawing and its seat legend intact.
private const val DARK_CONTROLS = """
    :root{color-scheme:dark}
    #app>:not(#space),#sheet{
      --ink:#f5f5f5;--second:#c1c1c1;--mute:#b5b5b5;--line:#ffffff20;--teal:#55deba;
      --blue-strong:var(--blue);--blue-pale:#303030;--float:inset 0 0 0 1px #ffffff1a;
      --shine:linear-gradient(transparent,transparent);color:var(--ink)
    }
    .glass #app>:not(#space),.glass #sheet{--shine:linear-gradient(135deg,#ffffff0e,transparent 48%,#ffffff06)}
    html:root #app :is(.surface,.float,#exit23,#mine,#help,#origin,#results,#loading,#message,#map-key),
    html:root #sheet{background:var(--shine),var(--card);box-shadow:var(--float)}
    #app :is(#exit23,#origin,#query),#app #lookup button,
    #app #lookup #find,#app #dimension button{color:var(--ink)}
    #app #query::placeholder{color:var(--mute)}
    #app :is(.area-icon,.note,.relation),#sheet :is(.dialog-list,.dialog-title button,.choices24,.count24,.review24){
      background:#292929;box-shadow:none
    }
    #app #lookup button#example,#app .primary,#sheet .primary,#sheet .count24 label:has(:checked){background:var(--blue);color:#070707}
    #app #panel .seatActions button:disabled{background:#303030;color:var(--mute)}
    #sheet::backdrop{background:#0009}
"""

// The document is served from packaged files only. No login session or native
// command channel is exposed to scripts, including the confirmation token.
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun SeatPlugin(
    tools: CampusTools, ticket: JSONObject?, scan: SeatCode?,
    onScanned: (SeatCode, String?) -> Unit, choose: (String, String, String) -> Unit,
    menu: (String) -> Unit, back: () -> Unit, autoCheckin: Boolean, setCheckin: (Boolean) -> Unit
) {
    val latestCheckin by rememberUpdatedState(setCheckin)
    val initialCheckin = remember { autoCheckin }
    val latestMenu by rememberUpdatedState(menu)
    val latestChoose by rememberUpdatedState(choose)
    val latestScanned by rememberUpdatedState(onScanned)
    var ready by remember { mutableStateOf<WebView?>(null) }
    LaunchedEffect(ready, ticket) {
        val view = ready ?: return@LaunchedEffect
        val code = JSONObject.quote(ticket?.optString("seat").orEmpty())
        val change = ticket?.optBoolean("canChange") == true
        view.evaluateJavascript("window.displayTicket($code,$change)", null)
    }
    LaunchedEffect(ready, scan) {
        val view = ready ?: return@LaunchedEffect
        if (scan != null) {
            val js = "window.scanFloor(${JSONObject.quote(scan.area)},${JSONObject.quote(scan.seat)})"
            view.evaluateJavascript(js) { result ->
                if (ready === view && view.isAttachedToWindow) {
                    val floor = result?.trim('"')?.takeIf { it.matches(Regex("[a-z]+[0-9]+floor")) }
                    latestScanned(scan, floor)
                }
            }
        }
    }
    // Keep the canvas dimensions stable during the keyboard animation.
    val visible = LocalMapVisible.current
    DisposableEffect(visible) {
        visible.value = true
        onDispose { visible.value = false }
    }
    val scope = rememberCoroutineScope()
    val look = LocalLook.current
    val accent = (look.accent.toArgb() and 0xffffff).toString(16).padStart(6, '0')
    val appearance = "#app>:not(#space),#sheet{--blue:#$accent}" + if (look.dark)
        "#app>:not(#space),#sheet{--card:rgba(27,27,27,${look.panel.alpha.coerceAtLeast(.84f)})}" + DARK_CONTROLS else ""
    LaunchedEffect(ready, appearance, look.glass, look.hasImage, look.opacity) {
        val view = ready ?: return@LaunchedEffect
        if (view.url?.substringBefore('?') != ORIGIN + "index.html") return@LaunchedEffect
        view.evaluateJavascript("""
            (function(){
              const root=document.documentElement,style=document.getElementById('launcher-seat-theme');
              if (!style) return;
              style.textContent=${JSONObject.quote(appearance)};
              root.classList.toggle('glass',${look.glass});
              root.classList.toggle('photo',${look.hasImage});
              root.style.setProperty('--opacity','${look.opacity.coerceIn(35,100)}%');
            })()
        """, null)
    }
    val software = android.os.Build.HARDWARE in setOf("ranchu", "goldfish")
    val page = ORIGIN + "index.html?checkin=$initialCheckin&season=${look.season}&glass=${look.glass}&photo=${look.hasImage}&opacity=${look.opacity}" +
        if (software) "&software=1" else ""
    val guide = if (ready != null) Modifier.guideTarget("spaces.library.map.1") else Modifier
    AndroidView(modifier = Modifier.fillMaxSize().then(guide), factory = { context ->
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
                override fun onPageFinished(view: WebView, url: String) {
                    if (url == page && view.url == page) ready = view
                }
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
                        val stream = runCatching {
                            val raw = context.assets.open("seat-plugin/$path")
                            // Apply the same palette before the first frame, without reloading on theme changes.
                            if (path == "index.html") raw.bufferedReader().use {
                                it.readText().replaceFirst("</head>",
                                    "<style id=\"launcher-seat-theme\">$appearance</style></head>").byteInputStream()
                            } else raw
                        }.getOrNull()
                        if (stream != null) return WebResourceResponse(mime, "utf-8", stream)
                    }
                    return WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), null)
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    if (!request.isForMainFrame || view.url != page || uri.scheme != "seat-plugin") return true
                    if (uri.host == "back" && request.hasGesture()) { back(); return true }
                    if (uri.host == "checkin-pref" && request.hasGesture()) {
                        uri.getQueryParameter("enabled")?.toBooleanStrictOrNull()?.let(latestCheckin)
                        return true
                    }
                    val item = uri.host
                    if (item == "mine" || item == "scan" || item == "list") {
                        if (request.hasGesture()) latestMenu(item)
                        return true
                    }
                    val floor = uri.getQueryParameter("floor") ?: return true
                    val area = uri.getQueryParameter("area") ?: return true
                    when (uri.host) {
                        "pick" -> if (request.hasGesture()) latestChoose(floor, area, uri.getQueryParameter("seat") ?: return true)
                        "read" -> {
                            val id = uri.getQueryParameter("id")?.toIntOrNull() ?: return true
                            scope.launch {
                                val result = tools.booking(JSONObject().put("action", "snapshot")
                                    .put("floor", floor).put("area", area))
                                val (free, needsLogin, denied, fault) = seatSnapshot(result)
                                fault?.report()
                                if (view.isAttachedToWindow) view.evaluateJavascript("window.seatReply($id,$free,$needsLogin,$denied)", null)
                            }
                        }
                    }
                    return true
                }
            }
            post { if (isAttachedToWindow) loadUrl(page) }
        }
    }, onRelease = { ready = null; it.stopLoading(); it.destroy() }, update = {})
}
