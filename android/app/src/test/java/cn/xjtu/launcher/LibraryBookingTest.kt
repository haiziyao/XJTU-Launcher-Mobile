package cn.xjtu.launcher

import cn.xjtu.launcher.data.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LibraryBookingTest {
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
