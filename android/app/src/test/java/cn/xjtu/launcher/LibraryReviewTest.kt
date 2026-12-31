package cn.xjtu.launcher

import cn.xjtu.launcher.data.CampusTools
import cn.xjtu.launcher.diagnostics.Fault
import cn.xjtu.launcher.feature.campus.*
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LibraryReviewTest {
    private fun ok(data: String) = JSONObject("""{"status":"ok","data":$data}""")

    @Test fun snapshotDistinguishesNoSeatsFromChangedAreaAndMalformedData() {
        fun error(code: String) = seatSnapshot(JSONObject().put("status", "error").put("code", code))
        val empty = seatSnapshot(ok("""{"free":[]}"""))
        assertEquals(0, empty.free!!.length())
        assertNull(empty.fault)
        assertEquals("007", seatSnapshot(ok("""{"free":["007"]}""")).free!!.getString(0))
        for (code in listOf("LibraryArea", "LibraryBusy", "Rejected", "Superseded", "LibraryExpired")) {
            val result = error(code)
            assertNull(result.fault)
            assertNull(result.free)
        }
        for (code in listOf("LibraryLogin", "CredentialsRequired", "SessionExpired")) {
            assertTrue(error(code).needsLogin)
            assertNull(error(code).fault)
        }
        assertTrue(error("LibraryDenied").denied)
        assertNull(error("LibraryDenied").fault)
        for (data in listOf("{}", """{"free":[null]}""", """{"free":[""]}""", """{"free":"007"}""")) {
            val result = seatSnapshot(ok(data))
            assertNull(result.free)
            assertEquals(Fault.SeatData, result.fault)
        }
        assertEquals(Fault.SeatData, error("Network").fault)
        assertEquals(Fault.SeatData, error("Parse").fault)
        assertEquals(Fault.BridgeResponse, error("BridgeResponse").fault)
    }

    @Test fun distinguishSeatReadsFromMissingRecordsAndUnverifiedWrites() {
        val failure = JSONObject("""{"status":"error","code":"Parse"}""")
        assertTrue(libraryReview(failure, selecting = true).note.contains("L04"))
        assertTrue(libraryReview(failure).note.contains("L03"))
        assertTrue(libraryReview(ok("""{"ticket":null}""")).note.contains("当前没有预约"))
        for (reply in listOf(failure, ok("{}"), ok("""{"ticket":"invalid"}"""))) {
            val missing = libraryReview(reply)
            assertFalse(missing.note.contains("没有预约"))
            assertEquals(listOf("current"), missing.actions)
            val unknown = libraryReview(reply, confirming = true)
            assertTrue(unknown.note.contains("L05") && unknown.note.contains("避免重复提交"))
            assertEquals(listOf("current"), unknown.actions)
            assertNull(unknown.token)
        }
    }

    @Test fun unresolvedControlsNeverImplyThatCheckinIsUnavailable() {
        val record = """{"area":"东区","seat":"007","canCancel":true,"unrecognizedAction":true}"""
        val partial = libraryReview(ok("""{"result":"booked","ticket":$record,"autoCheckin":"unavailable"}"""))
        assertTrue(partial.note.contains("L06"))
        assertFalse(partial.note.contains("未提供"))
        assertEquals(listOf("cancel","current"), partial.actions)
        val lost = libraryReview(ok("""{"result":"booked","ticket":$record,"autoCheckin":"unverified"}"""))
        assertTrue(lost.note.contains("未确认"))
        assertEquals(listOf("current"), lost.actions)
    }

    @Test fun schoolRejectionIsNotATechnicalErrorOrAnotherConfirmation() {
        val review = libraryReview(ok("""{"result":"rejected","reason":"当前不在预约时间"}"""), confirming = true)
        assertEquals("当前不在预约时间", review.note)
        assertEquals(listOf("current"), review.actions)
        assertNull(review.token)
        assertTrue(libraryReview(ok("""{"result":"rejected","reason":"<script>"}""")).note.contains("L05"))
    }

    @Test fun scanKeepsBothRoomsWhenNumbersMatch() = runTest {
        val calls = mutableListOf<String>()
        val tools = CampusTools({0L}, {}) { _, _, p ->
            calls += p.getString("action")
            assertEquals("007", p.getString("seat"))
            when (calls.size) {
                1 -> JSONObject("""{"status":"error","code":"LibraryExisting"}""")
                else -> ok("""{"operation":"change","token":6,"area":"东区","seat":"007","from":{"area":"西区","seat":"007"}}""")
            }
        }
        val review = libraryReview(prepareSeat(tools,"xingqing4floor","east","007",false),true)
        assertEquals("确认换座", review.title)
        assertEquals("西区", review.from!!.getString("area"))
        assertEquals("东区", review.ticket!!.getString("area"))
        assertEquals(listOf("prepare","prepareChange"), calls)
    }

    @Test fun unknownActionDoesNotBecomeBooking() {
        assertNull(libraryReview(ok("""{"token":3,"operation":"other","area":"东","seat":"001"}""")).token)
        assertNull(libraryReview(ok("""{"token":3,"operation":"change","area":"东","seat":"001"}""")).token)
        val view = libraryReview(ok("""{"ticket":{"actions":["leave"],"unrecognizedAction":true}}"""))
        assertEquals(listOf("leave","current"),view.actions)
        assertEquals("应用遇到了技术问题，请稍后重试或向管理员反映。（L06）", view.note)
        assertTrue(libraryReview(ok("""{"ticket":{"actions":[]}}""")).note.contains("未提供"))
    }

    @Test fun refreshThenOneSubmissionOnly() = runTest {
        val calls = mutableListOf<String>()
        val tools = CampusTools({0L}, {}) { _, _, p ->
            calls += p.getString("action")
            delay(80)
            ok("{}")
        }
        val snapshot = async { tools.booking(libraryRequest("snapshot")) }
        val confirm = async { tools.booking(libraryRequest("confirm")) }
        delay(10)
        assertEquals("LibraryBusy", tools.booking(libraryRequest("confirm")).getString("code"))
        snapshot.await()
        confirm.await()
        assertEquals(listOf("snapshot","confirm"),calls)
    }

    @Test fun onlyAmbiguousSubmissionWarnsAboutResubmitting() {
        for (code in listOf("LibraryUnknown", "LibraryRecordFormat", "LibraryRecordPage")) {
            val error = JSONObject().put("status", "error").put("code", code)
            val view = libraryReview(error)
            assertFalse(view.note.contains("提交"))
            assertFalse(view.note.contains("没有预约"))
            assertEquals(listOf("current"), view.actions)
            assertNull(view.token)
            if (code == "LibraryUnknown") assertTrue(libraryReview(error, confirming = true).note.contains("避免重复提交"))
        }
    }
}
