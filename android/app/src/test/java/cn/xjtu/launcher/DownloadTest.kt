package cn.xjtu.launcher

import cn.xjtu.launcher.platform.update.*
import java.io.EOFException
import java.io.InputStream
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URI
import java.security.cert.Certificate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadTest {
    @get:Rule val temporary = TemporaryFolder()
    private val name = "Launcher-0.1.0-preview.7-arm64.apk"
    private val source = URI("https://xjtu-launcher.cn/mobile/preview/$name")
    private val gateway = requireNotNull(previewGateway(source))
    private val mirror = "https://dl.xjtu-launcher.cn/android-preview/$name"
    private val release = UpdateRelease(7, "test", "", source, 3,
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", 26)

    private open class Reply(
        uri: URI, val status: Int = 200, val location: String? = null,
        val body: InputStream = "abc".byteInputStream()
    ) : HttpsURLConnection(uri.toURL()) {
        override fun getResponseCode(): Int {
            assertFalse(instanceFollowRedirects)
            assertTrue(connectTimeout > 0 && readTimeout > 0)
            return status
        }
        override fun getHeaderField(name: String) = if (name == "Location") location else null
        override fun getContentLengthLong() = -1L
        override fun getInputStream() = body
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun getCipherSuite() = "test"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates() = emptyArray<Certificate>()
    }

    @Test fun shortReadRestartsFromFreshGatewayAndTruncatesThePartialFile() = runBlocking {
        val bytes = mutableListOf<Long>()
        val file = temporary.newFile()
        val opened = mutableListOf<URI>()
        val first = URI("$mirror?Signature=one")
        val second = URI("$mirror?Signature=two")
        val hash = receiveApkFile(release, file, { uri ->
            opened.add(uri)
            when (uri) {
                gateway -> Reply(uri, 302, if (opened.size == 1) first.toString() else second.toString())
                first -> Reply(uri, body = "xy".byteInputStream())
                second -> Reply(uri)
                else -> error("Unexpected source")
            }
        }) { bytes += it }
        assertEquals(listOf(gateway, first, gateway, second), opened)
        assertEquals(listOf(2L, 0L, 3L), bytes)
        assertEquals("abc", file.readText())
        assertEquals(release.sha256, hash)
    }

    @Test fun timeoutThenAnotherInterruptionStopsAfterOneRetry() {
        val opened = mutableListOf<URI>()
        val direct = URI("https://updates.example.org/app.apk")
        assertThrows(EOFException::class.java) {
            runBlocking {
                receiveApkFile(release.copy(url = direct), temporary.newFile(), { uri ->
                    opened.add(uri)
                    if (opened.size == 1) throw SocketTimeoutException()
                    Reply(uri, body = "x".byteInputStream())
                }) {}
            }
        }
        assertEquals(listOf(direct, direct), opened)
    }

    @Test fun neverRepeatsALargePartialTransfer() {
        val partial = ByteArray(1024 * 1024 + 1)
        var requests = 0
        assertThrows(EOFException::class.java) {
            runBlocking {
                val remote = release.copy(url = URI("https://updates.example.org/file.apk"), bytes = partial.size + 1L)
                receiveApkFile(remote, temporary.newFile(), { uri ->
                    requests++
                    Reply(uri, body = partial.inputStream())
                }) {}
            }
        }
        assertEquals(1, requests)
    }

    @Test fun noRetryOrOriginBypassForQuotaBadRedirectOrTlsFailure() {
        val failures: List<(URI) -> HttpsURLConnection> = listOf(
            { Reply(it, 429) },
            { Reply(it, 302, "https://other.example.org/android-preview/$name?Signature=invalid") },
            { throw SSLHandshakeException("test") }
        )
        for (failure in failures) {
            val opened = mutableListOf<URI>()
            assertThrows(Exception::class.java) {
                runBlocking {
                    receiveApkFile(release, temporary.newFile(), { uri ->
                        opened.add(uri)
                        failure(uri)
                    }) {}
                }
            }
            assertEquals(listOf(gateway), opened)
        }
    }

    @Test fun cancellingBlockedReadDisconnectsWithoutRetryingOrReportingSocketFailure() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val disconnected = CountDownLatch(1)
        var requests = 0
        val blocked = object : InputStream() {
            override fun read(): Int {
                started.complete(Unit)
                check(disconnected.await(5, TimeUnit.SECONDS))
                throw SocketException("connection closed")
            }
        }
        val direct = URI("https://updates.example.org/file.apk")
        val worker = async {
            receiveApkFile(release.copy(url = direct), temporary.newFile(), { uri ->
                requests++
                object : Reply(uri, body = blocked) {
                    override fun disconnect() = disconnected.countDown()
                }
            }) {}
        }
        withTimeout(5_000) { started.await() }
        worker.cancelAndJoin()
        assertTrue(worker.isCancelled)
        assertEquals(0L, disconnected.count)
        assertEquals(1, requests)
    }
}
