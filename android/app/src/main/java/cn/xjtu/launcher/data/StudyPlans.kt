package cn.xjtu.launcher.data

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

internal data class StudyPlanItem(
    val id: String,
    val text: String,
    val date: LocalDate,
    val done: Boolean = false,
    val priority: Boolean = false,
    val createdAt: Long = 0L
)

internal class StudyPlanStore(
    private val prefs: SharedPreferences? = null,
    accountKey: String = ""
) {
    private val scopeKey = accountKey.ifBlank { "default" }
    private val itemsPrefKey = "study_plans_v1_$scopeKey"
    private val dismissedPrefKey = "study_plans_dismissed_$scopeKey"

    private var items: List<StudyPlanItem> = loadFromPrefs()
    private var dismissedDate: LocalDate? = prefs?.getString(dismissedPrefKey, null)
        ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    var version by mutableIntStateOf(0)
        private set

    private fun loadFromPrefs(): List<StudyPlanItem> {
        val raw = prefs?.getString(itemsPrefKey, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val date = runCatching { LocalDate.parse(obj.getString("date")) }.getOrNull() ?: continue
                    val text = obj.optString("text").trim()
                    if (text.isEmpty()) continue
                    add(
                        StudyPlanItem(
                            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                            text = text,
                            date = date,
                            done = obj.optBoolean("done", false),
                            priority = obj.optBoolean("priority", false),
                            createdAt = obj.optLong("createdAt", i.toLong())
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveToPrefs(today: LocalDate? = null) {
        val cutoff = (today ?: campusToday()).minusDays(30)
        val trimmed = items
            .filter { it.date >= cutoff }
            .sortedByDescending { it.createdAt }
            .take(200)
            .sortedBy { it.createdAt }
        items = trimmed
        version++
        val p = prefs ?: return
        val arr = JSONArray()
        for (item in trimmed) {
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("text", item.text)
                    .put("date", item.date.toString())
                    .put("done", item.done)
                    .put("priority", item.priority)
                    .put("createdAt", item.createdAt)
            )
        }
        p.edit().putString(itemsPrefKey, arr.toString()).apply()
    }

    fun todayItems(today: LocalDate): List<StudyPlanItem> {
        version
        return items
            .filter { it.date == today }
            .sortedWith(
                compareBy<StudyPlanItem> { it.done }
                    .thenByDescending { it.priority }
                    .thenBy { it.createdAt }
            )
    }

    fun carryOverCandidates(today: LocalDate): List<StudyPlanItem> {
        version
        if (dismissedDate == today) return emptyList()
        val earliest = today.minusDays(7)
        val yesterday = today.minusDays(1)
        return items
            .filter { !it.done && it.date in earliest..yesterday }
            .sortedWith(
                compareByDescending<StudyPlanItem> { it.priority }
                    .thenByDescending { it.date }
                    .thenBy { it.createdAt }
            )
    }

    fun add(rawText: String, today: LocalDate, priority: Boolean = false, nowMillis: Long = System.currentTimeMillis()): StudyPlanItem? {
        val clean = rawText.trim()
        if (clean.isEmpty()) return null
        val created = StudyPlanItem(
            id = UUID.randomUUID().toString(),
            text = clean,
            date = today,
            done = false,
            priority = priority,
            createdAt = nowMillis
        )
        items = items + created
        saveToPrefs(today)
        return created
    }

    fun toggleDone(id: String) {
        val updated = items.map { if (it.id == id) it.copy(done = !it.done) else it }
        if (updated != items) {
            items = updated
            saveToPrefs()
        }
    }

    fun togglePriority(id: String) {
        val updated = items.map { if (it.id == id) it.copy(priority = !it.priority) else it }
        if (updated != items) {
            items = updated
            saveToPrefs()
        }
    }

    fun delete(id: String) {
        val updated = items.filterNot { it.id == id }
        if (updated.size != items.size) {
            items = updated
            saveToPrefs()
        }
    }

    fun carryOverToToday(today: LocalDate): Int {
        val earliest = today.minusDays(7)
        val yesterday = today.minusDays(1)
        var moved = 0
        items = items.map { item ->
            if (!item.done && item.date in earliest..yesterday) {
                moved++
                item.copy(date = today)
            } else item
        }
        if (moved > 0) saveToPrefs(today)
        return moved
    }

    fun dismissCarryOver(today: LocalDate) {
        dismissedDate = today
        version++
        prefs?.edit()?.putString(dismissedPrefKey, today.toString())?.apply()
    }
}
