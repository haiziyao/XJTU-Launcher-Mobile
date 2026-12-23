package cn.xjtu.launcher.data

import android.os.Build
import cn.xjtu.launcher.diagnostics.Fault
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.xjtu.launcher.LiveBridge
import cn.xjtu.launcher.app.CAMPUS
import cn.xjtu.launcher.app.HOME
import cn.xjtu.launcher.app.PROFILE
import cn.xjtu.launcher.app.SCHEDULE
import java.time.LocalDate
import java.util.concurrent.Executors
import kotlinx.coroutines.*
import org.json.JSONObject

private fun command(op: String) = JSONObject().put("op", op)

internal class SchoolModel(
    private val store: LocalProfileStore,
    private val requestNative: (JSONObject) -> JSONObject = { call(it) },
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val disk: CoroutineDispatcher = profileDisk
) : ViewModel() {
    var auth by mutableStateOf(AuthState())
        private set
    var day by mutableStateOf(campusToday())
        private set
    var courses by mutableStateOf(emptyList<Course>())
        private set
    var status by mutableStateOf<String?>(null)
        private set
    var tab by mutableIntStateOf(HOME)
    var loginRequested by mutableStateOf(false)

    var session by mutableStateOf<Long?>(null)
        private set
    private var postgraduate = false
    val accountKey: String get() = auth.account?.let { accountId(it, postgraduate) }.orEmpty()
    var servicePrompt by mutableStateOf<Challenge?>(null)
        private set
    private var promptAnswer: CompletableDeferred<String?>? = null
    fun answerService(value: String?) { promptAnswer?.complete(value) }

    private fun parseChallenge(reply: JSONObject): Challenge {
        val choices = reply.optJSONArray("choices")
        return Challenge(reply.getString("kind"),
            reply.optString("hint").takeIf { !reply.isNull("hint") },
            reply.optString("image").takeIf { !reply.isNull("image") },
            List(choices?.length() ?: 0) { choices!!.getString(it) })
    }

    var campusData by mutableStateOf<CampusData?>(null)
        private set

    // Keep a warm request alive across tab changes so that the detail page can join it.
    fun preload(force: Boolean = false) {
        val data = campusData ?: return
        if (tab == CAMPUS) {
            viewModelScope.launch {
                delay(350)
                if (tab == CAMPUS && campusData === data) {
                    launch { data.tools.load(ToolQuery("roomOptions"), false, interactive = false) }
                    data.tools.load(ToolQuery("notices", mapOf("channel" to "dean")), false, interactive = false)
                }
            }
        }
        val services = when (tab) {
            HOME -> listOf("exams", "homework")
            CAMPUS -> listOf("grades")
            else -> return
        }
        viewModelScope.launch {
            for (kind in services) {
                if (campusData !== data) return@launch
                data.load(kind, interactive = false, force = force)
            }
        }
    }

    fun refreshAgenda() {
        refresh()
        preload(force = true)
    }

    private suspend fun campus(active: Long, kind: String, interactive: Boolean, params: JSONObject?): JSONObject {
        fun failure(code: String) = JSONObject().put("status", "error").put("code", code)
        if (session != active) return failure("CredentialsRequired")
        var request = command("campus").put("kind", kind).put("session", active)
        if (params != null) request.put("params", params)
        var pending: Long? = null
        try {
            while (session == active) {
                val result = withContext(NonCancellable) { withContext(io) { requestNative(request) } }
                if (result.optString("status") != "challenge") {
                    return if (session == active) result else failure("SessionExpired")
                }
                pending = result.getLong("id")
                if (!interactive) return failure("MfaRequired")
                currentCoroutineContext().ensureActive()
                if (session != active || promptAnswer != null) return failure("Superseded")
                val answer = CompletableDeferred<String?>()
                servicePrompt = parseChallenge(result)
                promptAnswer = answer
                val value = try { withTimeoutOrNull(180_000) { answer.await() } }
                    finally { servicePrompt = null; promptAnswer = null }
                if (value == null) return failure("MfaRequired")
                request = command("answer").put("id", pending).put("value", value)
                pending = null
            }
            return failure("SessionExpired")
        } finally { pending?.let { dispose("cancel", "id", it) } }
    }
    private var challengeId: Long? = null
    private var pendingLogin: LocalLogin? = null
    private var automatic = false
    private var restoring = false
    private var generation = 0L
    private val weeks = mutableStateMapOf<LocalDate, SavedWeek>()
    fun termStart(day: LocalDate): LocalDate? = weeks.values.flatMap { it.terms }
        .filter { day in it.first..it.second }.maxOfOrNull { it.first }
    // Disk snapshots remain visible during restore, but never suppress a new login's first query.
    private val freshWeeks = mutableSetOf<LocalDate>()

    init { restore() }

    // All operations enter the same queue, including writes that outlive the
    // Activity. An explicit logout always runs after earlier saves.
    private fun persist(block: () -> Unit) {
        val owner = accountKey
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val failed = withContext(disk + NonCancellable) { runCatching(block).isFailure }
            if (failed && owner == accountKey) {
                val warning = Fault.Storage.report()
                status = warning
                auth = auth.copy(error = warning)
            }
        }
    }

    private fun restore() {
        if (restoring || auth.busy || auth.challenge != null || session != null) return
        restoring = true
        val ticket = ++generation
        viewModelScope.launch {
            val saved = withContext(disk) { runCatching { store.read() } }
            if (ticket != generation) return@launch
            restoring = false
            if (saved.isFailure) {
                auth = auth.copy(error = Fault.ReadProfile.report())
                return@launch
            }
            val profile = saved.getOrNull() ?: return@launch
            val login = profile.login
            postgraduate = login.graduate
            weeks.clear()
            weeks.putAll(profile.weeks)
            courses = weeks.values.flatMap { it.courses }
            auth = AuthState(policy = login.policy, account = login.name, offline = true)
            if (login.password.isEmpty()) {
                status = offlineStatus("请重新登录")
                return@launch
            }
            status = offlineStatus("正在恢复登录")
            beginLogin(login, true)
        }
    }

    private fun offlineStatus(message: String): String {
        val week = weeks[day.monday()] ?: return "$message · 本周暂无缓存"
        return "$message · 上次同步 ${syncLabel(week.fetchedAt)}"
    }


    private fun dispose(op: String, key: String, id: Long) {
        cleanup.launch { call(command(op).put(key, id)) }
    }

    private fun invalidate() {
        generation++
        challengeId?.let { dispose("cancel", "id", it) }
        challengeId = null
        pendingLogin = null
        automatic = false
        restoring = false
    }

    fun cancel() {
        if (automatic && auth.challenge == null) return
        if (auth.busy || auth.challenge != null) {
            invalidate()
            if (session != null) status = "已取消验证，请刷新重试"
        }
        if (auth.offline) status = offlineStatus("离线")
        auth = AuthState(policy = auth.policy, account = auth.account, offline = auth.offline)
    }

    fun logout() {
        releaseSession()
        persist { store.clear() }
    }

    private fun releaseSession() {
        answerService(null)
        invalidate()
        session?.let { dispose("logout", "session", it) }
        session = null
        campusData = null
        auth = AuthState()
        weeks.clear()
        courses = emptyList()
        status = null
        day = campusToday()
    }

    override fun onCleared() = releaseSession()

    fun login(name: String, password: String, policy: String, postgraduate: Boolean) {
        if (auth.busy || session != null || auth.challenge != null) return
        beginLogin(LocalLogin(name.trim(), password, policy, postgraduate), false)
    }

    private fun beginLogin(login: LocalLogin, auto: Boolean) {
        invalidate()
        automatic = auto
        pendingLogin = login
        auth = AuthState(policy = login.policy, account = auth.account, busy = true, offline = auth.offline)
        send(command("login").put("username", login.name).put("password", login.password)
            .put("policy", login.policy).put("postgraduate", login.graduate)
            .put("device", "${Build.MANUFACTURER} ${Build.MODEL}"))
    }

    fun answer(value: String) {
        val id = challengeId ?: return
        if (auth.busy) return
        auth = auth.copy(busy = true, error = null)
        send(command("answer").put("id", id).put("value", value))
    }

    fun select(date: LocalDate) {
        val changed = day.monday() != date.monday()
        day = date
        if (changed) {
            if (session == null) status = offlineStatus(if (auth.busy) "正在恢复登录" else "离线")
            else {
                val target = date.monday()
                val fetched = weeks[target]?.fetchedAt
                if (target in freshWeeks && fetched != null && System.currentTimeMillis() - fetched in 0L until 300_000L
                    && auth.challenge == null && !auth.busy) {
                    // An older response from a fast swipe must not replace this week.
                    invalidate()
                    status = null
                } else query(false)
            }
        }
    }

    fun refresh() {
        if (session != null) query(true)
        else if (auth.offline && !auth.busy) restore()
    }

    private fun query(force: Boolean) {
        val active = session ?: return
        if (auth.challenge != null || auth.busy) return
        invalidate()
        freshWeeks.remove(day.monday())
        status = "正在同步本周课表…"
        send(command("week").put("force", force).put("session", active).put("monday", day.monday().toString()))
    }

    private fun send(request: JSONObject) {
        val ticket = ++generation
        val week = day.monday()
        // A JNI call may finish after logout or replacement. Always reclaim its handles.
        viewModelScope.launch {
            withContext(NonCancellable) {
                val reply = withContext(io) { requestNative(request) }
                if (ticket != generation) {
                    if (reply.has("id")) dispose("cancel", "id", reply.getLong("id"))
                    if (reply.has("session")) dispose("logout", "session", reply.getLong("session"))
                } else {
                    try { accept(reply, week) } catch (_: Exception) { fail("Parse") }
                }
            }
        }
    }

    private fun accept(reply: JSONObject, week: LocalDate) {
        challengeId = null
        when (reply.getString("status")) {
            "challenge" -> {
                challengeId = reply.getLong("id")
                auth = auth.copy(busy = false, challenge = parseChallenge(reply))
                tab = PROFILE
            }
            "ok" -> if (session == null) {
                val login = requireNotNull(pendingLogin)
                val active = reply.getLong("session")
                freshWeeks.clear()
                session = active
                campusData = CampusData { kind, interactive, params -> campus(active, kind, interactive, params) }
                if (accountKey != login.owner) {
                    weeks.clear()
                    courses = emptyList()
                    day = campusToday()
                }
                postgraduate = login.graduate
                val returnHome = !automatic || auth.challenge != null
                auth = AuthState(policy = login.policy, account = login.name)
                if (!automatic) {
                    val snapshot = weeks.toMap()
                    persist { store.save(login, snapshot) }
                }
                pendingLogin = null
                automatic = false
                if (returnHome) tab = HOME
                query(false)
            } else {
                val rows = readCourses(reply, week)
                val bounds = readTerms(reply).ifEmpty { weeks[week]?.terms.orEmpty() }
                weeks.remove(week)
                weeks[week] = SavedWeek(reply.getLong("fetchedAt"), rows, bounds)
                if (weeks.size > 6) weeks.remove(weeks.minBy { it.value.fetchedAt }.key)
                freshWeeks.retainAll(weeks.keys)
                if (reply.optBoolean("offline")) freshWeeks.remove(week) else freshWeeks.add(week)
                courses = weeks.values.flatMap { it.courses }
                val owner = accountKey
                val snapshot = weeks.toMap()
                persist { store.updateWeeks(owner, snapshot) }
                status = if (reply.optBoolean("offline")) {
                    "离线 · 上次同步 ${syncLabel(reply.getLong("fetchedAt"))}"
                } else null
                if (auth.challenge != null) tab = SCHEDULE
                auth = AuthState(policy = auth.policy, account = auth.account)
            }
            else -> fail(reply.optString("code"), reply)
        }
    }

    private fun fail(code: String, reply: JSONObject? = null) {
        val message = if (session == null) loginMessage(code, auth.challenge,
            reply?.optString("stage").orEmpty(), reply?.optString("detail").orEmpty(),
            reply?.optInt("httpStatus") ?: 0, pendingLogin?.policy) else when (code) {
            "Parse" -> Fault.ScheduleParse.report()
            "Network", "Unavailable", "Http", "Unexpected", "Bridge", "BridgeResponse" -> Fault.Schedule.report()
            else -> messageFor(code)
        }
        if (session == null || code in listOf("CredentialsRequired", "SessionExpired")) {
            val owner = accountKey
            val auto = automatic
            val rejected = auto && auth.challenge == null && code == "Rejected"
            val account = auth.account
            answerService(null)
            invalidate()
            session?.let { dispose("logout", "session", it) }
            session = null
            campusData = null
            if (rejected) persist { store.forgetPassword(owner) }
            auth = AuthState(policy = auth.policy, account = account, error = message, offline = account != null)
            if (account != null) status = offlineStatus(message)
            if (!auto || rejected) {
                tab = PROFILE
                loginRequested = true
            }
        } else {
            if (auth.challenge != null) tab = SCHEDULE
            auth = AuthState(policy = auth.policy, account = auth.account)
            status = if (weeks.containsKey(day.monday())) "$message · 仍显示上次同步的课表" else message
        }
    }

    companion object {
        private val profileDisk = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private fun call(input: JSONObject): JSONObject = try {
            JSONObject(LiveBridge.request(input.toString()))
        } catch (_: LinkageError) {
            JSONObject().put("status", "error").put("code", "Bridge")
        } catch (_: Exception) {
            JSONObject().put("status", "error").put("code", "BridgeResponse")
        }
    }
}
