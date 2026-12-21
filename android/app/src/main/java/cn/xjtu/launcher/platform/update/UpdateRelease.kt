package cn.xjtu.launcher.platform.update

import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

internal const val MAX_APK_BYTES = 512L * 1024 * 1024

internal data class UpdateRelease(
    val code: Int, val name: String, val notes: String, val url: URI?,
    val bytes: Long, val sha256: String, val minSdk: Int
)

internal fun endpoint(value: String): URI = URI.create(value).apply {
    require(scheme == "https" && !host.isNullOrBlank() && userInfo == null && fragment == null)
    require(port == -1 || port in 1..65535)
    require(!rawAuthority.endsWith(":") && rawPath.startsWith("/"))
}

internal fun manifestSource(builtIn: String, manual: String): URI {
    if (builtIn.isNotBlank()) return endpoint(builtIn)
    // Only public addresses are stored locally. Do not persist expiring access tokens.
    return endpoint(manual.trim()).apply { require(rawQuery == null) }
}

internal fun parseUpdate(
    body: String, source: URI, channel: String, app: String,
    installed: Int, sdk: Int, abis: List<String>
): UpdateRelease? {
    val json = JSONObject(body)
    fun string(key: String) = (json.get(key) as String).also { require(it.isNotBlank()) }
    fun number(key: String, max: Long = Int.MAX_VALUE.toLong()): Long {
        val field = json.get(key)
        require(field is Int || field is Long)
        return field.toString().toLong().also { require(it in 1..max) }
    }
    require(string("channel") == channel && string("applicationId") == app)
    val url = endpoint(string("url"))
    require(source.scheme == "https" && url.host.equals(source.host, ignoreCase = true))
    fun URI.httpsPort() = if (port < 0) 443 else port
    require(url.httpsPort() == source.httpsPort())
    val hash = string("sha256")
    require(hash.matches(Regex("[a-fA-F0-9]{64}")))
    val release = UpdateRelease(
        number("versionCode").toInt(), string("versionName"), json.get("notes") as String,
        url, number("bytes", MAX_APK_BYTES), hash, number("minSdk").toInt()
    )
    val abi = string("abi")
    return release.takeIf {
        it.code > installed && it.minSdk <= sdk && (abi == "universal" || abi in abis)
    }
}

internal fun transfer(
    input: InputStream, out: OutputStream, max: Long,
    progress: (Long) -> Unit
): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buf = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        total += n
        require(total <= max)
        progress(total)
        out.write(buf, 0, n)
        digest.update(buf, 0, n)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private const val OFFICIAL = "https://xjtu-launcher.cn"
private val officialApk = Regex("""/mobile/preview/(Launcher-[0-9]+\.[0-9]+\.[0-9]+-preview\.[0-9]+-arm64\.apk)""")

internal fun previewGateway(uri: URI): URI? {
    if (uri.scheme != "https" || !uri.host.equals("xjtu-launcher.cn", true) ||
        uri.port !in listOf(-1, 443) || uri.rawQuery != null || uri.rawFragment != null ||
        uri.userInfo != null) return null
    val name = officialApk.matchEntire(uri.rawPath)?.groupValues?.get(1) ?: return null
    return URI.create("$OFFICIAL/download/android-preview/$name")
}

internal fun signedApk(gateway: URI, location: String): URI {
    val target = endpoint(location)
    require(target.rawAuthority == "dl.xjtu-launcher.cn")
    require(target.rawPath == gateway.rawPath.removePrefix("/download"))
    require(!target.rawQuery.isNullOrBlank())
    return target
}

private fun HttpsURLConnection.configureDownload() {
    instanceFollowRedirects = false
    useCaches = false
    connectTimeout = 10000
    readTimeout = 15000
    setRequestProperty("Accept-Encoding", "identity")
}

// Older clients require the same-origin URL in latest.json. Resolve only official
// APKs through the gateway, and never forward request headers to the signed URL.
internal fun downloadApk(
    source: URI, output: OutputStream, limit: Long,
    open: (URI) -> HttpsURLConnection, progress: (Long) -> Unit
): String {
    val gateway = previewGateway(source)
    if (gateway != null) {
        val request = open(gateway)
        val target = try {
            request.configureDownload()
            when (request.responseCode) {
                302 -> signedApk(gateway, requireNotNull(request.getHeaderField("Location")))
                404 -> null // The website mirror may still be uploading this release.
                else -> error("Update gateway unavailable")
            }
        } finally {
            request.disconnect()
        }
        if (target != null) {
            val oss = open(target)
            try {
                oss.configureDownload()
                if (oss.responseCode != 404) return oss.readDownload(output, limit, progress)
            } finally {
                oss.disconnect()
            }
        }
    }
    return download(open(source), output, limit, progress)
}

private fun HttpsURLConnection.readDownload(
    output: OutputStream, limit: Long, progress: (Long) -> Unit
): String {
    require(responseCode == 200 && contentLengthLong <= limit)
    return inputStream.use { transfer(it, output, limit, progress) }
}

internal fun download(
    connection: HttpsURLConnection, output: OutputStream, limit: Long,
    progress: (Long) -> Unit
): String {
    try {
        connection.configureDownload()
        return connection.readDownload(output, limit, progress)
    } finally {
        connection.disconnect()
    }
}
