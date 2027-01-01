package cn.xjtu.launcher.guides

import android.content.Context
import android.content.SharedPreferences

/** Device-local flags keyed by stable guide IDs, independent of login and app version. */
internal class GuideHistory(private val prefs: SharedPreferences) {
    companion object {
        fun open(context: Context): GuideHistory =
            GuideHistory(context.getSharedPreferences("guide-history", Context.MODE_PRIVATE))
    }

    fun seen(id: String): Boolean = id.isNotBlank() && prefs.getBoolean(id, false)

    fun markSeen(ids: Collection<String>) = update(ids, true)

    fun reset(ids: Collection<String>) = update(ids, false)

    private fun update(ids: Collection<String>, seen: Boolean) {
        val keys = ids.filter { it.isNotBlank() }
        if (keys.isEmpty()) return
        // Edit individual flags so concurrent writers never replace each other's ID sets.
        val editor = prefs.edit()
        for (key in keys) {
            if (seen) editor.putBoolean(key, true) else editor.remove(key)
        }
        editor.apply()
    }
}
