package cn.xjtu.launcher

import cn.xjtu.launcher.data.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CampusToolsTest {
    @Test fun exactCentsAndMissingBalancesAreDistinct() {
        val data = JSONObject("""{"status":"ok","data":{"balance":0,"today":7,"spent":10001,
            "transactions":[{"time":"2026-10-01 12:00","merchant":null,"kind":"消费","cents":-7}]}}""")
        val page = toolPage("wallet", data)
        assertEquals("¥0.00", page.summary)
        assertTrue(page.note.contains("¥100.01"))
        assertEquals("−¥0.07", page.rows.single().value)
        data.getJSONObject("data").remove("balance")
        val partial = toolPage("wallet", data)
        assertEquals("PartialWallet", partial.error)
        assertEquals("暂不可用", partial.summary)
        assertEquals("消费", partial.rows.single().title)
    }

    @Test fun seatCacheDependsOnAreaAndExpires() = runBlocking {
        var calls = 0
        var now = 0L
        var expired = false
        val tools = CampusTools({ now }, { expired = true }) { _, _, params ->
            calls++
            if (calls == 4) JSONObject("""{"status":"error","code":"SessionExpired"}""")
            else JSONObject().put("status", "ok").put("data", org.json.JSONArray().put(params.getString("area")))
        }
        val a = ToolQuery("seats", mapOf("area" to "A"))
        val b = ToolQuery("seats", mapOf("area" to "B"))
        repeat(2) { assertEquals("A", tools.load(a, false).rows.single().title) }
        assertEquals("B", tools.load(b, false).rows.single().title)
        assertEquals(2, calls)
        now = 30001
        tools.load(a, false)
        assertEquals(3, calls)
        tools.load(b, true)
        assertTrue(expired)
        assertNull(tools.cached(a))
    }

    @Test fun noticeWarmupIsNoninteractiveAndForegroundCanRefresh() = runBlocking {
        val calls = mutableListOf<Boolean>()
        val tools = CampusTools({ 0L }, {}) { _, interactive, _ ->
            calls += interactive
            JSONObject("""{"status":"ok","data":[]}""")
        }
        val query = ToolQuery("notices", mapOf("channel" to "dean"))
        tools.load(query, false, interactive = false)
        tools.load(query, false)
        tools.load(query, true)
        assertEquals(listOf(false, true), calls)
    }

    @Test fun loginErrorsRespectTheCurrentStep() {
        for (detail in listOf("统一认证账号密码提交", "教务系统", "认证跳转", "https://test/?ticket=secret")) {
            val message = loginMessage("Http", null, detail = detail, http = 401)
            assertTrue(message.startsWith("应用遇到了技术问题，请稍后重试或向管理员反映。"))
            assertFalse(message.contains(detail) || message.contains("HTTP") || message.contains("401"))
        }
        assertTrue(loginMessage("Parse", null, "timetable").contains("T02"))
        assertTrue(loginMessage("Rejected", null).contains("账号和密码"))
        assertTrue(loginMessage("Rejected", Challenge("sms", null, null, emptyList())).contains("短信验证"))
        assertEquals(messageFor("Network"), loginMessage("Network", null))
    }
}
