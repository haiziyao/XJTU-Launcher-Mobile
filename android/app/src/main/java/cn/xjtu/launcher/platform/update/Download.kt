package cn.xjtu.launcher.platform.update

import java.io.OutputStream
import java.net.URI
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*

// Cancelling a coroutine alone does not close a blocking HTTPS read.
internal suspend fun receive(
    uri: URI, out: OutputStream, limit: Long, apk: Boolean = false, progress: (Long) -> Unit
) = withContext(Dispatchers.IO) {
    val active = AtomicReference<HttpsURLConnection?>()
    val reading = async {
        fun open(target: URI): HttpsURLConnection {
            ensureActive()
            val connection = target.toURL().openConnection() as HttpsURLConnection
            active.set(connection)
            if (!isActive) {
                connection.disconnect()
                ensureActive()
            }
            return connection
        }
        val report: (Long) -> Unit = { ensureActive(); progress(it) }
        if (apk) downloadApk(uri, out, limit, ::open, report)
        else download(open(uri), out, limit, report)
    }
    try {
        reading.await()
    } finally {
        if (!reading.isCompleted) active.get()?.disconnect()
    }
}
