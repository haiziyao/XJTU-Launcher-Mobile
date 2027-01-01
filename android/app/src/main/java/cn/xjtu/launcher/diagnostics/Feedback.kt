package cn.xjtu.launcher.diagnostics

import android.content.Context
import cn.xjtu.launcher.BuildConfig
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

// Build from a closed set of fields. No caller-provided text, exception, URL or response.
internal fun Incident.feedback() = JSONObject()
    .put("kind", "bug").put("title", "安卓端自动上报")
    .put("body", buildString {
        append("错误码 ").append(fault.id).append(" · 版本 ").append(BuildConfig.VERSION_NAME)
        route?.let { append(" · 访问模式 ").append(it.name) }
        http?.takeIf { it in 100..599 }?.let { append(" · HTTP ").append(it) }
    })
    .put("steps", "").put("contact", "").put("website", "").put("consent", true)

internal class ManualFeedback(val issue: String, val contact: String) {
    val version = "Android " + BuildConfig.VERSION_NAME
    val issueCount = issue.codePointCount(0, issue.length)
    val contactCount = contact.codePointCount(0, contact.length)
    val valid get() = issueCount in 10..1800 && contactCount <= 100
    fun payload(): JSONObject {
        require(valid)
        return JSONObject().put("kind", "bug").put("title", "安卓端问题反馈")
            .put("body", "$issue\n\n应用版本　$version").put("steps", "")
            .put("contact", contact).put("website", "").put("consent", true)
    }
}

internal fun submitFeedback(event: Incident): Boolean = sendFeedback(event.feedback())
internal fun submitManualFeedback(draft: ManualFeedback): Boolean = sendFeedback(draft.payload())

private fun sendFeedback(fields: JSONObject): Boolean {
    val endpoint = URL("https://xjtu-launcher.cn/api/feedback")
    val connection = endpoint.openConnection() as HttpsURLConnection
    return try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.useCaches = false
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        connection.setRequestProperty("User-Agent", "XJTU-Launcher/Android")
        val payload = fields.toString().toByteArray()
        connection.setFixedLengthStreamingMode(payload.size)
        connection.outputStream.use { it.write(payload) }
        connection.responseCode == 200 && connection.inputStream.bufferedReader().use {
            val buf = CharArray(2049)
            var n = 0
            while (n < buf.size) {
                val count = it.read(buf, n, buf.size - n)
                if (count < 0) break
                n += count
            }
            n < buf.size && JSONObject(String(buf, 0, n)).optBoolean("ok")
        }
    } finally { connection.disconnect() }
}

internal class FeedbackGate(
    initial: Boolean?,
    private val save: (Boolean) -> Unit,
    private val enqueue: (Incident) -> Unit,
    private val discardQueued: () -> Unit = {}
) {
    private val enabledState = MutableStateFlow(initial)
    val enabled = enabledState.asStateFlow()
    private val promptState = MutableStateFlow(false)
    val prompt = promptState.asStateFlow()
    private var pending: Incident? = null

    @Synchronized fun record(event: Incident) {
        when (enabled.value) {
            false -> return
            true -> enqueue(event)
            null -> if (pending == null) {
                pending = event
                promptState.value = true
            }
        }
    }

    @Synchronized fun requestEnable() { promptState.value = true }

    @Synchronized fun decide(allow: Boolean) {
        if (!allow) discardQueued()
        save(allow)
        enabledState.value = allow
        promptState.value = false
        val first = pending
        pending = null
        if (allow && first != null) enqueue(first)
    }
}

internal class FeedbackQueue(private val send: (Incident) -> Boolean) {
    private val attempts = ArrayDeque<Long>()
    private val retryAt = mutableMapOf<Incident, Long>()
    // A wake-up may outlive consent. Keep events in a revocable queue until the
    // worker starts delivery, never in a suspended receiver's continuation.
    private val ready = Channel<Unit>(Channel.CONFLATED)
    private val waiting = ArrayDeque<Incident>()

    @Synchronized fun enqueue(event: Incident) {
        if (waiting.size >= 8) return
        waiting.addLast(event)
        ready.trySend(Unit)
    }

    @Synchronized fun discardQueued() = waiting.clear()

    suspend fun drain(now: () -> Long) {
        for (signal in ready) {
            while (true) {
                currentCoroutineContext().ensureActive()
                val event = synchronized(this) { waiting.removeFirstOrNull() } ?: break
                deliver(event, now())
            }
        }
    }

    // Called by one worker. A failed report must never become another report.
    fun deliver(event: Incident, now: Long) {
        while (attempts.isNotEmpty() && now - attempts.first() >= 600_000L) attempts.removeFirst()
        if (attempts.size >= 3 || now < (retryAt[event] ?: 0L)) return
        attempts.addLast(now)
        val ok = runCatching { send(event) }.getOrDefault(false)
        retryAt[event] = now + if (ok) 86_400_000L else 600_000L
    }
}

internal fun installFeedback(context: Context): FeedbackGate {
    val prefs = context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE)
    val key = "feedback_consent_v1"
    val queue = FeedbackQueue(::submitFeedback)
    val gate = FeedbackGate(if (prefs.contains(key)) prefs.getBoolean(key, false) else null,
        { prefs.edit().putBoolean(key, it).apply() }, queue::enqueue, queue::discardQueued)
    Diagnostics.sink = gate::record
    CoroutineScope(Dispatchers.IO).launch {
        queue.drain { android.os.SystemClock.elapsedRealtime() }
    }
    return gate
}
