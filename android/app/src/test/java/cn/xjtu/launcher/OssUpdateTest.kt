package cn.xjtu.launcher

import cn.xjtu.launcher.platform.update.download
import cn.xjtu.launcher.platform.update.downloadApk
import cn.xjtu.launcher.platform.update.previewGateway
import java.io.ByteArrayOutputStream
import java.net.URI
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection
import org.junit.Assert.*
import org.junit.Test

class OssUpdateTest {
    private val name = "Launcher-0.1.0-preview.7-arm64.apk"
    private val direct = URI("https://xjtu-launcher.cn/mobile/preview/$name")
    private val gateway = URI("https://xjtu-launcher.cn/download/android-preview/$name")
    private val signed = URI("https://dl.xjtu-launcher.cn/android-preview/$name?Signature=example")
    private val out = ByteArrayOutputStream()
    private val opened = mutableListOf<URI>()

    private class Reply(uri: URI, val status: Int, val location: String?) :
        HttpsURLConnection(uri.toURL()) {
        override fun getResponseCode(): Int {
            assertFalse(instanceFollowRedirects)
            return status
        }
        override fun getHeaderField(name: String) = if (name == "Location") location else null
        override fun getContentLengthLong() = 3L
        override fun getInputStream() = "abc".byteInputStream()
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun getCipherSuite() = "test"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates() = emptyArray<Certificate>()
    }

    private fun fetch(first: Int = 302, second: Int = 200, location: String = signed.toString()) =
        downloadApk(direct, out, 3, { uri ->
            opened.add(uri)
            when (uri) {
                gateway -> Reply(uri, first, location)
                signed -> Reply(uri, second, direct.toString())
                direct -> Reply(uri, 200, null)
                else -> error("Unexpected connection")
            }
        }) {}

    @Test fun selectsOnlyOfficialPreview() {
        assertEquals(gateway, previewGateway(direct))
        for (uri in listOf("https://other.example/mobile/preview/$name", "$direct?test",
            "https://xjtu-launcher.cn/mobile/preview/latest.json",
            "https://xjtu-launcher.cn:9443/mobile/preview/$name")) {
            assertNull(previewGateway(URI(uri)))
        }
    }

    @Test fun followsOneVerifiedRedirect() {
        fetch()
        assertEquals(listOf(gateway, signed), opened)
        assertEquals("abc", out.toString("UTF-8"))
    }

    @Test fun missingMirrorUsesOriginalUrl() {
        fetch(first = 404)
        assertEquals(listOf(gateway, direct), opened)
        opened.clear()
        fetch(second = 404)
        assertEquals(listOf(gateway, signed, direct), opened)
    }

    @Test fun refusesDowngradeWrongHostOrDifferentFile() {
        for (bad in listOf("http://dl.xjtu-launcher.cn/android-preview/$name?x",
            "https://dl.xjtu-launcher.cn.example/android-preview/$name?x",
            "https://user@dl.xjtu-launcher.cn/android-preview/$name?x",
            "https://dl.xjtu-launcher.cn:8443/android-preview/$name?x",
            "https://dl.xjtu-launcher.cn/android-preview/other.apk?x",
            "https://dl.xjtu-launcher.cn/android-preview/$name")) {
            assertThrows(IllegalArgumentException::class.java) { fetch(location = bad) }
        }
        assertTrue(opened.all { it == gateway })
        assertEquals(0, out.size())
    }

    @Test fun noRedirectChainsOrQuotaBypass() {
        assertThrows(IllegalArgumentException::class.java) { fetch(second = 302) }
        assertThrows(IllegalStateException::class.java) { fetch(first = 429) }
        assertFalse(opened.contains(direct))
        assertEquals(0, out.size())
    }
}
