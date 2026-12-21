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
import javax.crypto.KeyGenerator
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
}
