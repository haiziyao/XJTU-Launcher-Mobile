package cn.xjtu.launcher

import cn.xjtu.launcher.data.*
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LibraryBookingTest {
    @Test fun firstSeatReadRecoversAndConcurrentReadWaits() = runTest {
        for (reason in listOf("LibraryLogin", "LibraryBusy", "Unavailable", "Parse", "transport")) {
            val calls = mutableListOf<String>()
            val tools = CampusTools({ 0L }, {}) { _, _, p ->
                calls += p.getString("action")
                delay(10)
                if (calls.size > 1) JSONObject("""{"status":"ok","data":{"free":[]}}""")
                else if (reason == "transport") error("offline")
                else JSONObject().put("code", reason)
            }
            val first = async { tools.booking(JSONObject().put("action", "snapshot")) }
            val second = async { tools.booking(JSONObject().put("action", "current")) }
            assertEquals("ok", first.await().getString("status"))
            assertEquals("ok", second.await().getString("status"))
            assertEquals(listOf("snapshot", "snapshot", "current"), calls)
        }
    }

    @Test fun snapshotRetriesOnlyOnceAndRespectsDenial() = runTest {
        for (reason in listOf("LibraryLogin", "LibraryDenied", "Rejected")) {
            var calls = 0
            val tools = CampusTools({ 0L }, {}) { _, _, _ -> calls++; JSONObject().put("code", reason) }
            tools.booking(JSONObject().put("action", "snapshot"))
            assertEquals(if (reason == "LibraryLogin") 2 else 1, calls)
        }
    }

    @Test fun listAndAreaReadRecoverOnFirstEntry() = runTest {
        for (kind in listOf("areas", "seats")) {
            var calls = 0
            val tools = CampusTools({ 0L }, {}) { _, _, _ ->
                if (++calls == 1) JSONObject("""{"status":"error","code":"LibraryLogin"}""")
                else JSONObject("""{"status":"ok","data":[]}""")
            }
            assertNull(tools.load(ToolQuery(kind, emptyMap()), true).error)
            assertEquals(2, calls)
        }
    }

    @Test fun unknownBeforeConfirmationRechecksAvailabilityWithoutWriting() = runTest {
        for (outcome in listOf("draft", "LibraryExisting", "LibraryTaken", "LibraryUnknown")) {
            val actions = mutableListOf<String>()
            val tools = CampusTools({ 0L }, {}) { _, interactive, params ->
                actions += params.getString("action")
                assertTrue(interactive)
                assertEquals("001", params.getString("seat"))
                when {
                    actions.size == 1 -> JSONObject("""{"status":"error","code":"LibraryUnknown"}""")
                    outcome == "draft" -> JSONObject("""{"status":"ok","data":{"token":7}}""")
                    else -> JSONObject().put("status", "error").put("code", outcome)
                }
            }
            val reply = tools.booking(JSONObject("""{"action":"prepare","seat":"001"}"""))
            assertEquals(listOf("prepare", "prepare"), actions)
            if (outcome == "draft") assertEquals(7, reply.getJSONObject("data").getInt("token"))
            else assertEquals(outcome, reply.getString("code"))
        }
    }

    @Test fun unknownAfterConfirmNeverReplays() = runTest {
        val actions = mutableListOf<String>()
        val tools = CampusTools({ 0L }, {}) { _, _, params ->
            actions += params.getString("action")
            JSONObject("""{"status":"error","code":"LibraryUnknown"}""")
        }
        tools.booking(JSONObject("""{"action":"confirm","confirmed":true,"token":1}"""))
        assertEquals(listOf("confirm"), actions)
    }

    @Test fun independentLiveReadsAndNoRetryOnUncertainWrite() = runBlocking {
        val actions = mutableListOf<String>()
        val tools = CampusTools({ 0L }, {}) { kind, interactive, params ->
            if (kind == "seats") JSONObject("""{"status":"ok","data":["001"]}""")
            else {
                assertEquals("libraryBooking", kind)
                val action = params.getString("action")
                actions += action
                if (action == "confirm") {
                    assertFalse(interactive)
                    error("response lost")
                }
                JSONObject("""{"status":"ok","data":{}}""")
            }
        }
        val query = ToolQuery("seats", mapOf("area" to "west"))
        tools.load(query, false)
        repeat(2) { tools.booking(JSONObject().put("action", "snapshot")) }
        assertNotNull(tools.cached(query))
        val unknown = tools.booking(JSONObject().put("action", "confirm"))
        assertEquals("LibraryUnknown", unknown.getString("code"))
        assertEquals(listOf("snapshot", "snapshot", "confirm"), actions)
        assertNull(tools.cached(query))
    }
}
