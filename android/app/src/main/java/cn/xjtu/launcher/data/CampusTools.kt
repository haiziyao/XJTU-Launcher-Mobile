package cn.xjtu.launcher.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.time.LocalDate

internal data class ToolQuery(val kind: String, val filters: Map<String, String> = emptyMap())
internal data class Choice(val id: String, val name: String)
internal data class ToolRow(val title: String, val detail: String = "", val value: String = "", val url: String? = null)
internal data class ToolPage(
    val summary: String = "", val note: String = "", val rows: List<ToolRow> = emptyList(),
    val choices: List<Choice> = emptyList(), val buildings: List<Choice> = emptyList(),
    val error: String? = null
)

private fun money(cents: Long) = BigDecimal.valueOf(cents, 2).let {
    (if (it.signum() < 0) "−¥" else "¥") + it.abs().toPlainString()
}

private fun JSONArray.choices() = List(length()) {
    val row = getJSONObject(it)
    Choice(row.getString("id"), row.getString("name"))
}

internal fun toolPage(kind: String, reply: JSONObject): ToolPage {
    if (reply.optString("status") != "ok") return ToolPage(error = reply.optString("code", "Unavailable"))
    return when (kind) {
        "roomOptions" -> reply.getJSONObject("data").let {
            ToolPage(choices = it.getJSONArray("campuses").choices(), buildings = it.getJSONArray("buildings").choices())
        }
        "areas" -> ToolPage(choices = reply.getJSONArray("data").choices())
        "wallet" -> {
            val data = reply.getJSONObject("data")
            fun amount(key: String) = if (data.isNull(key)) "暂不可用" else money(data.getLong(key))
            val history = data.optJSONArray("transactions")
            val rows = List(history?.length() ?: 0) {
                val item = requireNotNull(history).getJSONObject(it)
                val type = item.getString("kind")
                val merchant = if (item.isNull("merchant")) "" else item.getString("merchant")
                ToolRow(merchant.ifBlank { type }, item.getString("time") + " · " + type, money(item.getLong("cents")))
            }.sortedByDescending { it.detail }
            ToolPage(amount("balance"), "今日支出 ${amount("today")}　 本月支出 ${amount("spent")}", rows,
                error = if (history == null || data.isNull("balance") || data.isNull("spent") || data.isNull("today")) "PartialWallet" else null)
        }
        "rooms" -> {
            val items = reply.getJSONArray("data")
            val rows = List(items.length()) {
                val item = items.getJSONObject(it)
                val capacity = item.optString("capacity")
                ToolRow(item.getString("name"), listOf(item.optString("building"), item.optString("category"))
                    .filter(String::isNotBlank).joinToString(" · "), if (capacity.isBlank()) "" else "$capacity 座")
            }
            ToolPage("${rows.size} 间", "仅按排课判断，请以现场使用情况为准", rows)
        }
        "seats" -> {
            val seats = reply.getJSONArray("data")
            ToolPage("${seats.length()} 个空座", "当前分区实时查询，不代表可预约座位",
                List(seats.length()) { ToolRow(seats.getString(it)) }.sortedBy { it.title })
        }
        "notices" -> {
            val items = reply.getJSONArray("data")
            ToolPage(rows = List(items.length()) {
                val row = items.getJSONObject(it)
                ToolRow(row.getString("title"), url = row.getString("url"))
            })
        }
        else -> error("Unknown campus service")
    }
}

// The owning CampusData is replaced on login. Keep only a bounded number of
// recent selections, never store transactions or library data on disk.
internal class CampusTools(
    private val now: () -> Long,
    private val onExpired: () -> Unit,
    private val fetch: suspend (String, Boolean, JSONObject) -> JSONObject
) {
    private val transientLibraryErrors = setOf("LibraryLogin", "LibraryBusy", "Unavailable", "Parse")

    private suspend fun libraryRead(kind: String, interactive: Boolean, params: JSONObject): JSONObject {
        suspend fun once() = try {
            fetch(kind, interactive, params)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            JSONObject().put("status", "error").put("code", "Unavailable")
        }
        val first = once()
        val code = first.optString("code")
        if (code !in transientLibraryErrors && !(params.optString("action") == "current" && code == "LibraryUnknown")) {
            return first
        }
        delay(600)
        return once()
    }

    // Keep the two reads together so an older retry cannot replace a newer draft.
    private val bookingLock = Mutex()
    private val operationLock = Mutex()
    suspend fun booking(params: JSONObject, arrivedForCheckin: Boolean = false): JSONObject {
        val read = params.optString("action") in listOf("snapshot", "current")
        // A refresh can finish first, but never queue two user actions.
        if (!read && !operationLock.tryLock()) return JSONObject().put("status", "error").put("code", "LibraryBusy")
        return try {
            bookingLock.withLock {
                val reply = handleBooking(params, read)
                if (arrivedForCheckin && params.optString("action") == "confirm" && params.optBoolean("confirmed")) {
                    checkInAfterBooking(reply) { handleBooking(it, false) }
                } else reply
            }
        } finally {
            if (!read) operationLock.unlock()
        }
    }

    private suspend fun handleBooking(params: JSONObject, read: Boolean): JSONObject {
        val action = params.optString("action")
        val confirming = action == "confirm"
        return try {
            if (read) return libraryRead("libraryBooking", true, params)
            val reply = fetch("libraryBooking", !confirming, params)
            if (action == "prepare" && reply.optString("code") == "LibraryUnknown") {
                delay(600)
                fetch("libraryBooking", true, params)
            } else reply
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            JSONObject().put("status", "error").put("code", if (confirming) "LibraryUnknown" else "Unavailable")
        } finally {
            if (confirming) cache.keys.removeAll { it.kind == "seats" }
        }
    }

    private data class Entry(val page: ToolPage, val expires: Long, val date: LocalDate)
    private val cache = linkedMapOf<ToolQuery, Entry>()
    private val locks = listOf("wallet", "roomOptions", "rooms", "areas", "seats", "notices").associateWith { Mutex() }
    var roomLocation: Pair<String, String>? = null
    fun clear() {
        cache.clear()
        roomLocation = null
    }
    fun cached(query: ToolQuery) = cache[query]?.takeIf { it.date == campusToday() }?.page

    suspend fun load(query: ToolQuery, force: Boolean, interactive: Boolean = true): ToolPage = locks.getValue(query.kind).withLock {
        val old = cached(query)
        if (!force && old != null && now() < cache.getValue(query).expires) return@withLock old
        val page = try {
            val params = JSONObject(query.filters)
            query.filters["start"]?.let { params.put("start", it.toInt()) }
            val response = when (query.kind) {
                "areas", "seats" -> libraryRead(query.kind, interactive, params)
                else -> fetch(query.kind, interactive, params)
            }
            withContext(Dispatchers.Default) { toolPage(query.kind, response) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ToolPage(error = "Parse")
        }
        when (page.error) {
            null -> {
                val ttl = when (query.kind) {
                    "seats" -> 30_000L
                    "wallet", "rooms" -> 60_000L
                    else -> 300_000L
                }
                cache.remove(query)
                cache[query] = Entry(page, now() + ttl, campusToday())
                if (cache.size > 20) cache.remove(cache.keys.first())
            }
            "SessionExpired", "Superseded", "CredentialsRequired" -> { clear(); onExpired() }
            "PartialWallet" -> cache.remove(query)
            else -> if (old != null) {
                cache.remove(query)
                return@withLock old.copy(error = "Stale")
            }
        }
        page
    }
}
