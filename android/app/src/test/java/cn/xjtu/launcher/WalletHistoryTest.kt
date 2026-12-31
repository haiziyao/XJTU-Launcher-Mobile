package cn.xjtu.launcher

import cn.xjtu.launcher.data.*
import java.io.File
import java.time.LocalDate
import javax.crypto.KeyGenerator
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WalletHistoryTest {
    @get:Rule val temp = TemporaryFolder()
    private var today = LocalDate.of(2027, 1, 12)
    private val first = today.withDayOfMonth(1)
    private val login = LocalLogin("test-student", "synthetic", "auto", false)
    private var tick = 0L
    private val ranges = mutableListOf<Pair<LocalDate, LocalDate>>()
    private var balances = 0
    private var months = 0
    private var source: (LocalDate, LocalDate) -> JSONObject = { _, _ -> ok(JSONArray()) }

    private fun ok(data: Any) = JSONObject().put("status", "ok").put("data", data)
    private fun failure(code: String) = JSONObject().put("status", "error").put("code", code)
    private fun item(day: LocalDate, cents: Long = -720) = JSONObject()
        .put("time", "$day 12:20:21").put("merchant", "synthetic-canteen")
        .put("kind", if (cents > 0) "退款" else "消费").put("income", cents > 0).put("cents", cents)

    private fun tools(cache: WalletCache? = null) = CampusTools({ tick }, {}, { today }, cache) { kind, interactive, p ->
        assertTrue(interactive)
        when (kind) {
            "balance" -> {
                balances++
                ok(JSONObject().put("cents", 7012))
            }
            "wallet" -> {
                months++
                val data = source(today.withDayOfMonth(1), today)
                if (data.optString("status") != "ok") data else ok(
                    JSONObject().put("balance", 7012).put("transactions", data.getJSONArray("data"))
                        .put("asOfMs", today.atStartOfDay(campusZone).toInstant().toEpochMilli())
                )
            }
            "transactions" -> {
                val start = LocalDate.parse(p.getString("from"))
                val end = LocalDate.parse(p.getString("to"))
                ranges.add(start to end)
                source(start, end)
            }
            else -> error("Unexpected operation")
        }
    }

    @Test fun firstVisitSharesAuthorizationAndReloadReplacesOnlyRecentDates() = runBlocking {
        source = { _, _ -> ok(JSONArray().put(item(first)).put(item(today)).put(item(today))) }
        val tools = tools()
        val initial = tools.walletHistory(first, today)
        assertTrue(initial.complete)
        assertEquals(3, initial.rows.size)
        assertEquals(7012L, initial.balanceCents)
        assertEquals(1, months)
        assertEquals(0, balances)
        assertEquals(2, tools.walletHistory(today, today).rows.size)
        assertTrue(ranges.isEmpty())
        source = { _, _ -> ok(JSONArray().put(item(today, 720)).put(item(today)).put(item(today))) }
        tick += 61_000L
        val result = tools.walletHistory(first, today) {
            assertEquals(initial.rows, it.rows)
            assertTrue(ranges.isEmpty())
        }
        assertEquals(listOf(today.minusDays(1) to today), ranges)
        assertEquals(4, result.rows.size)
        assertEquals(1, result.rows.count { it.transaction!!.income })
        assertEquals(3, result.rows.count { it.transaction!!.cents == -720L })
        source = { _, _ -> ok(JSONArray()) }
        val refreshed = tools.walletHistory(first, today, true)
        assertEquals(first, refreshed.rows.single().transaction!!.date)
        assertTrue(refreshed.complete)
        assertEquals(1, months)
    }

    @Test fun emptyDaysAreCoveredAndOnlyHolesAreRequested() = runBlocking {
        val tools = tools()
        tools.walletHistory(first.plusDays(2), first.plusDays(3))
        tools.walletHistory(first.plusDays(6), first.plusDays(7))
        ranges.clear()
        val result = tools.walletHistory(first, first.plusDays(8))
        assertEquals(listOf(first.plusDays(8) to first.plusDays(8), first.plusDays(4) to first.plusDays(5),
            first to first.plusDays(1)), ranges)
        assertTrue(result.complete)
        assertTrue(result.rows.isEmpty())
        assertNull(result.error)
        assertEquals(1, balances)
        ranges.clear()
        tools.walletHistory(first, first.plusDays(8), true)
        assertTrue(ranges.isEmpty())
    }

    @Test fun balanceFailureDoesNotMakeNewTransactionsOrConfirmedEmptyDaysStale() = runBlocking {
        var transactions = ok(JSONArray().put(item(today)))
        var balance = failure("Network")
        val tools = CampusTools({ tick }, {}, { today }, null) { kind, _, _ ->
            when (kind) {
                "balance" -> balance
                "transactions" -> transactions
                else -> error("Unexpected operation")
            }
        }
        val start = today.minusDays(6)
        val fresh = tools.walletHistory(start, today)
        assertTrue(fresh.complete)
        assertEquals("Network", fresh.error)
        assertTrue(fresh.balanceOnlyError)
        assertNull(fresh.balanceCents)
        assertEquals(-720L, fresh.rows.single().transaction!!.cents)

        // The same error on both requests leaves a complete but stale cache.
        transactions = failure("Network")
        val stale = tools.walletHistory(start, today, true)
        assertTrue(stale.complete)
        assertEquals(fresh.rows, stale.rows)
        assertEquals("Network", stale.error)
        assertFalse(stale.balanceOnlyError)

        transactions = ok(JSONArray())
        val empty = tools.walletHistory(start, today, true)
        assertTrue(empty.complete)
        assertTrue(empty.rows.isEmpty())
        assertTrue(empty.balanceOnlyError)

        balance = ok(JSONObject().put("cents", 3200))
        transactions = failure("Network")
        val ledgerFailure = tools.walletHistory(start, today, true)
        assertEquals(3200L, ledgerFailure.balanceCents)
        assertEquals("Network", ledgerFailure.error)
        assertFalse(ledgerFailure.balanceOnlyError)
    }

    @Test fun provisionalDayIsRefetchedEvenAfterSeveralMissedDays() = runBlocking {
        val tools = tools()
        val oldToday = today
        tools.walletHistory(first, today)
        today = today.plusDays(6)
        val result = tools.walletHistory(first, today) {
            assertFalse(it.complete)
            assertFalse(oldToday in it.covered)
        }
        assertEquals(listOf(oldToday to today), ranges)
        assertTrue(result.complete)
    }

    @Test fun completeRangesSurviveMissingPagesAndMalformedRows() = runBlocking {
        val tools = tools()
        val start = today.minusDays(40)
        source = { date, end ->
            if (date == start) failure("Parse") else ok(JSONArray().apply { repeat(63) { put(item(end)) } })
        }
        val partial = tools.walletHistory(start, today)
        assertEquals("Parse", partial.error)
        assertFalse(partial.complete)
        assertEquals(31, partial.covered.size)
        assertEquals(63, partial.rows.size)
        ranges.clear()
        source = { _, _ -> ok(JSONArray().put(item(today))) } // outside the missing range
        val bad = tools.walletHistory(start, today)
        assertEquals("Parse", bad.error)
        assertEquals(partial.rows, bad.rows)
        assertEquals(listOf(start to today.minusDays(31)), ranges)
        source = { _, _ -> ok(JSONArray()) }
        val complete = tools.walletHistory(start, today)
        assertTrue(complete.complete)
        assertEquals(63, complete.rows.size)
        source = { _, _ -> failure("Network") }
        val stale = tools.walletHistory(start, today, true)
        assertEquals("Network", stale.error)
        assertEquals(complete.rows, stale.rows)
    }

    @Test fun invalidDatesAndAuthExpiryCannotSupplyData() = runBlocking {
        val tools = tools()
        assertEquals("WalletDate", tools.walletHistory(today, first).error)
        assertEquals("WalletDate", tools.walletHistory(today.minusDays(366), today).error)
        assertEquals("WalletDate", tools.walletHistory(today, today.plusDays(1)).error)
        assertEquals(0, balances)
        source = { _, _ -> ok(JSONArray().put(item(today))) }
        tools.walletHistory(first, today)
        source = { _, _ -> failure("SessionExpired") }
        val expired = tools.walletHistory(first, today, true)
        assertEquals("SessionExpired", expired.error)
        assertTrue(expired.rows.isEmpty())
        assertNull(expired.balanceCents)
        assertEquals("Superseded", tools.walletHistory(first, today) { fail("No cached callback") }.error)
    }

    @Test fun restartShowsEncryptedCacheBeforeRefreshAndLogoutRemovesIt() = runBlocking {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val file = File(temp.root, "school.v1")
        val store = LocalProfileStore(file, { key }, {})
        store.save(login, emptyMap())
        val storage = store.walletCache(login.owner, Dispatchers.IO)
        source = { _, _ -> ok(JSONArray().put(item(first)).put(item(today))) }
        val before = tools(storage).walletHistory(first, today)
        val ledger = temp.root.listFiles()!!.single { it != file }
        val encrypted = ledger.readBytes()
        for (word in listOf("synthetic-canteen", login.name, first.toString())) {
            assertFalse(encrypted.toString(Charsets.ISO_8859_1).contains(word))
        }
        source = { _, _ -> failure("Network") }
        var initial: WalletHistory? = null
        val stale = tools(storage).walletHistory(first, today) { initial = it }
        assertEquals(before.rows, initial!!.rows)
        assertNull(initial!!.balanceCents)
        assertEquals(before.rows, stale.rows)
        assertEquals(listOf(today.minusDays(1) to today), ranges)
        val other = LocalLogin(login.name, login.password, login.policy, true)
        val separate = store.walletCache(other.owner, Dispatchers.IO)
        assertNull(separate.read())
        store.save(other, emptyMap())
        assertFalse(ledger.exists())
        ledger.writeBytes(encrypted) // different identity with the same profile key
        val isolated = tools(separate).walletHistory(first, today) { fail("Cross-account cache") }
        assertTrue(isolated.rows.isEmpty())
        assertTrue(isolated.covered.isEmpty())
        assertNull(storage.read())
        store.clear()
        storage.write(JSONObject())
        assertTrue(temp.root.listFiles()!!.isEmpty())
    }

    @Test fun expiredSessionReportedByAnotherServiceStopsCachedReads() = runBlocking {
        val date = campusToday()
        val campus = CampusData { kind, _, _ ->
            if (kind == "wallet") ok(JSONObject().put("balance", 22).put("transactions", JSONArray().put(item(date))))
            else failure("SessionExpired")
        }
        assertEquals(1, campus.tools.walletHistory(date.withDayOfMonth(1), date).rows.size)
        campus.operation("term", JSONObject())
        val result = campus.tools.walletHistory(date.withDayOfMonth(1), date) { fail("Expired session") }
        assertEquals("Superseded", result.error)
        assertTrue(result.rows.isEmpty())
    }

    @Test fun lateReplyCannotRestoreClearedLedger() = runBlocking {
        var writes = 0
        val cache = WalletCache(Dispatchers.Unconfined, { null }, { writes++ })
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val tools = CampusTools({ 0L }, {}, { today }, cache) { _, _, _ ->
            entered.complete(Unit)
            resume.await()
            ok(JSONObject().put("balance", 7012).put("transactions", JSONArray().put(item(today))))
        }
        val result = async { tools.walletHistory(first, today) }
        entered.await()
        tools.clear()
        resume.complete(Unit)
        assertEquals("Superseded", result.await().error)
        assertEquals(0, writes)
    }

    @Test fun mixedOffsetsUseBeijingDaysAndOrderWithinTheSameMinute() {
        val raw = listOf("2027-01-01 00:03:11", "2026-12-31 16:03:33Z",
            "2027-01-01T01:03:22+09:00", "2027/01/01 00:03:02", "2026-12-31T15:59:00Z")
        val rows = walletRows(JSONArray().apply { raw.forEach { put(item(first).put("time", it)) } })
        val entries = rows.map { it.transaction!! }
        assertEquals(listOf(1, 2, 0, 3, 4).map(raw::get), entries.map { it.timestamp })
        assertTrue(entries.take(4).all { it.date == first && it.time == "00:03" })
        assertEquals(first.minusDays(1), entries.last().date)
    }

    @Test fun crossingMidnightDuringDiskAccessNeverPublishesYesterdaysSummary() = runBlocking {
        val original = today
        val disk = WalletCache(Dispatchers.Unconfined, { null }, { today = today.plusDays(1) })
        val result = tools(disk).walletHistory(first, original)
        assertEquals("WalletDate", result.error)
        assertNull(result.balanceCents)
        val count = months
        val delayed = WalletCache(Dispatchers.Unconfined, { today = today.plusDays(1); null }, {})
        val stale = tools(delayed).walletHistory(first, today) { fail("Previous day") }
        assertEquals("WalletDate", stale.error)
        assertEquals(count, months)
    }

    @Test fun updatingTheScheduleReadsTheProfileOnceAndRetainsTheLedger() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        var reads = 0
        val store = LocalProfileStore(File(temp.root, "school.v1"), { create ->
            if (!create) reads++
            key
        }, {})
        store.save(login, emptyMap())
        val wallet = store.walletCache(login.owner, Dispatchers.IO)
        wallet.write(JSONObject().put("fixture", 7))
        reads = 0
        val monday = today.monday()
        store.updateWeeks(login.owner, mapOf(monday to SavedWeek(123L, emptyList())))
        assertEquals(1, reads)
        assertEquals(123L, store.read()!!.weeks.getValue(monday).fetchedAt)
        assertEquals(7, wallet.read()!!.getInt("fixture"))
    }
}
