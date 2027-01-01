package cn.xjtu.launcher

import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.diagnostics.Diagnostics
import cn.xjtu.launcher.diagnostics.Fault
import cn.xjtu.launcher.diagnostics.Incident
import cn.xjtu.launcher.diagnostics.RouteMode
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CampusToolsTest {
    @Test fun recoveryHintsKeepTheOriginalCodeAndDoNotEmitEventsOnRedraw() {
        val hints = mapOf(Fault.Schedule to "课表", Fault.ScheduleParse to "课表内容",
            Fault.Network to "检查网络", Fault.Feed to "社区", Fault.Download to "校验安装包")
        val previous = Diagnostics.sink
        try {
            val events = mutableListOf<Incident>()
            Diagnostics.sink = { events.add(it) }
            for ((fault, hint) in hints) {
                val text = fault.message()
                assertTrue(hint in text && text.endsWith("（${fault.id}）"))
            }
            assertTrue(events.isEmpty())
        } finally {
            Diagnostics.sink = previous
        }
    }

    @Test fun qrDebitAndPartialTotalsUseTheLedgerWithoutRecalculatingBalance() {
        val reply = JSONObject("""{"status":"ok","data":{"balance":6280,"today":1460,"spent":2770,
            "transactions":[{"time":"2026-12-24 12:18","kind":"二维码支付","cents":-1460}]}}""")
        val page = toolPage("wallet", reply)
        assertEquals("¥62.80", page.summary)
        assertEquals("−¥14.60", page.rows.single().value)
        assertTrue(page.note.contains("今日支出 ¥14.60") && page.note.contains("本月支出 ¥27.70"))
        reply.getJSONObject("data").put("today", JSONObject.NULL)
        val partial = toolPage("wallet", reply)
        assertEquals("PartialWallet", partial.error)
        assertTrue(partial.note.contains("今日支出 暂不可用"))
        assertEquals(page.rows, partial.rows)
    }

    @Test fun walletCrossingNewYearRetriesOnceAndNeverShowsLastMonthsTotals() = runBlocking {
        val january = java.time.LocalDate.of(2027, 1, 1)
        val midnight = january.atStartOfDay(campusZone).toInstant().toEpochMilli()
        var reads = 0
        val tools = CampusTools({ 0L }, {}, { january }) { kind, _, _ ->
            assertEquals("wallet", kind)
            val fresh = ++reads == 2
            val amount = if (fresh) 0 else 2770
            JSONObject("""{"status":"ok","data":{"balance":0,"today":$amount,"spent":$amount,
                "asOfMs":${if (fresh) midnight else midnight - 1},"transactions":[]}}""")
        }
        val query = ToolQuery("wallet")
        val result = tools.load(query, false)
        assertEquals("¥0.00", result.wallet?.month)
        assertEquals(result, tools.load(query, false))
        assertEquals(2, reads)
        val repeated = tools.load(query, true)
        assertEquals(4, reads)
        assertNull(repeated.wallet)
        assertEquals("WalletDate", repeated.error)
        assertNull(tools.cached(query))
    }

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
        assertTrue(loginMessage("EntryUnavailable", null, policy = "auto").let { "A01" in it && "切换登录通道" in it })
        assertTrue(loginMessage("EntryUnavailable", null, policy = "direct").let { "A01" in it && "校外" in it && "WebVPN" in it })
        assertTrue(loginMessage("EntryUnavailable", null, policy = "webvpn").let { "A01" in it && "校内" in it && "直连" in it })
        for (step in listOf("CAS 二次验证检查", "图形验证码", "提交二次验证", "短信验证")) {
            val message = loginMessage("Http", null, detail = step, http = 500, policy = "auto")
            assertTrue(message, "A05" in message && "稍后重新登录" in message)
            assertFalse(message.contains("500") || message.contains(step) || message.contains("密码"))
        }
        assertTrue(loginMessage("Network", null).let { "切换通道" in it && "A02" in it })
    }

    @Test fun verificationFailureUsesTheLastActionWithoutReportingTheStage() {
        val before = Diagnostics.sink
        val seen = mutableListOf<Incident>()
        try {
            Diagnostics.sink = { seen += it }
            for ((policy, route) in mapOf(
                "auto" to RouteMode.Auto, "direct" to RouteMode.Direct, "webvpn" to RouteMode.WebVPN
            )) {
                seen.clear()
                fun advice(stage: String, kind: String?) = loginMessage(
                    "Http", kind?.let { Challenge(it, "private", null, emptyList()) },
                    detail = stage, http = 500, policy = policy
                ).also { text ->
                    assertTrue(text, "A05" in text)
                    assertFalse(text, listOf("private", "500", "密码", "切换通道").any { it in text })
                }
                assertTrue("验证图片" in advice("图形验证码", null))
                assertTrue("请勿连续获取" in advice("短信验证", "confirmSms"))
                assertTrue("新收到" in advice("短信验证", "sms"))
                assertTrue("新收到" in advice("提交二次验证", "sms"))
                assertFalse(advice("CAS 二次验证检查", null).contains("短信"))
                assertFalse(advice("不受信任的二次验证内容", null).contains("不受信任"))
                assertEquals(List(6) { Incident(Fault.Verification, route, 500) }, seen)
            }
        } finally {
            Diagnostics.sink = before
        }
    }

    @Test fun availabilityStartedBeforeConfirmationCannotRepopulateTheSeatCache() = runBlocking {
        val release = CompletableDeferred<Unit>()
        var reads = 0
        val tools = CampusTools({ 0L }, {}) { kind, _, _ ->
            if (kind == "seats") {
                val held = ++reads == 1
                if (held) release.await()
                JSONObject().put("status", "ok").put("data", org.json.JSONArray().apply { if (held) put("A") })
            } else JSONObject().put("status", "ok")
        }
        val seats = ToolQuery("seats")
        val late = async(start = CoroutineStart.UNDISPATCHED) { tools.load(seats, false) }
        tools.booking(JSONObject("""{"action":"confirm","confirmed":true}"""))
        release.complete(Unit)
        assertEquals("Superseded", late.await().error)
        assertNull(tools.cached(seats))
        assertTrue(tools.load(seats, false).rows.isEmpty())
        assertEquals(2, reads)
    }

    @Test fun clearingDuringRetryDelayCancelsRetryAndQueuedConfirmation() = runTest {
        val actions = mutableListOf<String>()
        val tools = CampusTools({ 0L }, {}) { _, _, params ->
            actions += params.getString("action")
            JSONObject("""{"status":"error","code":"LibraryBusy"}""")
        }
        val snapshot = async(start = CoroutineStart.UNDISPATCHED) { tools.booking(JSONObject().put("action", "snapshot")) }
        val confirm = async(start = CoroutineStart.UNDISPATCHED) { tools.booking(JSONObject().put("action", "confirm")) }
        tools.clear()
        assertEquals("Superseded", snapshot.await().getString("code"))
        assertEquals("Superseded", confirm.await().getString("code"))
        assertEquals(listOf("snapshot"), actions)
    }

    @Test fun confirmedBookingCancelsPendingSeatRetry() = runTest {
        var calls = 0
        val tools = CampusTools({ 0L }, {}) { kind, _, _ ->
            if (kind == "seats") {
                calls++
                JSONObject("""{"status":"error","code":"Unavailable"}""")
            } else JSONObject().put("status", "ok")
        }
        val seats = async(start = CoroutineStart.UNDISPATCHED) { tools.load(ToolQuery("seats"), false) }
        tools.booking(JSONObject().put("action", "confirm"))
        assertEquals("Superseded", seats.await().error)
        assertEquals(1, calls)
    }
}
