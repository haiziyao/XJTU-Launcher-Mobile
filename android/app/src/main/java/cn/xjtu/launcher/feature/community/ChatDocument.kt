package cn.xjtu.launcher.feature.community

import android.content.Context
import android.webkit.*
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

/** The Charon loopback port changes on every visit. Keep only the reader UUID,
 * display name and own message IDs in an account-specific local namespace. */
internal class CommunityPreferences(context: Context, account: String) {
    private val key = MessageDigest.getInstance("SHA-256").digest(account.toByteArray())
        .joinToString("") { "%02x".format(it) }
    private val store = context.getSharedPreferences("community-$key", Context.MODE_PRIVATE)
    val readerId = store.getString("reader", null) ?: UUID.randomUUID().toString().also {
        store.edit().putString("reader", it).apply()
    }
    fun draft() = runCatching { JSONObject(store.getString("draft", null) ?: "{}") }.getOrElse { JSONObject() }
    fun saveDraft(value: JSONObject?) {
        store.edit().putString("draft", value?.toString()).apply()
    }
    fun chat() = store.getString("chat", null) ?: "{}"

    fun save(value: String): Boolean {
        if (value.length > 8192) return false
        val payload = runCatching { JSONObject(value) }.getOrNull() ?: return false
        val nick = payload.optString("nick")
        val ids = payload.optJSONArray("mine") ?: return false
        if (nick.length > 64 || ids.length() > 200) return false
        val mine = JSONArray()
        for (i in 0 until ids.length()) {
            val id = ids.optLong(i, -1)
            if (id <= 0) return false
            mine.put(id)
        }
        store.edit().putString("chat", JSONObject().put("nick", nick).put("mine", mine).toString()).apply()
        return true
    }
}

internal class ChatDocument(
    private val context: Context,
    private val prefs: CommunityPreferences,
    private val theme: String,
    private val entry: String
) : WebChromeClient() {
    override fun onJsPrompt(view: WebView, url: String, message: String, defaultValue: String?, result: JsPromptResult): Boolean {
        if (url == entry && view.url == entry && message == "save-chat" && prefs.save(defaultValue.orEmpty())) {
            result.confirm("ok")
        } else result.cancel()
        return true
    }

    fun intercept(request: WebResourceRequest): WebResourceResponse? {
        val path = request.url.encodedPath
        if (!request.isForMainFrame && path?.startsWith("/api/") == true) return null
        val headers = mutableMapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff")
        if (request.method == "GET") {
            if (request.isForMainFrame && request.url.toString() == entry) {
                val nonce = UUID.randomUUID().toString()
                headers["Content-Security-Policy"] = "default-src 'none'; script-src 'nonce-$nonce'; " +
                    "connect-src 'self'; style-src 'self' 'unsafe-inline'; base-uri 'none'; form-action 'none'"
                val data = prefs.chat().replace("<", "\\u003c")
                val html = """<!doctype html><html lang="zh-CN"><head><meta charset="utf-8">
                    <meta name="viewport" content="width=device-width,initial-scale=1">
                    <title>聊天室</title><link rel="stylesheet" href="/_community/chat.css"><style>$theme</style>
                    </head><body><div id="app"></div><script nonce="$nonce">window.chatPrefs=$data</script>
                    <script nonce="$nonce" src="/_community/chat.js"></script></body></html>"""
                return WebResourceResponse("text/html", "UTF-8", 200, "OK", headers, html.byteInputStream())
            }
            if (!request.isForMainFrame && (path == "/_community/chat.css" || path == "/_community/chat.js")) {
                val mime = if (path.endsWith(".js")) "text/javascript" else "text/css"
                val stream = runCatching { context.assets.open("community/" + path.substringAfterLast('/')) }.getOrNull()
                if (stream != null) return WebResourceResponse(mime, "UTF-8", 200, "OK", headers, stream)
            }
        }
        return WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", headers, null)
    }
}
