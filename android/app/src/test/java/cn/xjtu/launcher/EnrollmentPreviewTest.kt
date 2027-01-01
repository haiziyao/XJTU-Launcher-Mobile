package cn.xjtu.launcher

import cn.xjtu.launcher.data.CampusData
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EnrollmentPreviewTest {
    private fun official() = JSONObject("""{"status":"ok","data":{"grade":"2025","academy":"示例学院"},
        "cards":[{"title":"","text":"年级  2025","links":[]}]}""")
    private fun lms() = JSONObject("""{"status":"ok","data":{"grade":"2024","class":"示例班",
        "name":"private","campus":"private","academy":"private","id":"private"}}""")
    private fun error(code: String) = JSONObject().put("status", "error").put("code", code)
    private suspend fun CampusData.enrollment(force: Boolean = false) =
        operation("enrollment", JSONObject(), force)

    @Test fun previewIsReadOnlyAndNeverCompletesOrMasksTheOfficialQuery() = runBlocking {
        var calls = 0
        val data = CampusData { kind, interactive, _ ->
            if (kind == "enrollmentPreview") {
                assertFalse(interactive)
                lms()
            } else if (++calls == 1) error("Http").put("httpStatus", 503) else official()
        }
        assertEquals("Http", data.enrollment().getString("code"))
        val sample = data.enrollmentDiagnostics
        data.loadEnrollmentPreview()
        val fallback = requireNotNull(data.enrollmentPreview)
        assertTrue(fallback.fromLms)
        assertEquals(listOf("年级" to "2024", "班级" to "示例班"), fallback.fields)
        assertSame(sample, data.enrollmentDiagnostics)
        assertEquals("ok", data.enrollment().getString("status"))
        assertFalse(requireNotNull(data.enrollmentPreview).fromLms)
        assertEquals(2, calls)
    }

    @Test fun failedRefreshKeepsOnlyRecentVerifiedFieldsAndNeverCachesTheFailure() = runBlocking {
        var clock = 0L
        var calls = 0
        val data = CampusData({ clock }) { _, _, _ ->
            when (++calls) {
                1 -> official()
                2, 3 -> error("Unexpected")
                else -> error("IdentityConflict")
            }
        }
        data.enrollment()
        val first = requireNotNull(data.enrollmentPreview)
        clock = 10L
        assertEquals("Unexpected", data.enrollment(true).getString("code"))
        assertSame(first, data.enrollmentPreview)
        assertEquals("Unexpected", data.enrollment().getString("code"))
        assertEquals(3, calls)
        clock = 300_000L
        assertNull(data.enrollmentPreview)
        assertEquals("IdentityConflict", data.enrollment().getString("code"))
        assertNull(data.enrollmentPreview)
    }

    @Test fun lateLmsReadCannotReplaceOfficialResultsOrSurviveIdentityChanges() = runBlocking {
        for (fresh in listOf(official(), error("SessionExpired"), error("IdentityConflict"), error("MfaRequired"))) {
            val release = CompletableDeferred<Unit>()
            val data = CampusData { kind, _, _ ->
                if (kind == "enrollmentPreview") {
                    release.await()
                    lms()
                } else fresh
            }
            val pending = launch(start = CoroutineStart.UNDISPATCHED) { data.loadEnrollmentPreview() }
            data.enrollment()
            release.complete(Unit)
            pending.join()
            if (fresh.optString("status") == "ok") assertFalse(requireNotNull(data.enrollmentPreview).fromLms)
            else assertNull(data.enrollmentPreview)
        }
    }

    @Test fun noPreviewOnMissingFieldsOrFailedIdentityAndNoStaleDataAfterLogout() = runBlocking {
        val data = CampusData { kind, _, _ ->
            if (kind == "enrollmentPreview") lms() else error("CredentialsRequired")
        }
        data.loadEnrollmentPreview()
        assertNotNull(data.enrollmentPreview)
        data.operation("term", JSONObject())
        assertNull(data.enrollmentPreview)
        for (reply in listOf(error("IdentityConflict"), error("Unavailable"),
            JSONObject("""{"status":"ok","data":{"grade":null,"class":"  ","user_no":"private"}}"""))) {
            val empty = CampusData { _, _, _ -> reply }
            empty.loadEnrollmentPreview()
            assertNull(empty.enrollmentPreview)
        }
    }

    @Test fun delayedPreviewCannotStartAfterItsOriginalSessionWasInvalidated() = runBlocking {
        val calls = mutableListOf<String>()
        val data = CampusData { kind, _, _ ->
            calls += kind
            if (kind == "term") error("SessionExpired") else lms()
        }
        val access = data.enrollmentAccess
        data.operation("term", JSONObject())
        data.loadEnrollmentPreview(access)
        assertNotSame(access, data.enrollmentAccess)
        assertNull(data.enrollmentPreview)
        assertEquals(listOf("term"), calls)
    }

    @Test fun oldPreviewExpiryCannotRemoveMoreRecentOfficialData() = runBlocking {
        var time = 0L
        val data = CampusData({ time }) { kind, _, _ -> if (kind == "enrollment") official() else lms() }
        data.loadEnrollmentPreview()
        val old = requireNotNull(data.enrollmentPreview)
        time = 299_999L
        data.enrollment()
        time++
        data.expireEnrollmentPreview(old)
        assertFalse(requireNotNull(data.enrollmentPreview).fromLms)
    }
}
