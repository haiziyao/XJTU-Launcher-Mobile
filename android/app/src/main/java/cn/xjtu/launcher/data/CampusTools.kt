package cn.xjtu.launcher.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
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
internal data class Choice(val id: String, val name: String, val campus: String? = null)
internal data class Balance(val amount: String, val today: String, val month: String, val asOf: Long, val history: Boolean) {
    val warning get() = when {
        !history -> "本月流水暂不可用，已保留其他可用数据。"
        amount == "暂不可用" -> "余额暂不可用，流水仍可查看。"
        today == "暂不可用" && month == "暂不可用" -> "支出汇总暂不可用。"
        today == "暂不可用" -> "暂时无法获取今日支出。"
        else -> "暂时无法获取本月支出。"
    }
}
internal data class LedgerItem(
    val date: LocalDate?, val clock: String, val kind: String, val income: Boolean, val unknown: Boolean,
    val cents: Long, val timestamp: String
) {
    val time get() = if (date == null) timestamp else clock.take(5)
}
internal data class ToolRow(val title: String, val detail: String = "", val value: String = "", val url: String? = null,
    val transaction: LedgerItem? = null)
internal data class RoomResult(val name: String, val building: String, val category: String, val capacity: String)
internal data class ToolPage(
    val summary: String = "", val note: String = "", val rows: List<ToolRow> = emptyList(),
    val choices: List<Choice> = emptyList(), val buildings: List<Choice> = emptyList(),
    val error: String? = null, val wallet: Balance? = null, val rooms: List<RoomResult> = emptyList(),
    val notice: NoticeBody? = null, val nextPage: Int? = null
)

private fun money(cents: Long) = BigDecimal.valueOf(cents, 2).let {
    (if (it.signum() < 0) "−¥" else "¥") + it.abs().toPlainString()
}

private fun JSONArray.choices() = List(length()) {
    val row = getJSONObject(it)
    Choice(row.getString("id"), row.getString("name"), if (row.isNull("campus")) null else row.getString("campus"))
}

internal fun walletRows(history: JSONArray): List<ToolRow> {
    // School timestamps normally have no offset. Parse each local date once per
    // batch and avoid throwing a DateTimeParseException for every transaction.
    val dates = mutableMapOf<String, LocalDate>()
    return List(history.length()) { i ->
        val item = history.getJSONObject(i)
        val type = item.getString("kind").also { require(it.isNotBlank()) }
        val raw = item.getString("time").trim()
        val day = raw.take(10).replace('/', '-')
        val local = raw.drop(10).trim().removePrefix("T")
        val date: LocalDate?
        val clock: String
        if (local.endsWith("Z", ignoreCase = true) || '+' in local || '-' in local) {
            val stamp = runCatching {
                java.time.OffsetDateTime.parse(day + "T" + local).atZoneSameInstant(campusZone)
            }.getOrNull()
            date = stamp?.toLocalDate()
            clock = stamp?.toLocalTime()?.toString().orEmpty()
        } else {
            date = runCatching { dates.getOrPut(day) { LocalDate.parse(day) } }.getOrNull()
            clock = local
        }
        val cents = when (val amount = item.get("cents")) {
            is Long -> amount
            is Int -> amount.toLong()
            else -> error("Invalid transaction amount")
        }
        val credit = item.optBoolean("income") && cents > 0
        val merchant = if (item.isNull("merchant")) "" else item.getString("merchant")
        ToolRow(merchant.ifBlank { type }, "$raw · $type", (if (credit) "+" else "") + money(cents),
            transaction = LedgerItem(date, clock, type, credit, cents > 0 && !credit, cents, raw))
    }.sortedWith(compareByDescending<ToolRow> { it.transaction?.date }.thenByDescending { it.transaction?.clock }
        .thenByDescending { it.detail })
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
            val rows = history?.let(::walletRows).orEmpty()
            ToolPage(amount("balance"), "今日支出 ${amount("today")}　 本月支出 ${amount("spent")}", rows,
                wallet = Balance(amount("balance"), amount("today"), amount("spent"),
                    data.optLong("asOfMs", System.currentTimeMillis()), history != null),
                error = if (history == null || data.isNull("balance") || data.isNull("spent") || data.isNull("today")) "PartialWallet" else null)
        }
        "rooms" -> {
            val items = reply.getJSONArray("data")
            val rooms = List(items.length()) {
                val item = items.getJSONObject(it)
                fun field(key: String) = if (item.isNull(key)) "" else item.optString(key)
                RoomResult(field("name").also { require(it.isNotBlank()) }, field("building"),
                    field("category"), field("capacity"))
            }
            val rows = rooms.map { room ->
                ToolRow(room.name, listOf(room.building, room.category).filter(String::isNotBlank)
                    .joinToString(" · "), if (room.capacity.isBlank()) "" else "${room.capacity} 座")
            }
            ToolPage("${rows.size} 间", "仅按排课判断，请以现场使用情况为准", rows, rooms = rooms)
        }
        "seats" -> {
            val seats = reply.getJSONArray("data")
            ToolPage("${seats.length()} 个空座", "当前分区实时查询，不代表可预约座位",
                List(seats.length()) { ToolRow(seats.getString(it)) }.sortedBy { it.title })
        }
        "notices" -> {
            val data = reply.optJSONObject("data")
            if (data != null) {
                val items = data.optJSONArray("items")
                if (items != null) {
                    return ToolPage(
                        rows = noticeRows(items),
                        nextPage = data.optInt("nextPage", 0).takeIf { it > 0 }
                    )
                }
                return ToolPage(notice = NoticeBody.read(data))
            }
            ToolPage(rows = noticeRows(reply.getJSONArray("data")))
        }
        else -> error("Unknown campus service")
    }
}

private fun noticeRows(items: JSONArray): List<ToolRow> = List(items.length()) {
    val row = items.getJSONObject(it)
    val detail = listOf("date", "category").mapNotNull { key ->
        row.optString(key).trim().takeIf { value -> value.isNotEmpty() && value != "null" }
    }.joinToString(" · ")
    ToolRow(row.getString("title"), detail = detail, url = row.getString("url"))
}

// The owning CampusData is replaced on login. Keep only a bounded number of
// recent selections. Only the wallet ledger has an encrypted profile cache.
internal class CampusTools(
    private val now: () -> Long,
    private val onExpired: () -> Unit,
    private val currentDay: () -> LocalDate = ::campusToday,
    walletCache: WalletCache? = null,
    private val parser: CoroutineDispatcher = Dispatchers.Default,
    private val fetch: suspend (String, Boolean, JSONObject) -> JSONObject
) {
    private val ledger = WalletLedger(now, currentDay, walletCache, { clear(); onExpired() }, fetch)

    suspend fun walletHistory(
        from: LocalDate, to: LocalDate, force: Boolean = false, onCached: (WalletHistory) -> Unit = {}
    ): WalletHistory = ledger.read(from, to, force, onCached)

    suspend fun selection(params: JSONObject): JSONObject {
        val action = params.getString("action")
        require(action in selectionActions)
        return fetch("selection", action == "terms", params)
    }

    suspend fun teachingTerm(): String? {
        val reply = fetch("term", false, JSONObject())
        if (reply.optString("status") != "ok") return null
        return (reply.opt("data") as? String)?.trim()?.takeIf { it.matches(Regex("[0-9]{4}-[0-9]{4}-[0-9]{1,2}")) }
    }

    private val transientLibraryErrors = setOf("LibraryLogin", "LibraryBusy", "Unavailable", "Parse")

    private fun superseded() = JSONObject().put("status", "error").put("code", "Superseded")

    private suspend fun libraryRead(
        kind: String, interactive: Boolean, params: JSONObject, current: () -> Boolean
    ): JSONObject {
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
        return if (current()) once() else superseded()
    }

    // Keep the two reads together so an older retry cannot replace a newer draft.
    private val bookingLock = Mutex()
    private val operationLock = Mutex()
    suspend fun booking(params: JSONObject, arrivedForCheckin: Boolean = false): JSONObject {
        val ticket = generation
        val read = params.optString("action") in listOf("snapshot", "current")
        // A refresh can finish first, but never queue two user actions.
        if (!read && !operationLock.tryLock()) return JSONObject().put("status", "error").put("code", "LibraryBusy")
        return try {
            bookingLock.withLock {
                val reply = handleBooking(params, read, ticket)
                if (arrivedForCheckin && params.optString("action") == "confirm" && params.optBoolean("confirmed")) {
                    checkInAfterBooking(reply) { handleBooking(it, false, ticket) }
                } else reply
            }
        } finally {
            if (!read) operationLock.unlock()
        }
    }

    private suspend fun handleBooking(params: JSONObject, read: Boolean, ticket: Long): JSONObject {
        // A queued confirmation or automatic check-in belongs to the original session.
        if (ticket != generation) return superseded()
        val action = params.optString("action")
        val confirming = action == "confirm"
        return try {
            if (read) return libraryRead("libraryBooking", true, params) { ticket == generation }
            val reply = fetch("libraryBooking", !confirming, params)
            if (action == "prepare" && reply.optString("code") == "LibraryUnknown") {
                delay(600)
                if (ticket == generation) fetch("libraryBooking", true, params) else superseded()
            } else reply
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            JSONObject().put("status", "error").put("code", if (confirming) "LibraryUnknown" else "Unavailable")
        } finally {
            if (confirming && ticket == generation) {
                seatGeneration++
                cache.keys.removeAll { it.kind == "seats" }
            }
        }
    }

    private data class Entry(val page: ToolPage, val expires: Long, val date: LocalDate)
    private val cache = linkedMapOf<ToolQuery, Entry>()
    private val locks = listOf("wallet", "roomOptions", "rooms", "areas", "seats", "notices").associateWith { Mutex() }
    var roomLocation: Pair<String, String>? = null
    var version by mutableIntStateOf(0)
        private set
    private var generation = 0L
    private var seatGeneration = 0L
    fun clear() {
        generation++
        ledger.invalidate()
        cache.clear()
        roomLocation = null
        version++
    }
    fun cached(query: ToolQuery): ToolPage? {
        version
        return cache[query]?.takeIf { it.date == currentDay() }?.page
    }

    suspend fun load(query: ToolQuery, force: Boolean, interactive: Boolean = true): ToolPage {
        val ticket = generation
        val seats = seatGeneration
        return locks.getValue(query.kind).withLock {
            fun current() = ticket == generation && (query.kind != "seats" || seats == seatGeneration)
            if (!current()) return@withLock ToolPage(error = "Superseded")
            loadLocked(query, force, interactive, ::current)
        }
    }

    private suspend fun loadLocked(
        query: ToolQuery, force: Boolean, interactive: Boolean, current: () -> Boolean
    ): ToolPage {
        val old = cached(query)
        if (!force && old != null && now() < cache.getValue(query).expires) return old
        val page = try {
            val params = JSONObject(query.filters)
            query.filters["start"]?.let { params.put("start", it.toInt()) }
            suspend fun read(): ToolPage {
                val response = when (query.kind) {
                    "areas", "seats" -> libraryRead(query.kind, interactive, params, current)
                    else -> fetch(query.kind, interactive, params)
                }
                return withContext(parser) { toolPage(query.kind, response) }
            }
            // The ledger interval is fixed when the request starts. It may end after midnight.
            fun ToolPage.wrongDay() = wallet != null && wallet.asOf.campusTime().toLocalDate() != currentDay()
            val first = read()
            if (current() && query.kind == "wallet" && first.wrongDay()) {
                read().takeUnless { it.wrongDay() } ?: ToolPage(error = "WalletDate")
            } else first
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ToolPage(error = "Parse")
        }
        // A different request may have cleared the cache during the fetch or parsing.
        if (!current()) return when (page.error) {
            "SessionExpired", "CredentialsRequired", "IdentityConflict" -> page
            else -> ToolPage(error = "Superseded")
        }
        when (page.error) {
            null -> {
                val ttl = when (query.kind) {
                    "seats" -> 30_000L
                    "wallet", "rooms" -> 60_000L
                    else -> 300_000L
                }
                cache.remove(query)
                cache[query] = Entry(page, now() + ttl, page.wallet?.asOf?.campusTime()?.toLocalDate() ?: currentDay())
                if (cache.size > 20) cache.remove(cache.keys.first())
                version++
            }
            "SessionExpired", "Superseded", "CredentialsRequired" -> { clear(); onExpired() }
            "PartialWallet", "WalletDate" -> { cache.remove(query); version++ }
            else -> if (old != null && cached(query) != null) {
                cache.remove(query)
                version++
                return old.copy(error = "Stale")
            }
        }
        return page
    }
}
