package cn.xjtu.launcher

import cn.xjtu.launcher.data.CampusData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class TeachingTermTest {
    private fun ok(value: Any) = JSONObject().put("status", "ok").put("data", value)

    private suspend fun read(reply: JSONObject): String? {
        var calls = 0
        val data = CampusData { kind, interactive, params ->
            calls++
            assertEquals("term", kind)
            assertFalse(interactive)
            assertEquals(0, requireNotNull(params).length())
            reply
        }
        val result = data.tools.teachingTerm()
        assertEquals("Expected exactly one read without replay", 1, calls)
        return result
    }

    @Test fun readsTheTeachingTermWithoutStartingCourseSelectionOrPrompting() = runBlocking {
        assertEquals("2026-2027-1", read(ok(" 2026-2027-1\n")))
        assertEquals("2026-2027-02", read(ok("2026-2027-02")))
    }

    @Test fun ignoresMissingMalformedOrNonStringTermCodes() = runBlocking {
        assertNull(read(JSONObject().put("status", "ok")))
        for (value in listOf(JSONObject.NULL, 2026, JSONObject().put("term", "2026-2027-1"),
            JSONArray().put("2026-2027-1"), "", "  ", "2026-1", "2026/2027/1",
            "2026-2027-123", "2026-2027-1 预选", "2026-2027-1\n2026-2027-2")) {
            assertNull(read(ok(value)))
        }
    }

    @Test fun rejectedOrExpiredIdentityCannotExposeAResidualTermOrStartVerification() = runBlocking {
        for (code in listOf("Unauthorized", "IdentityRequired", "IdentityConflict", "CredentialsRequired",
            "SessionExpired", "MfaRequired", "Unsupported", "Unavailable")) {
            assertNull(read(ok("2026-2027-1").put("status", "error").put("code", code)))
        }
        assertNull(read(ok("2026-2027-1").put("status", "challenge")))
    }

    @Test fun cancellationLeavesTheRequestCancelledWithoutRetry() = runBlocking {
        val cancelled = CancellationException("Selection page closed")
        var calls = 0
        val data = CampusData { kind, interactive, _ ->
            calls++
            assertEquals("term", kind)
            assertFalse(interactive)
            throw cancelled
        }
        val failure = runCatching { data.tools.teachingTerm() }.exceptionOrNull()
        assertSame(cancelled, failure)
        assertEquals(1, calls)
    }
}
