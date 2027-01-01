package cn.xjtu.launcher

import cn.xjtu.launcher.platform.update.download
import cn.xjtu.launcher.platform.update.downloadApk
import cn.xjtu.launcher.platform.update.endpoint
import cn.xjtu.launcher.platform.update.parseUpdate
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import javax.net.ssl.HttpsURLConnection
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Explicitly opt in to a public, read-only HTTPS check. Does not install anything. */
class PublishedUpdateTest {
    @Test fun checkHostedApk() {
        assumeTrue(System.getenv("VERIFY_PREVIEW") == "1")
        val source = endpoint(BuildConfig.UPDATE_URL)
        val data = ByteArrayOutputStream()
        download(source.toURL().openConnection() as HttpsURLConnection, data, 65536) {}
        fun check(code: Int) = parseUpdate(data.toString("UTF-8"), source, BuildConfig.CHANNEL,
            BuildConfig.APPLICATION_ID, code, 26, listOf("arm64-v8a"))
        val update = requireNotNull(check(BuildConfig.VERSION_CODE - 1))
        assertEquals(BuildConfig.VERSION_CODE, update.code)
        assertEquals(BuildConfig.VERSION_NAME, update.name)
        // Public previews can skip a local-only candidate (26 → 28).
        if (update.code > 2) assertEquals(update, check(update.code - 2))
        assertNull(check(update.code))
        var bytes = 0L
        val hosts = mutableListOf<String>()
        val hash = downloadApk(requireNotNull(update.url), OutputStream.nullOutputStream(), update.bytes,
            { uri ->
                hosts.add(uri.host)
                (uri.toURL().openConnection() as HttpsURLConnection).apply {
                    // Get a signed GET URL without recording a user download.
                    // Only the gateway probe uses HEAD. OSS still serves the entire APK.
                    if (uri.host == "xjtu-launcher.cn" && uri.path.startsWith("/download/")) {
                        requestMethod = "HEAD"
                    }
                }
            }) { bytes = it }
        assertEquals(listOf("xjtu-launcher.cn", "dl.xjtu-launcher.cn"), hosts)
        assertEquals(update.bytes, bytes)
        assertEquals(update.sha256, hash)
    }
}
