package cn.xjtu.launcher.feature.community

import android.os.SystemClock
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import org.json.JSONObject

internal val channels = setOf("lobby", "netlab", "life")
internal data class FeedItem(
    val id: String, val title: String, val author: String, val preview: String, val time: String
)
internal class FeedSection(private val site: String) {
    var items by mutableStateOf(emptyList<FeedItem>())
        private set
    var busy by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    private var fetched: Long? = null

    suspend fun update(session: Long, force: Boolean) {
        if (busy || !force && fetched?.let { SystemClock.elapsedRealtime() - it < 15000 } == true) return
        busy = true
        try {
            val result = withContext(Dispatchers.IO) {
                siteRequest(JSONObject().put("op", "communityFeed").put("site", site)
                    .put("session", session).put("refresh", force))
            }
            val data = result?.takeIf { it.optString("status") == "ok" }?.optJSONArray("items")
            if (data == null) {
                failed = true
                return
            }
            val chat = site == "chat"
            var partial = false
            val rows = buildList {
                for (i in 0 until data.length()) {
                    val row = data.optJSONObject(i) ?: continue
                    val id = row.optString("id")
                    if (if (chat) id !in channels else !articleId.matches(id)) continue
                    val title = row.optString("title").trim()
                    if (title.isBlank()) continue
                    val available = row.optBoolean("available", true)
                    if (!available) partial = true
                    val text = row.optString("text").ifBlank {
                        if (!available) "暂时无法读取" else if (chat) "暂无消息" else ""
                    }
                    val author = listOf(row.optString("kind"), row.optString("author"))
                        .filter { it.isNotBlank() }.joinToString("  ·  ")
                    add(FeedItem(id, title, author, text, row.optString("time")))
                }
            }
            failed = result.optBoolean("stale") || partial
            if (rows.isNotEmpty() || !failed) items = rows.take(if (chat) 3 else 2)
            fetched = SystemClock.elapsedRealtime()
        } finally {
            busy = false
        }
    }
}

internal class CommunityFeed(val session: Long) {
    val chat = FeedSection("chat")
    val life = FeedSection("openlife")
    suspend fun refresh(force: Boolean = false) = coroutineScope {
        launch { chat.update(session, force) }
        launch { life.update(session, force) }
        Unit
    }
}
