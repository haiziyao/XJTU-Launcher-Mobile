package cn.xjtu.launcher

import cn.xjtu.launcher.platform.update.MAX_APK_BYTES
import cn.xjtu.launcher.platform.update.endpoint
import cn.xjtu.launcher.platform.update.manifestSource
import cn.xjtu.launcher.platform.update.parseUpdate
import cn.xjtu.launcher.platform.update.transfer
import java.io.ByteArrayOutputStream
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class UpdateReleaseTest {
    private val source = endpoint("https://updates.example.org/latest.json")
    private val body = """
        {"channel":"test","applicationId":"test.app","versionCode":2,"versionName":"0.1.1",
        "notes":"离线测试","minSdk":26,"abi":"arm64-v8a","bytes":3,
        "url":"https://updates.example.org/test.apk",
        "sha256":"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"}
    """.trimIndent()

    private fun read(key: String, value: Any) = parseUpdate(
        JSONObject(body).put(key, value).toString(), source, "test", "test.app",
        1, 35, listOf("arm64-v8a")
    )

    @Test fun matchVersionAndDevice() {
        assertEquals(2, read("versionCode", 2)?.code)
        assertEquals("离线测试", read("abi", "universal")?.notes)
        assertNull(read("versionCode", 1))
        assertNull(read("abi", "x86"))
        assertNull(read("minSdk", 36))
    }

    @Test fun builtInSourceWinsAndManualSourceIsPublic() {
        assertEquals(source, manifestSource(source.toString(), "https://other.example.org/x"))
        assertEquals(source, manifestSource("", "  $source  "))
        listOf("http://updates.example.org/a", "$source#fragment", "$source?token=test",
            "https://user@updates.example.org/a", "https://updates.example.org:0/a", "",
            "https://updates.example.org:65536/a").forEach {
            assertThrows(IllegalArgumentException::class.java) { manifestSource("", it) }
        }
    }

    @Test fun defaultHttpsPortAndCaseEquivalent() {
        assertEquals(2, read("url", "https://UPDATES.example.org:443/app.apk")?.code)
    }

    @Test fun stopBeforeWritingCancelledChunk() {
        val out = ByteArrayOutputStream()
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            transfer("abc".byteInputStream(), out, MAX_APK_BYTES) {
                throw java.util.concurrent.CancellationException()
            }
        }
        assertEquals(0, out.size())
    }

    @Test fun blockWrongSource() {
        for (url in listOf("http://updates.example.org/a", "https://updates.example.org:8443/a",
            "https://example.org/a", "https://user@updates.example.org/a", "/test.apk")) {
            assertThrows(IllegalArgumentException::class.java) { read("url", url) }
        }
    }

    @Test fun rejectInvalidMetadata() {
        listOf("channel" to "prod", "applicationId" to "other", "versionCode" to 2.5,
            "versionCode" to "2", "bytes" to 0, "bytes" to Int.MAX_VALUE, "sha256" to "abc"
        ).forEach { (key, value) ->
            assertThrows(IllegalArgumentException::class.java) { read(key, value) }
        }
    }

    @Test fun boundStreamAndVerifyHash() {
        val out = ByteArrayOutputStream()
        val hash = transfer("abc".byteInputStream(), out, 3) { assertEquals(3L, it) }
        assertEquals(read("bytes", 3)?.sha256, hash)
        assertEquals("abc", out.toString("UTF-8"))
        assertThrows(IllegalArgumentException::class.java) {
            transfer("abcd".byteInputStream(), out, 3) {}
        }
        assertEquals(3, out.size())
    }
}
