package cn.xjtu.launcher.data

import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal data class WalletHistory(
    val from: LocalDate, val to: LocalDate, val rows: List<ToolRow> = emptyList(),
    val covered: Set<LocalDate> = emptySet(), val error: String? = null,
    val asOf: Long? = null, val balanceCents: Long? = null,
    val balanceOnlyError: Boolean = false
) {
    val complete get() = from <= to && covered.size.toLong() == to.toEpochDay() - from.toEpochDay() + 1
}

internal class WalletCache(
    val disk: CoroutineDispatcher, val read: () -> JSONObject?, val write: (JSONObject) -> Unit
)

private const val KEEP_DAYS = 732
private const val FRESH_MS = 60_000L
private val expired = setOf("CredentialsRequired", "SessionExpired", "Superseded", "Unauthorized",
    "IdentityRequired", "IdentityConflict", "IdentityMissing")

// A day first read before midnight is provisional, even if it was empty. A later
// request must close it before it can be reused as complete historical data.
private class CardDay(
    val checked: LocalDate, val at: Long, val rows: List<ToolRow>, val freshUntil: Long = Long.MIN_VALUE
)

private fun decodeDays(json: JSONObject?): Map<LocalDate, CardDay> = buildMap {
    val array = json?.getJSONArray("days") ?: return@buildMap
    require(array.length() <= KEEP_DAYS)
    repeat(array.length()) { i ->
        val day = array.getJSONObject(i)
        val date = LocalDate.parse(day.getString("date"))
        val checked = LocalDate.parse(day.getString("checked"))
        val rows = walletRows(day.getJSONArray("rows"))
        require(date <= checked && date !in this && rows.all { it.transaction?.date == date })
        put(date, CardDay(checked, day.getLong("at"), rows))
    }
}

private fun encodeDays(days: Map<LocalDate, CardDay>): JSONObject {
    val array = JSONArray()
    for ((date, day) in days) {
        val rows = JSONArray()
        for (row in day.rows) {
            val item = requireNotNull(row.transaction)
            rows.put(JSONObject().put("time", item.timestamp).put("merchant", row.title)
                .put("kind", item.kind).put("income", item.income).put("cents", item.cents))
        }
        array.put(JSONObject().put("date", date.toString()).put("checked", day.checked.toString())
            .put("at", day.at).put("rows", rows))
    }
    return JSONObject().put("days", array)
}

private fun LocalDate.through(end: LocalDate): List<LocalDate> =
    (toEpochDay()..end.toEpochDay()).map { LocalDate.ofEpochDay(it) }

// A single ledger belongs to one authenticated CampusData. Network calls stay in
// the caller's context for the native session/challenge protocol. Disk access is
// ordered with profile writes and logout. No balance, credentials or raw reply
// are persisted with the ledger.
internal class WalletLedger(
    private val now: () -> Long, private val currentDay: () -> LocalDate,
    private val cache: WalletCache?, private val onExpired: () -> Unit,
    private val fetch: suspend (String, Boolean, JSONObject) -> JSONObject
) {
    private val mutex = Mutex()
    @Volatile private var invalid = false
    private var saved: Map<LocalDate, CardDay>? = null
    private var balance: Long? = null
    private var balanceDay: LocalDate? = null
    private var balanceExpiry = Long.MIN_VALUE

    fun invalidate() {
        invalid = true
        saved = null
        balance = null
    }

    private suspend fun loadDays(): Map<LocalDate, CardDay> {
        saved?.let { return it }
        val disk = cache ?: return emptyMap()
        return withContext(disk.disk) {
            runCatching { decodeDays(disk.read()) }.getOrDefault(emptyMap())
        }
    }

    private suspend fun request(kind: String, params: JSONObject = JSONObject()): JSONObject {
        val reply = try {
            fetch(kind, true, params)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            JSONObject().put("status", "error").put("code", "Unavailable")
        }
        currentCoroutineContext().ensureActive()
        if (reply.optString("status") != "ok") throw ReadFailure(reply.optString("code", "Unavailable"))
        if (invalid) throw ReadFailure("Superseded")
        return reply
    }

    private class ReadFailure(val code: String) : Exception()
    private fun JSONObject.amount(key: String): Long? = when (val v = opt(key)) {
        is Long -> v
        is Int -> v.toLong()
        else -> null
    }

    suspend fun read(
        from: LocalDate, to: LocalDate, force: Boolean, onCached: (WalletHistory) -> Unit
    ): WalletHistory = mutex.withLock {
        val today = currentDay()
        fun empty(code: String) = WalletHistory(from, to, error = code)
        if (invalid) return@withLock empty("Superseded")
        if (to > today || to.toEpochDay() - from.toEpochDay() !in 0L..365L) return@withLock empty("WalletDate")
        val selected = from.through(to)
        val days = loadDays().toMutableMap()
        if (invalid) return@withLock empty("Superseded")
        if (currentDay() != today) return@withLock empty("WalletDate")
        if (balanceDay != today) balance = null
        fun snapshot(error: String? = null, balanceOnlyError: Boolean = false): WalletHistory {
            val present = selected.asReversed().mapNotNull { date -> days[date]?.let { date to it } }
            val covered = present.filter { (d, day) -> day.checked > d || d == today }.mapTo(linkedSetOf()) { it.first }
            return WalletHistory(from, to, present.flatMap { it.second.rows }, covered, error,
                present.maxOfOrNull { it.second.at }, balance, balanceOnlyError)
        }
        if (selected.any { it in days } || balance != null) onCached(snapshot())
        if (invalid) return@withLock empty("Superseded")
        val start = now()
        val needed = selected.filter { date ->
            val old = days[date]
            old == null || (old.checked == date && date < today) ||
                (date >= today.minusDays(1) && (force || old.checked != today || start >= old.freshUntil))
        }
        // A full set of cached days can also survive a failed refresh. Only
        // the request that failed can tell us whether the ledger is current.
        var balanceFailure: String? = null
        var failure: String? = null
        var changed = false
        fun acceptBalance(amount: Long?) {
            balance = amount
            balanceDay = today
            balanceExpiry = now() + FRESH_MS
            if (amount == null) balanceFailure = "PartialWallet"
        }
        suspend fun replace(first: LocalDate, last: LocalDate, items: JSONArray, at: Long) {
            // Login Core returns an array only after validating every page and
            // total. Replace whole dates, including empty ones. Equal transactions
            // are independent rows, never keys for deduplication.
            val grouped = withContext(Dispatchers.Default) {
                walletRows(items).groupBy { row ->
                    requireNotNull(row.transaction?.date).also { require(it in first..last) }
                }
            }
            if (invalid) throw ReadFailure("Superseded")
            if (currentDay() != today) throw ReadFailure("WalletDate")
            val expiry = now() + FRESH_MS
            for (date in first.through(last)) {
                days[date] = CardDay(today, at, grouped[date].orEmpty(), expiry)
            }
            changed = true
        }
        try {
            if (from == today.withDayOfMonth(1) && to == today && selected.none { it in days }) {
                // The first visit can share one card authorization for balance and the entire month.
                val data = request("wallet").getJSONObject("data")
                val at = data.optLong("asOfMs", System.currentTimeMillis())
                if (data.has("asOfMs") && at.campusTime().toLocalDate() != today) throw ReadFailure("WalletDate")
                acceptBalance(data.amount("balance"))
                val items = data.optJSONArray("transactions") ?: throw ReadFailure("PartialWallet")
                replace(from, to, items, at)
            } else {
                if (force || balance == null || start >= balanceExpiry) {
                    try {
                        acceptBalance(request("balance").optJSONObject("data")?.amount("cents"))
                    } catch (e: ReadFailure) {
                        if (e.code in expired || e.code == "MfaRequired") throw e
                        balance = null
                        balanceFailure = e.code
                    }
                }
                // Newest gaps first. Bounded intervals keep the 100-page limit
                // independent of the user's selected history length.
                var end = needed.lastIndex
                while (end >= 0) {
                    var begin = end
                    while (begin > 0 && end - begin < 30 && needed[begin-1].plusDays(1) == needed[begin]) begin--
                    val first = needed[begin]
                    val last = needed[end]
                    val at = System.currentTimeMillis()
                    val reply = request("transactions", JSONObject()
                        .put("from", first.toString()).put("to", last.toString()))
                    replace(first, last, reply.getJSONArray("data"), at)
                    end = begin - 1
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: ReadFailure) {
            if (e.code in expired) {
                if (!invalid) onExpired()
                return@withLock empty(e.code)
            }
            failure = e.code
        } catch (_: Exception) {
            failure = "Parse"
        }
        if (invalid) return@withLock empty("Superseded")
        if (currentDay() != today || failure == "WalletDate") return@withLock empty("WalletDate")
        if (days.size > KEEP_DAYS) {
            days.keys.filter { it !in from..to }.sorted().take(days.size - KEEP_DAYS).forEach { days.remove(it) }
        }
        saved = days
        if (changed && cache != null) withContext(cache.disk) {
            if (!invalid) runCatching { cache.write(encodeDays(days)) }
        }
        when {
            invalid -> empty("Superseded")
            currentDay() != today -> empty("WalletDate")
            else -> snapshot(failure ?: balanceFailure, balanceOnlyError = failure == null && balanceFailure != null)
        }
    }
}
