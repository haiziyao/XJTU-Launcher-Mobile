package cn.xjtu.launcher.platform.update

import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*

private fun openHttps(uri: URI) = uri.toURL().openConnection() as HttpsURLConnection

internal fun Exception.isDownloadInterruption() =
    this is EOFException || this is SocketTimeoutException || this is SocketException

// Bound duplicate traffic on mobile connections. A retry always starts with the
// original manifest URL so the gateway and its redirect checks run again.
private const val MAX_REPEATED_BYTES = 1024L * 1024

internal suspend fun receiveApkFile(
    release: UpdateRelease, file: File,
    connection: (URI) -> HttpsURLConnection = ::openHttps, progress: (Long) -> Unit
): String = withContext(Dispatchers.IO) {
    val source = requireNotNull(release.url)
    var received = 0L
    suspend fun attempt(): String {
        currentCoroutineContext().ensureActive()
        received = 0L
        val hash = file.outputStream().use { out ->
            receive(source, out, release.bytes, apk = true, connection = connection) { count ->
                received = count
                progress(count)
            }
        }
        if (received < release.bytes) throw EOFException()
        return hash
    }
    try {
        attempt()
    } catch (failure: IOException) {
        ensureActive()
        if (!failure.isDownloadInterruption() || received > MAX_REPEATED_BYTES) throw failure
        delay(500)
        progress(0L)
        attempt()
    }
}

// Cancelling a coroutine alone does not close a blocking HTTPS read.
internal suspend fun receive(
    uri: URI, out: OutputStream, limit: Long, apk: Boolean = false,
    connection: (URI) -> HttpsURLConnection = ::openHttps, progress: (Long) -> Unit
) = withContext(Dispatchers.IO) {
    val active = AtomicReference<HttpsURLConnection?>()
    val reading = async {
        fun open(target: URI): HttpsURLConnection {
            ensureActive()
            val request = connection(target)
            active.set(request)
            if (!isActive) {
                request.disconnect()
                ensureActive()
            }
            return request
        }
        val report: (Long) -> Unit = { ensureActive(); progress(it) }
        try {
            if (apk) downloadApk(uri, out, limit, ::open, report)
            else download(open(uri), out, limit, report)
        } catch (failure: IOException) {
            // disconnect() can surface cancellation as a socket failure.
            ensureActive()
            throw failure
        }
    }
    try {
        reading.await()
    } finally {
        if (!reading.isCompleted) active.get()?.disconnect()
    }
}
