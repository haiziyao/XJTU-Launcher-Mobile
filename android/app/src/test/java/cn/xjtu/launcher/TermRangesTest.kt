package cn.xjtu.launcher

import cn.xjtu.launcher.data.LocalProfileStore
import cn.xjtu.launcher.data.SchoolModel
import cn.xjtu.launcher.data.campusToday
import cn.xjtu.launcher.data.mergeTermRanges
import cn.xjtu.launcher.data.monday
import java.io.File
import javax.crypto.KeyGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class TermRangesTest {
    @get:Rule val temp = TemporaryFolder()
    private val monday = campusToday().monday()
    private val current = monday.minusWeeks(10) to monday.plusWeeks(6).minusDays(1)
    private val next = monday.plusWeeks(12) to monday.plusWeeks(28).minusDays(1)

    @Test fun incomingBoundsReplaceDuplicatesAndOverlapsWithoutDiscardingAdjacentTerms() {
        val revised = next.first.plusWeeks(1) to next.second.plusWeeks(1)
        val sameStart = revised.first to revised.second.plusDays(2)
        val overlapsAtEnd = revised.second to revised.second.plusWeeks(2)
        val adjacent = revised.second.plusDays(1) to revised.second.plusWeeks(15)
        val inverted = current.second to current.first
        val merged = mergeTermRanges(
            known = listOf(next, overlapsAtEnd, adjacent, current),
            incoming = listOf(inverted, revised, sameStart, revised)
        )
        assertEquals(listOf(revised, adjacent, current), merged)
        assertEquals(merged, mergeTermRanges(merged, emptyList()))
    }

    @Test fun limitCountsDistinctValidTermsAndPrefersFreshCorrections() {
        val history = (1L..13L).map { offset ->
            val start = monday.minusWeeks(26 * offset)
            start to start.plusWeeks(16).minusDays(1)
        }
        val corrected = history.last().first to history.last().second.minusWeeks(1)
        assertEquals(listOf(corrected) + history.take(11),
            mergeTermRanges(history, listOf(corrected, corrected)))
    }

    @Test fun movingSevenWeeksIntoNextTermPreservesPreviousCalendarAcrossOfflineRestart() {
        val dispatcher = StandardTestDispatcher()
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val store = LocalProfileStore(File(temp.root, "school.v1"), { key }, {})
        fun flush() = dispatcher.scheduler.advanceUntilIdle()
        var sequence = 0L
        var response = current
        var offline = false
        fun reply(request: JSONObject): JSONObject {
            val ok = JSONObject().put("status", "ok")
            if (request.getString("op") == "login") return ok.put("session", 71L)
            assertEquals("week", request.getString("op"))
            val range = JSONArray().put(response.first.toString()).put(response.second.toString())
            return ok.put("courses", JSONArray()).put("terms", JSONArray().put(range))
                .put("fetchedAt", if (offline) 1L else ++sequence).put("offline", offline)
        }
        Dispatchers.setMain(dispatcher)
        try {
            val model = SchoolModel(store, ::reply, dispatcher, dispatcher)
            flush()
            model.login("synthetic", "example", "auto", false)
            flush()
            assertEquals(listOf(current), model.termRanges())
            response = next
            for (offset in 0L..6L) {
                model.select(next.first.plusWeeks(offset))
                flush()
            }
            assertNull(model.savedAt(monday))
            assertEquals(6, requireNotNull(store.read()).weeks.size)
            assertEquals(listOf(current, next), model.termRanges())

            val revised = next.first.plusWeeks(1) to next.second.plusWeeks(1)
            response = revised
            model.refresh()
            flush()
            assertEquals(listOf(current, revised), model.termRanges())
            assertNull(model.termStart(next.first))
            assertEquals(revised.first, model.termStart(revised.second))

            // An older offline calendar must not reintroduce the superseded dates.
            response = next
            offline = true
            model.refresh()
            flush()
            assertEquals(listOf(current, revised), model.termRanges())
            store.forgetPassword(model.accountKey)
            val restored = SchoolModel(store, { error("Offline restore must not authenticate") }, dispatcher, dispatcher)
            flush()
            assertEquals(listOf(current, revised), restored.termRanges())
            assertEquals(current.first, restored.termStart(monday))
            assertNull(restored.termStart(current.second.plusDays(1)))
        } finally {
            Dispatchers.resetMain()
        }
    }
}
