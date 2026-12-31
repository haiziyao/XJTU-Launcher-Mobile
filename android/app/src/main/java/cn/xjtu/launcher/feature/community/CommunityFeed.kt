package cn.xjtu.launcher.feature.community

import android.os.SystemClock
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import org.json.JSONObject

internal val channels = setOf("lobby", "netlab", "life")
internal data class FeedItem(
    val id: String, val title: String, val author: String, val preview: String, val time: String,
    val readable: Boolean = true
)

// Session-local measurements only. JNI can serve its own cache and does not disclose
// which route or upstream request failed, so these are bridge calls, not HTTP counts.
internal enum class FeedIssue { Session, Verification, Request, Bridge, Response, Unavailable, Stale, Partial }
internal enum class FeedStage(val key: String) {
    Directory("directory"), Transport("transport"), Timeout("timeout"), Http("http"),
    Body("body"), Format("format"), Access("access")
}
internal enum class FeedSource { Cache, Shared, Bridge }
internal enum class FeedEntry { Preload, Open, Return, Refresh }

internal data class FeedRead(
    val issue: FeedIssue? = null, val missing: Int = 0, val retained: Int = 0,
    val calls: Int = 0, val failures: Int = 0, val bridgeMs: Long = 0,
    val stage: FeedStage? = null, val http: Int? = null, val alternate: Boolean = false
)

internal class FeedTiming(val entry: FeedEntry, private val start: Long, private val now: () -> Long) {
    var read by mutableStateOf<FeedRead?>(null)
        private set
    var source: FeedSource? = null
        private set
    var completedMs: Long? = null
        private set
    var firstReadableDrawMs: Long? = null
        private set
    var settledDrawMs: Long? = null
        private set

    fun complete(via: FeedSource, result: FeedRead) {
        source = via
        completedMs = now() - start
        read = result
    }

    // A draw callback records only deltas, never mutating observable Compose state.
    fun drawn(readable: Boolean, settled: Boolean) {
        if (readable && firstReadableDrawMs == null) firstReadableDrawMs = now() - start
        if (settled && completedMs != null && settledDrawMs == null) settledDrawMs = now() - start
    }
}

internal fun readFeedSummary(input: JSONObject, request: (JSONObject) -> JSONObject?): JSONObject? {
    val reply = request(input) ?: return null
    if (reply.optString("status") != "challenge") return reply
    // A summary has no interaction channel. Release just this prompt on the
    // same IO thread, even when the calling tab has already been dismissed.
    reply.optLong("id").takeIf { it > 0 }?.let { id ->
        request(JSONObject().put("op", "cancel").put("id", id))
    }
    return JSONObject().put("status", "error").put("code", "MfaRequired")
}

private suspend fun readFeed(input: JSONObject) = withContext(Dispatchers.IO) {
    readFeedSummary(input, ::siteRequest)
}

internal class FeedSection(
    private val site: String,
    private val session: Long,
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val read: suspend (JSONObject) -> JSONObject? = ::readFeed
) {
    var items by mutableStateOf(emptyList<FeedItem>())
        private set
    var busy by mutableStateOf(false)
        private set
    var lastRead by mutableStateOf(FeedRead())
        private set
    var timing by mutableStateOf<FeedTiming?>(null)
        private set
    val failed get() = lastRead.issue != null
    private var reportedCall = 0
    private val gate = Mutex()
    private var nextReadAt = 0L

    // Recomposition and re-entry during cooldown must not report the same failure again.
    fun claimFailure(): Boolean {
        if (!failed || lastRead.issue == FeedIssue.Session || lastRead.issue == FeedIssue.Verification ||
            lastRead.calls == reportedCall) return false
        reportedCall = lastRead.calls
        return true
    }

    suspend fun update(
        force: Boolean, entry: FeedEntry = if (force) FeedEntry.Refresh else FeedEntry.Open,
        start: Long = now()
    ) {
        val visit = if (entry == FeedEntry.Preload) null else FeedTiming(entry, start, now).also { timing = it }
        // Re-entering the tab can race cancellation of the previous screen's JNI call.
        // Wait for its result, or take over if it was cancelled before publishing.
        val joining = !gate.tryLock()
        if (joining) gate.lock()
        try {
            if ((!force || joining) && now() < nextReadAt) {
                visit?.complete(if (joining) FeedSource.Shared else FeedSource.Cache, lastRead)
                return
            }
            busy = true
            val started = now()
            val result = read(JSONObject().put("op", "communityFeed").put("site", site)
                .put("session", session).put("refresh", force))
            val duration = now() - started
            val stage = FeedStage.entries.firstOrNull { it.key == result?.optString("feedStage") }
            val outcome = applyResult(result, stage).copy(
                stage = stage,
                http = result?.optInt("feedHttp")?.takeIf { stage == FeedStage.Http && it in 400..599 },
                alternate = site == "openlife" && result?.optBoolean("alternate") == true && items.isNotEmpty()
            )
            lastRead = outcome.copy(calls = lastRead.calls + 1, bridgeMs = duration,
                failures = lastRead.failures + if (outcome.issue == null) 0 else 1)
            // Match the core's recovery window for incomplete reads, without polling.
            nextReadAt = now() + if (failed || outcome.alternate) 3_000L else 15_000L
            visit?.complete(FeedSource.Bridge, lastRead)
        } finally {
            busy = false
            gate.unlock()
        }
    }

    private fun applyResult(result: JSONObject?, stage: FeedStage?): FeedRead {
        val data = result?.takeIf { it.optString("status") == "ok" }?.optJSONArray("items")
        if (data == null) {
            val issue = when (result?.optString("code")) {
                null -> FeedIssue.Bridge
                "Superseded", "SessionExpired", "CredentialsRequired" -> FeedIssue.Session
                "MfaRequired", "CaptchaRequired", "IdentityRequired" -> FeedIssue.Verification
                "Rejected" -> FeedIssue.Request
                "Unavailable", "Network", "Http" -> FeedIssue.Unavailable
                else -> FeedIssue.Response
            }
            // Rust returns status=ok, stale=true when reuse is safe. An explicit
            // failure without items must not revive a purged feed from this layer.
            if (result != null) items = emptyList()
            return FeedRead(issue, retained = items.count { it.readable })
        }
        val chat = site == "chat"
        var missing = 0
        var retained = 0
        val rows = buildList {
            for (i in 0 until data.length()) {
                val row = data.optJSONObject(i) ?: continue
                val id = row.optString("id")
                if (if (chat) id !in channels else !articleId.matches(id)) continue
                val title = row.optString("title").trim()
                if (title.isBlank()) continue
                val restricted = row.optBoolean("restricted")
                if (restricted || !row.optBoolean("available", true)) {
                    missing++
                    val previous = if (restricted || stage == FeedStage.Access) null
                        else items.firstOrNull { it.id == id && it.readable }
                    if (previous != null) retained++
                    add(previous ?: FeedItem(id, title, "", "暂时无法读取", "", readable = false))
                    continue
                }
                val text = row.optString("text").ifBlank { if (chat) "暂无消息" else "" }
                val author = listOf(row.optString("kind"), row.optString("author"))
                    .filter { it.isNotBlank() }.joinToString("  ·  ")
                add(FeedItem(id, title, author, text, row.optString("time")))
            }
        }
        val issue = when {
            result.optBoolean("stale") -> FeedIssue.Stale
            rows.isEmpty() && data.length() > 0 -> FeedIssue.Response
            missing > 0 && missing == rows.size -> FeedIssue.Unavailable
            missing > 0 -> FeedIssue.Partial
            else -> null
        }
        if (rows.isNotEmpty() || issue != FeedIssue.Stale || stage == FeedStage.Access) {
            items = rows.take(if (chat) 3 else 2)
        }
        if (issue == FeedIssue.Stale || rows.isEmpty()) retained = items.count { it.readable }
        return FeedRead(issue, missing, retained)
    }
}

internal class CommunityFeed(
    val session: Long, private val now: () -> Long = SystemClock::elapsedRealtime,
    read: suspend (JSONObject) -> JSONObject? = ::readFeed
) {
    val chat = FeedSection("chat", session, now, read)
    val life = FeedSection("openlife", session, now, read)
    suspend fun refresh(
        force: Boolean = false, entry: FeedEntry = if (force) FeedEntry.Refresh else FeedEntry.Preload
    ) = coroutineScope {
        val start = now()
        launch { chat.update(force, entry, start) }
        launch { life.update(force, entry, start) }
        Unit
    }
}
