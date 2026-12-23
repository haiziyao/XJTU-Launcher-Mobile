package cn.xjtu.launcher

import cn.xjtu.launcher.data.CampusTools
import cn.xjtu.launcher.feature.campus.*
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SeatCheckinTest {
    private val ticket = """{"area":"东区","seat":"007","actions":["checkin"]}"""
    private val booked = """{"result":"booked","ticket":$ticket}"""
    private val draft = """{"operation":"checkin","area":"东区","seat":"007","token":9}"""
    private val refreshed = """{"operation":"checkin","result":"refreshed","ticket":{"area":"东区","seat":"007","state":"已入馆","actions":["leave"]}}"""

    private suspend fun runFlow(arrived: Boolean, vararg replies: String): LibraryReview {
        var calls = 0
        val tools = CampusTools({0L}, {}) { _, _, req ->
            assertEquals(listOf("confirm","prepareCheckin","confirm")[calls], req.getString("action"))
            if (calls == 2) {
                assertEquals(9L, req.getLong("token"))
                assertTrue(req.getBoolean("confirmed"))
            }
            JSONObject().put("status","ok").put("data",JSONObject(replies[calls++]))
        }
        val reply = tools.booking(libraryRequest("confirm").put("confirmed",true).put("token",1), arrived)
        assertEquals(replies.size,calls)
        return libraryReview(reply, confirming = true)
    }

    @Test fun checkinRequiresIntentNewBookingAndOfferedAction() = runTest {
        assertEquals("预约成功", runFlow(false, booked).title)
        assertEquals("已换座", runFlow(true, booked.replace("booked","changed")).title)
        assertTrue(runFlow(true, booked.replace("checkin","cancel")).note.contains("未提供"))
        assertEquals("当前未开放预约", runFlow(true, """{"result":"rejected","reason":"当前未开放预约"}""").note)
    }

    @Test fun changedSeatOrRegionStopsBeforeCheckin() = runTest {
        for (bad in listOf(draft.replace("007","008"),draft.replace("东区","西区"),draft.replace("checkin","cancel"))) {
            val result = runFlow(true, booked, bad)
            assertEquals(listOf("current"), result.actions)
            assertEquals("预约成功", result.title)
        }
    }

    @Test fun verifiesCheckinAndKeepsReservationOnRejection() = runTest {
        val success = runFlow(true, booked, draft, refreshed)
        assertEquals("预约成功，已签到",success.title)
        assertTrue("leave" in success.actions)
        val denied = runFlow(true, booked, draft, """{"result":"rejected","reason":"未到签到时间"}""")
        assertEquals("预约成功",denied.title)
        assertTrue(denied.note.contains("未到签到时间"))
        assertEquals("007",denied.ticket!!.getString("seat"))
        val unknown = runFlow(true, booked, draft, refreshed.replace("007","008"))
        assertTrue(unknown.note.contains("未确认"))
    }
}
