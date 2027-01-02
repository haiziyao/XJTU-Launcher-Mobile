package cn.xjtu.launcher.feature.campus

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import cn.xjtu.launcher.design.*
import cn.xjtu.launcher.design.components.LauncherIconButton
import cn.xjtu.launcher.design.components.LauncherTextButton

internal const val NCARD_SSO_H5_URL =
    "https://ncard.xjtu.edu.cn/berserker-base/redirect?type=login&loginFrom=h5&synAccessSource=h5"
internal const val SPORTS_SSO_H5_URL =
    "https://tyxylp.xjtu.edu.cn/bdlp_h5_fitness_test/public/index.php/index/login/xjtuLogin"
internal const val DEAN_PORTAL_URL =
    "https://dean.xjtu.edu.cn/"

internal data class InAppWebTarget(
    val title: String,
    val subtitle: String,
    val url: String
)

internal fun isAllowedXjtuWebHost(host: String?): Boolean {
    val clean = host?.trim()?.lowercase() ?: return false
    if (clean == "xjtu.edu.cn" || clean.endsWith(".xjtu.edu.cn")) return true
    if (clean.startsWith("202.117.") || clean.startsWith("10.")) return true
    if (clean.startsWith("172.")) {
        val second = clean.removePrefix("172.").substringBefore('.').toIntOrNull()
        if (second != null && second in 16..31) return true
    }
    return false
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun CampusWebPortalDialog(
    target: InAppWebTarget,
    onPageText: ((url: String, bodyText: String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val look = LocalLook.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var pageTitle by remember(target) { mutableStateOf(target.title) }
    var geoRequest by remember {
        mutableStateOf<Pair<String, GeolocationPermissions.Callback>?>(null)
    }
    val geoPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        geoRequest?.let { (origin, callback) ->
            val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            callback.invoke(origin, granted, false)
        }
        geoRequest = null
    }

    Dialog(
        onDismissRequest = {
            CookieManager.getInstance().flush()
            onDismiss()
        },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = true
        )
    ) {
        BackHandler(enabled = true) {
            val wv = webViewRef
            if (wv != null && wv.canGoBack()) {
                wv.goBack()
            } else {
                CookieManager.getInstance().flush()
                onDismiss()
            }
        }

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = look.dialogSurface,
            contentColor = profileInk
        ) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LauncherIconButton(
                        onClick = {
                            val wv = webViewRef
                            if (wv != null && wv.canGoBack()) {
                                wv.goBack()
                            } else {
                                CookieManager.getInstance().flush()
                                onDismiss()
                            }
                        },
                        modifier = Modifier.skinPill()
                    ) {
                        Icon(
                            if (canGoBack) Icons.AutoMirrored.Rounded.ArrowBack else Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = profileInk
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            pageTitle.ifBlank { target.title },
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = profileInk
                        )
                        Text(
                            target.subtitle,
                            fontSize = 11.sp,
                            color = profileMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    LauncherIconButton(
                        onClick = { webViewRef?.reload() },
                        modifier = Modifier.skinPill()
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新网页", tint = look.accent)
                    }
                    if (canGoBack) {
                        LauncherIconButton(
                            onClick = {
                                CookieManager.getInstance().flush()
                                onDismiss()
                            },
                            modifier = Modifier.skinPill()
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "直接关闭", tint = profileInk)
                        }
                    }
                }

                if (progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier.fillMaxWidth().height(2.5.dp),
                        color = look.accent,
                        trackColor = look.mist
                    )
                } else {
                    HorizontalDivider(color = profileMuted.copy(alpha = 0.14f))
                }

                AndroidView(
                    modifier = Modifier.fillMaxWidth().weight(1f).background(Color.White),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            val cookieManager = CookieManager.getInstance()
                            cookieManager.setAcceptCookie(true)
                            cookieManager.setAcceptThirdPartyCookies(this, true)

                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                databaseEnabled = true
                                useWideViewPort = true
                                loadWithOverviewMode = true
                                builtInZoomControls = true
                                displayZoomControls = false
                                loadsImagesAutomatically = true
                                cacheMode = WebSettings.LOAD_DEFAULT
                                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                setGeolocationEnabled(true)
                            }

                            webChromeClient = object : WebChromeClient() {
                                override fun onGeolocationPermissionsShowPrompt(
                                    origin: String?,
                                    callback: GeolocationPermissions.Callback?
                                ) {
                                    val pageOrigin = origin ?: return
                                    if (callback == null) return
                                    val fine = ContextCompat.checkSelfPermission(
                                        context, Manifest.permission.ACCESS_FINE_LOCATION
                                    ) == PackageManager.PERMISSION_GRANTED
                                    val coarse = ContextCompat.checkSelfPermission(
                                        context, Manifest.permission.ACCESS_COARSE_LOCATION
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (fine || coarse) {
                                        callback.invoke(pageOrigin, true, false)
                                    } else {
                                        geoRequest = pageOrigin to callback
                                        geoPermissionLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION
                                            )
                                        )
                                    }
                                }

                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    progress = newProgress
                                }

                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    val clean = title?.trim().orEmpty()
                                    if (clean.isNotEmpty() && !clean.startsWith("http")) {
                                        pageTitle = clean
                                    }
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val uri = request?.url ?: return false
                                    val scheme = uri.scheme?.lowercase().orEmpty()
                                    if (scheme == "alipays" || scheme == "alipay" || scheme == "weixin") {
                                        val ext = Intent(Intent.ACTION_VIEW, uri).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        if (runCatching { ctx.startActivity(ext) }.isFailure) {
                                            Toast.makeText(ctx, "未安装对应支付客户端，可直接在当前页面完成操作", Toast.LENGTH_SHORT).show()
                                        }
                                        return true
                                    }
                                    if (scheme != "https" && scheme != "http") return true
                                    if (!isAllowedXjtuWebHost(uri.host)) {
                                        val host = uri.host?.lowercase().orEmpty()
                                        if (host.endsWith("alipay.com") || host.endsWith("alipaydev.com") ||
                                            host.endsWith("tenpay.com") || host == "payapp.weixin.qq.com"
                                        ) {
                                            return false
                                        }
                                        Toast.makeText(ctx, "已拦截非校园域名跳转", Toast.LENGTH_SHORT).show()
                                        return true
                                    }
                                    return false
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    canGoBack = view?.canGoBack() == true
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    canGoBack = view?.canGoBack() == true
                                    CookieManager.getInstance().flush()
                                    val cb = onPageText
                                    val pageUrl = url.orEmpty()
                                    if (cb != null && view != null) {
                                        val readBody = {
                                            view.evaluateJavascript("(function(){return document.body ? document.body.innerText : '';})()") { raw ->
                                                if (!raw.isNullOrBlank() && raw != "null") {
                                                    val decoded = runCatching {
                                                        org.json.JSONArray("[$raw]").optString(0)
                                                    }.getOrDefault("")
                                                    if (decoded.isNotBlank()) cb(pageUrl, decoded)
                                                }
                                            }
                                        }
                                        readBody()
                                        view.postDelayed({ readBody() }, 1200L)
                                    }
                                }
                            }

                            webViewRef = this
                            loadUrl(target.url)
                        }
                    },
                    update = { view ->
                        webViewRef = view
                    }
                )
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            CookieManager.getInstance().flush()
            webViewRef?.stopLoading()
            webViewRef?.destroy()
            webViewRef = null
        }
    }
}
