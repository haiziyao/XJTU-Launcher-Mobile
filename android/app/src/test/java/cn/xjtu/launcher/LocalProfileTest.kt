package cn.xjtu.launcher

import cn.xjtu.launcher.data.Course
import cn.xjtu.launcher.data.LocalLogin
import cn.xjtu.launcher.data.LocalProfileStore
import cn.xjtu.launcher.data.SavedWeek
import cn.xjtu.launcher.data.SchoolModel
import cn.xjtu.launcher.data.campusToday
import cn.xjtu.launcher.data.monday
import java.io.File
import java.security.GeneralSecurityException
import java.time.LocalDate
import javax.crypto.KeyGenerator
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class LocalProfileTest {
    @get:Rule val temp = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private lateinit var file: File
    private lateinit var store: LocalProfileStore
    private var deleted = false
    private val login = LocalLogin("synthetic-student", "synthetic-password", "webvpn", false)
    private val monday = campusToday().monday()
    private val course = Course("synthetic-course", "room", monday, 1, 2)
    private val week = SavedWeek(123456789L, listOf(course))

    @Before fun setup() {
        Dispatchers.setMain(dispatcher)
        file = File(temp.root, "school.v1")
        store = LocalProfileStore(file, { key }, { deleted = true })
    }

    @After fun finish() { Dispatchers.resetMain() }
    private fun flush() = dispatcher.scheduler.advanceUntilIdle()
    private fun model(reply: (JSONObject) -> JSONObject) =
        SchoolModel(store, reply, dispatcher, dispatcher)
    private fun errorReply(code: String) = JSONObject().put("status", "error").put("code", code)
    private fun success(request: JSONObject): JSONObject {
        val result = JSONObject().put("status", "ok")
        if (request.getString("op") == "login") return result.put("session", 123L)
        val row = JSONObject().put("title", course.title).put("date", request.getString("monday"))
            .put("room", course.room).put("start", 1).put("end", 2)
        return result.put("courses", JSONArray().put(row)).put("fetchedAt", week.fetchedAt)
    }

    @Test fun encryptedSnapshotBoundedAndAuthenticated() {
        store.save(login, (0..6).associate { monday.plusWeeks(it.toLong()) to week.copy(courses = emptyList()) })
        val restored = requireNotNull(store.read())
        assertEquals(6, restored.weeks.size)
        assertFalse(restored.weeks.containsKey(monday))
        assertEquals(login.policy, restored.login.policy)
        assertEquals(login.password, restored.login.password)
        store.save(login, mapOf(monday to week))
        val bytes = file.readBytes()
        for (secret in listOf(login.name, login.password, course.title)) {
            assertFalse(bytes.toString(Charsets.ISO_8859_1).contains(secret))
        }
        store.save(login, mapOf(monday to week))
        assertFalse(file.readBytes().contentEquals(bytes))
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        file.writeBytes(bytes)
        assertThrows(GeneralSecurityException::class.java) { store.read() }
        val model = model { error("no authentication on invalid storage") }
        flush()
        assertNull(model.auth.account)
        assertTrue(model.courses.isEmpty())
        assertNotNull(model.auth.error)
    }

    @Test fun returningToRecentWeekSkipsNetworkUntilManualRefresh() {
        var queries = 0
        val m = model { request ->
            if (request.getString("op") == "week") queries++
            success(request).put("fetchedAt", System.currentTimeMillis())
        }
        flush()
        m.login(login.name, login.password, login.policy, false)
        flush()
        m.select(monday.plusWeeks(1))
        flush()
        m.select(monday)
        flush()
        assertEquals(2, queries)
        assertNull(m.status)
        m.refresh()
        flush()
        assertEquals(3, queries)
    }

    @Test fun aSeventhOlderOfflineWeekStaysVisibleAndPersisted() {
        val target = monday.plusWeeks(6)
        val m = model { request ->
            val offline = request.optString("monday") == target.toString()
            success(request).put("fetchedAt", if (offline) 10L else System.currentTimeMillis())
                .put("offline", offline)
        }
        flush()
        m.login(login.name, login.password, login.policy, false)
        flush()
        for (offset in 1L..6L) {
            m.select(monday.plusWeeks(offset))
            flush()
        }
        assertEquals(10L, m.savedAt(target))
        assertTrue(m.status.orEmpty().contains("离线"))
        assertEquals(6, m.courses.size)
        assertTrue(m.courses.any { it.date == target })
        val saved = requireNotNull(store.read()).weeks
        assertEquals(6, saved.size)
        assertTrue(target in saved)
    }

    @Test fun malformedWeekCannotRemoveTheLastValidSnapshot() {
        var broken = false
        val m = model { request ->
            success(request).apply { if (broken) remove("fetchedAt") }
        }
        flush()
        m.login(login.name, login.password, login.policy, false)
        flush()
        broken = true
        m.refresh()
        flush()
        assertEquals(week.fetchedAt, m.savedAt(monday))
        assertEquals(listOf(course), m.courses)
        assertTrue(m.status.orEmpty().contains("仍显示上次"))
    }

    @Test fun midnightFollowsTodayAcrossMondayButLeavesAnInspectedDateAlone() {
        val requests = mutableListOf<String>()
        val m = model { request ->
            if (request.getString("op") == "week") requests += request.getString("monday")
            success(request)
        }
        flush()
        m.login(login.name, login.password, login.policy, false)
        flush()
        val sunday = LocalDate.of(2027, 1, 3)
        m.updateToday(sunday)
        flush()
        requests.clear()
        m.updateToday(sunday.plusDays(1))
        m.updateToday(sunday.plusDays(1))
        flush()
        assertEquals(sunday.plusDays(1), m.day)
        assertEquals(listOf("2027-01-04"), requests)
        assertNotNull(m.savedAt(m.day))
        val chosen = sunday.plusWeeks(4)
        m.select(chosen)
        flush()
        requests.clear()
        m.updateToday(sunday.plusDays(8))
        flush()
        assertEquals(chosen, m.day)
        assertEquals(sunday.plusDays(8), m.today)
        assertTrue(requests.isEmpty())
    }

    @Test fun restartRestoresThenReauthenticates() {
        val first = model(::success)
        flush()
        first.login(login.name, login.password, login.policy, false)
        flush()
        assertEquals(week, store.read()?.weeks?.get(monday))
        lateinit var next: SchoolModel
        next = model {
            if (it.getString("op") == "login") {
                assertEquals(listOf(course), next.courses)
                assertEquals(login.policy, it.getString("policy"))
                assertEquals(login.password, it.getString("password"))
            }
            success(it)
        }
        flush()
        assertFalse(next.auth.offline)
        assertEquals(123L, next.session)
        assertEquals(login.owner, next.accountKey)
    }

    @Test fun networkFailureKeepsCacheAndManualRefreshRetries() {
        store.save(login, mapOf(monday to week))
        var online = false
        val m = model { if (online) success(it) else errorReply("Network") }
        flush()
        assertTrue(m.auth.offline)
        assertNull(m.session)
        assertEquals(listOf(course), m.courses)
        assertTrue(m.status!!.contains("上次同步"))
        assertEquals(login.password, store.read()?.login?.password)
        online = true
        m.refresh()
        flush()
        assertNotNull(m.session)
        assertFalse(m.auth.offline)
    }

    @Test fun rejectionDoesNotLoopOrEraseTimetable() {
        store.save(login, mapOf(monday to week))
        val m = model { errorReply("Rejected") }
        flush()
        assertTrue(m.loginRequested)
        assertEquals("", store.read()?.login?.password)
        val again = model { error("must not retry rejected password") }
        flush()
        assertEquals(listOf(course), again.courses)
        assertTrue(again.auth.offline)
    }

    @Test fun onlySuccessfulLoginIsSavedAndIdentitySwitchIsIsolated() {
        val m = model { errorReply("Rejected") }
        flush()
        m.login("bad", "wrong", "auto", false)
        flush()
        assertNull(store.read())
        store.save(login, mapOf(monday.minusWeeks(1) to week.copy(courses = emptyList())))
        var valid = false
        val next = model { if (valid) success(it) else errorReply("Network") }
        flush()
        valid = true
        next.login(login.name, "updated", "direct", true)
        flush()
        assertTrue(store.read()!!.login.graduate)
        assertEquals(setOf(monday), store.read()!!.weeks.keys)
        store.updateWeeks(login.owner, emptyMap())
        assertEquals(1, store.read()!!.weeks.size)
    }

    @Test fun manualRetryChangesRouteWithoutSavingFailedInputOrSubmittingTwice() {
        val routes = mutableListOf<String>()
        val m = model { request ->
            if (request.getString("op") == "login") routes += request.getString("policy")
            if (routes.size == 1) errorReply("Network") else success(request)
        }
        flush()
        repeat(2) { m.login(login.name, login.password, "direct", false) }
        flush()
        assertEquals(listOf("direct"), routes)
        assertNull(m.session)
        assertNull(store.read())
        assertFalse(m.auth.error.orEmpty().contains(login.password))
        m.login(login.name, login.password, "webvpn", false)
        flush()
        assertEquals(listOf("direct", "webvpn"), routes)
        assertEquals("webvpn", store.read()?.login?.policy)
    }

    @Test fun cancellingWhileAnswerIsPendingDiscardsLateSuccess() {
        var answers = 0
        val m = model { request ->
            when (request.getString("op")) {
                "login" -> JSONObject().put("status", "challenge").put("id", 321).put("kind", "otp")
                "answer" -> {
                    answers++
                    JSONObject().put("status", "ok").put("session", 987L)
                }
                else -> error("Cancelled login must not start a timetable request")
            }
        }
        flush()
        m.login(login.name, login.password, login.policy, false)
        flush()
        assertNotNull(m.auth.challenge)
        m.answer("synthetic-code")
        m.cancel()
        flush()
        assertEquals(1, answers)
        assertNull(m.auth.challenge)
        assertNull(m.session)
        assertNull(store.read())
    }

    @Test fun crossYearSwipesDiscardSupersededWeeksAndKeepTheLastSelection() {
        val requested = mutableListOf<String>()
        val m = model { request ->
            if (request.getString("op") == "week") requested += request.getString("monday")
            success(request).put("fetchedAt", System.currentTimeMillis())
        }
        flush()
        m.login(login.name, login.password, login.policy, false)
        flush()
        val start = LocalDate.of(2099, 12, 31).monday()
        val weeks = (0L..2L).map { start.plusWeeks(it) }
        weeks.forEach { m.select(it) }
        flush()
        assertEquals(weeks.map { it.toString() }, requested.takeLast(3))
        assertEquals(weeks.last(), m.day)
        assertEquals(setOf(monday, weeks.last()), m.courses.map { it.date }.toSet())
        assertEquals(setOf(monday, weeks.last()), store.read()?.weeks?.keys)
        assertNull(m.status)
    }

    @Test fun logoutWinsOverUnfinishedLogin() {
        store.save(login, mapOf(monday to week))
        val m = model(::success)
        m.logout()
        flush()
        assertNull(m.session)
        assertNull(store.read())
        assertTrue(deleted)
        assertTrue(m.courses.isEmpty())
        m.login("test2", "synthetic", "auto", false)
        m.logout()
        flush()
        assertNull(store.read())
        assertNull(m.auth.account)
    }

    @Test fun challengeRequiresInteractionBeforeSaving() {
        val m = model {
            when (it.getString("op")) {
                "login" -> JSONObject().put("status", "challenge").put("id", 1).put("kind", "otp")
                "answer" -> JSONObject().put("status", "ok").put("session", 124L)
                else -> success(it)
            }
        }
        flush()
        m.login(login.name, login.password, login.policy, false)
        flush()
        assertNotNull(m.auth.challenge)
        assertNull(store.read())
        m.answer("synthetic-code")
        flush()
        assertEquals(login.name, store.read()?.login?.name)
        assertEquals(124L, m.session)
        m.logout()
        flush()
        assertNull(store.read())
    }

    @Test fun chainedVerificationAcrossMondayNeverSavesAnEmptyWeekUnderTheNewDate() {
        val next = monday.plusWeeks(1)
        val requests = mutableListOf<String>()
        val m = model { r ->
            when (r.getString("op")) {
                "week" -> {
                    requests += r.getString("monday")
                    if (requests.size == 1) JSONObject("""{"status":"challenge","kind":"confirmSms","id":1}""")
                    else success(r)
                }
                "answer" -> if (r.getInt("id") == 1)
                    JSONObject("""{"status":"challenge","kind":"sms","id":2}""")
                else JSONObject().put("status", "ok").put("courses", JSONArray()).put("fetchedAt", 1L)
                else -> success(r)
            }
        }
        flush()
        m.login(login.name, login.password, login.policy, false)
        flush()
        m.updateToday(next)
        m.answer("send")
        flush()
        m.answer("synthetic")
        flush()
        assertEquals(listOf(monday.toString(), next.toString()), requests)
        assertEquals(next, m.courses.single().date)
        assertEquals(next, store.read()!!.weeks.getValue(next).courses.single().date)
        assertNull(m.auth.challenge)
        assertNull(m.status)
    }

    @Test fun concurrentVerificationDoesNotRevokeOtherServices() = runTest(dispatcher) {
        val m = model { r ->
            when (r.getString("op")) {
                "campus" -> JSONObject("""{"status":"challenge","kind":"sms"}""")
                    .put("id", if (r.getString("kind") == "grades") 31 else 32)
                "answer" -> JSONObject("""{"status":"ok","items":[]}""")
                else -> success(r)
            }
        }
        flush()
        m.login(login.name, login.password, login.policy, false)
        flush()
        val data = requireNotNull(m.campusData)
        val first = async { data.load("grades", true) }
        dispatcher.scheduler.runCurrent()
        assertNotNull(m.servicePrompt)
        val access = data.enrollmentAccess
        val second = async { data.load("exams", true) }
        dispatcher.scheduler.runCurrent()
        m.answerService("synthetic")
        assertNull(first.await())
        assertEquals("MfaRequired", second.await())
        assertSame(access, data.enrollmentAccess)
        assertNull(m.servicePrompt)
    }

    @Test fun campusExpiryReleasesLoginButKeepsTheOfflineWeekAndAllowsRecovery() = runTest(dispatcher) {
        var logins = 0
        val m = model { request ->
            when (request.getString("op")) {
                "login" -> success(request).put("session", ++logins)
                "campus" -> errorReply(when (request.getString("kind")) {
                    "grades" -> "SessionExpired"
                    "identity" -> "CredentialsRequired"
                    else -> "Network"
                })
                else -> success(request)
            }
        }
        flush()
        m.login(login.name, login.password, login.policy, false)
        flush()
        val first = requireNotNull(m.campusData)
        first.load("exams", false)
        assertEquals(1L, m.session)
        val tab = m.tab
        first.load("grades", false)
        assertNull(m.session)
        assertNull(m.campusData)
        assertEquals(tab, m.tab)
        assertFalse(m.loginRequested)
        assertTrue(m.auth.offline)
        assertEquals(listOf(course), m.courses)
        assertEquals(week, store.read()?.weeks?.get(monday))
        m.refresh()
        flush()
        assertEquals(2L, m.session)
        requireNotNull(m.campusData).operation("identity", JSONObject())
        assertNull(m.session)
        assertTrue(m.loginRequested)
        m.login(login.name, login.password, login.policy, false)
        flush()
        assertEquals(3L, m.session)
        assertFalse(m.auth.offline)
    }

    @Test fun repeatedRefreshSharesTheForcedWeekButNeverSuppressesAnotherWeekOrRetry() {
        val requests = mutableListOf<String>()
        var offline = true
        val m = model { request ->
            if (request.optBoolean("force")) {
                requests += request.getString("monday")
                if (offline) errorReply("Network") else success(request)
            } else success(request)
        }
        flush()
        m.login(login.name, login.password, login.policy, false)
        flush()
        repeat(50) { m.refresh() }
        flush()
        assertEquals(listOf(monday.toString()), requests)
        assertFalse(m.syncing)
        assertNotNull(m.status)
        offline = false
        m.refresh()
        val next = monday.plusWeeks(1)
        m.select(next)
        repeat(50) { m.refresh() }
        flush()
        assertEquals(listOf(monday.toString(), monday.toString(), next.toString()), requests)
        assertTrue(m.courses.any { it.date == next })
        assertNull(m.status)
        assertFalse(m.syncing)
    }
}
