package cn.xjtu.launcher.feature.community

import android.content.res.AssetManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.IOException
import java.util.UUID

/** Serve the packaged reader and writer on the existing Charon origin. Never handle API requests. */
internal class OpenLifeReader(
    private val assets: AssetManager,
    private val theme: String,
    readerId: String? = null,
) {
    private val reader = readerId?.replace("-", "")?.lowercase()
        ?.takeIf { it.matches(Regex("[0-9a-f]{32}")) }.orEmpty()
    private val article = Regex("/article/[0-9]+")
    private val files = setOf("writer.js", "home.css", "story.css", "browse.js", "math.js", "math.css", "code.js", "code.css")

    fun intercept(request: WebResourceRequest): WebResourceResponse? {
        if (request.method != "GET") return null
        val path = request.url.encodedPath ?: return null
        val headers = mutableMapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff")
        try {
            if (request.isForMainFrame && (path == "/" || path == "/write" || article.matches(path))) {
                val nonce = UUID.randomUUID().toString()
                headers["Content-Security-Policy"] = "default-src 'self'; script-src 'nonce-$nonce'; " +
                    "img-src 'self' data:; font-src 'self' data:; style-src 'self' 'unsafe-inline'; " +
                    "object-src 'none'; base-uri 'none'; frame-src 'none'"
                val html = assets.open(if (path == "/write") "openlife/writer.html" else "openlife/index.html").bufferedReader().use { it.readText() }
                    .replace("__READER__", reader)
                    .replace("__NONCE__", nonce).replace("__SEASON__", theme)
                return WebResourceResponse("text/html", "UTF-8", 200, "OK", headers, html.byteInputStream())
            }
            if (request.isForMainFrame || !path.startsWith("/_reader/")) return null
            val name = path.removePrefix("/_reader/")
            if (name !in files) return null
            val type = if (name.endsWith(".js")) "text/javascript" else "text/css"
            return WebResourceResponse(type, "UTF-8", 200, "OK", headers, assets.open("openlife/$name"))
        } catch (_: IOException) {
            return WebResourceResponse("text/plain", "UTF-8", 503, "Unavailable", headers, null)
        }
    }
}
