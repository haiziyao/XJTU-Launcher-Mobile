package cn.xjtu.launcher

import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.diagnostics.ManualFeedback
import cn.xjtu.launcher.feature.account.LoginDraft
import cn.xjtu.launcher.feature.campus.roomKey
import cn.xjtu.launcher.feature.campus.roomPair
import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TeachingAndServicesTest {
    private val day = LocalDate.of(2026, 12, 24)

    @Test fun teachingDayKeepsConflictsWithoutSendingNamesOrRooms() {
        val courses = listOf(Course("示例A", "A101", day, 1, 2), Course("示例B", "B102", day, 2, 3))
        val other = listOf(courses[0].copy(date = day.plusDays(1)), courses[0].copy(end = 19))
        val bells = teachingDay(day, other + courses) { input ->
            assertEquals(setOf("date", "courses", "op"), input.keys().asSequence().toSet())
            assertEquals("[[1,2],[2,3]]", input.getJSONArray("courses").toString())
            JSONObject("""{"status":"ok","date":"2026-12-24","periods":[[480,530],[540,590],[610,660]],
                "active":[0,1],"next":[],"focusPeriod":2,"roomStart":1,"finished":false}""")
        }
        assertEquals(courses, bells.focused)
        assertTrue(bells.matches(courses, 1..2))
        assertFalse(bells.matches(courses, 3..4))
        assertTrue(bells.active)
        assertEquals("09:00", bells.startLabel(2))
        assertNull(bells.startLabel(11))
        assertEquals(1, bells.roomStart)
    }

    @Test fun breakBeforeContinuationAndNoRecommendationAfterLastLesson() {
        val course = Course("数学", "示例", day, 1, 2)
        val bells = teachingDay(day, listOf(course)) {
            JSONObject("""{"status":"ok","date":"2026-12-24","periods":[[480,530],[540,590]],
                "active":[],"next":[0],"focusPeriod":2,"roomStart":1}""")
        }
        assertEquals("下一节", bells.flag)
        assertEquals("数学 · 09:00 继续", bells.description)
        val ended = teachingDay(day, listOf(course)) {
            JSONObject("""{"status":"ok","date":"2026-12-24","periods":[[480,530],[540,590]],
                "active":[],"next":[],"finished":true,"roomStart":null}""")
        }
        assertEquals("今天的课已结束", ended.description)
        assertNull(ended.roomStart)
        assertFalse(ended.matches(listOf(course)))
    }

    @Test fun ledgerOrdersDaysAndUsesPlusOnlyForConfirmedIncome() {
        val reply = JSONObject("""{"status":"ok","data":{"balance":0,"today":0,"spent":1200,
            "asOfMs":1234567890000,"transactions":[
            {"kind":"扫码支付","cents":-1200,"time":"2026-12-23 13:00"},
            {"kind":"其他","cents":10,"income":false,"time":"2026-12-24 08:30"},
            {"kind":"补助","cents":2000,"income":true,"time":"2026-12-24 09:00"}]}}""")
        val page = toolPage("wallet", reply)
        assertEquals(listOf("+¥20.00", "¥0.10", "−¥12.00"), page.rows.map { it.value })
        assertTrue(page.rows[1].transaction!!.unknown)
        assertFalse(page.rows.last().transaction!!.unknown)
        assertEquals(1234567890000L, page.wallet!!.asOf)
        assertTrue(page.wallet.history)
        reply.getJSONObject("data").put("transactions", JSONObject.NULL)
        val missing = toolPage("wallet", reply)
        assertFalse(missing.wallet!!.history)
        assertEquals("PartialWallet", missing.error)
        assertEquals("¥0.00", missing.wallet.amount)
    }

    @Test fun roomPairRequiresValidCampusAndPerAccountKey() {
        val options = toolPage("roomOptions", JSONObject("""{"status":"ok","data":{
            "campuses":[{"id":"i","name":"创新港"},{"id":"x","name":"兴庆校区"}],
            "buildings":[{"id":"m","name":"主楼 A","campus":"x"},{"id":"h","name":"涵英楼","campus":"i"}]}}"""))
        assertEquals("x" to "m", options.roomPair(null))
        assertEquals("i" to "h", options.roomPair("i" to "h"))
        assertNull(options.roomPair("x" to "h"))
        assertNull(options.roomPair("z" to "m"))
        assertNull(options.roomPair("i" to "gone"))
        assertNull(roomKey(""))
        assertNotEquals(roomKey("demo1"), roomKey("demo2"))
        assertFalse(roomKey("demo1")!!.contains("demo1"))
    }

    @Test fun loginDraftStaysInOneFlowAndClearsOnAccountChange() {
        val input = LoginDraft("direct")
        input.changeAccount("example")
        input.password = "fixture"
        input.revealed = true
        input.lastAttempt = input.policy
        input.policy = "webvpn"
        assertEquals("fixture", input.password)
        input.changeAccount("other")
        assertTrue(input.password.isEmpty())
        assertNull(input.lastAttempt)
        assertFalse(input.revealed)
        input.password = "synthetic"
        input.clear()
        assertTrue(input.password.isEmpty() && input.username.isEmpty())
    }

    @Test fun manualFeedbackIncludesOnlyPreviewAndRequiredStaticFields() {
        val input = ManualFeedback("课堂作业的截止时间显示异常", "")
        assertTrue(input.valid)
        val body = input.payload()
        assertEquals(setOf("kind","title","body","contact","steps","website","consent"), body.keys().asSequence().toSet())
        assertEquals(input.issue + "\n\n应用版本　" + input.version, body.getString("body"))
        assertTrue(body.getBoolean("consent"))
        assertFalse(ManualFeedback("短消息", "").valid)
        assertFalse(ManualFeedback(input.issue, "X".repeat(101)).valid)
        assertFalse(ManualFeedback("A".repeat(1801), "").valid)
    }
}
