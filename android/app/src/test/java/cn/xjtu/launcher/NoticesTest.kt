package cn.xjtu.launcher

import cn.xjtu.launcher.data.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NoticesTest {
    private val url = "https://dean.xjtu.edu.cn/info/1000/2000.htm"

    @Test fun onlyCanonicalArticlesFromTheSelectedChannelCanBeOpened() {
        for (option in noticeChannels) {
            val host = mapOf("network" to "nic", "graduate" to "gs", "student" to "xsc")[option.id] ?: "dean"
            assertNotNull(noticeQuery(option.id, url.replace("dean", host)))
        }
        for (bad in listOf(null, "javascript:alert(1)", url.replace("https:", "http:"),
            url.replace("dean.", "user@dean."), url.replace(".cn/", ".cn.example/"),
            url.replace("/1000/", "/../"), url.replace("2000", "%32"), "$url?ticket=token", "$url#tag")) {
            assertNull(noticeQuery("dean", bad))
        }
        assertNull(noticeQuery("student", url))
        assertNull(noticeQuery("unsupported", url))
    }

    @Test fun openingTheSameArticleUsesItsOwnCacheAndNeverReplacesTheList() = runBlocking {
        val calls = mutableListOf<String>()
        val tools = CampusTools({ 0L }, {}) { kind, _, params ->
            assertEquals("notices", kind)
            calls += params.optString("url")
            when {
                calls.size > 2 -> JSONObject("""{"status":"error","code":"Network"}""")
                params.has("url") -> JSONObject("""{"status":"ok","data":{"date":"2026-03-01","text":"模拟正文","extras":true}}""")
                else -> JSONObject("""{"status":"ok","data":[{"title":"模拟公告","url":"$url"}]}""")
            }
        }
        val list = ToolQuery("notices", mapOf("channel" to "dean"))
        val row = tools.load(list, false).rows.single()
        val query = requireNotNull(noticeQuery("dean", row.url))
        repeat(2) {
            assertEquals(NoticeBody("模拟正文", "2026-03-01", true), tools.load(query, false).notice)
            assertEquals(row, tools.load(list, false).rows.single())
        }
        assertEquals(listOf("", url), calls)
        val stale = tools.load(query, true)
        assertEquals("Stale", stale.error)
        assertEquals("模拟正文", stale.notice?.text)
    }
}
