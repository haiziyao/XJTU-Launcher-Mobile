package cn.xjtu.launcher.guides

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class GuideHistoryTest {
    private val flags = ConcurrentHashMap<String, Boolean>()
    private val prefs = Proxy.newProxyInstance(
        SharedPreferences::class.java.classLoader, arrayOf(SharedPreferences::class.java)
    ) { _, method, args ->
        when (method.name) {
            "getBoolean" -> flags[args[0] as String] ?: args[1]
            "edit" -> editor()
            else -> error("Unexpected preferences call: ${method.name}")
        }
    } as SharedPreferences

    // Each editor publishes only its own changes, just like SharedPreferences.apply().
    private fun editor(): SharedPreferences.Editor {
        val changes = mutableMapOf<String, Boolean?>()
        return Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader, arrayOf(SharedPreferences.Editor::class.java)
        ) { editor, method, args ->
            when (method.name) {
                "putBoolean" -> editor.also { changes[args[0] as String] = args[1] as Boolean }
                "remove" -> editor.also { changes[args[0] as String] = null }
                "apply" -> changes.forEach { (key, value) ->
                    if (value == null) flags.remove(key) else flags[key] = value
                }
                else -> error("Unexpected editor call: ${method.name}")
            }
        } as SharedPreferences.Editor
    }

    @Test fun reopeningKeepsSeenGuidesAndResetOnlyRemovesSelectedIds() {
        val history = GuideHistory(prefs)
        assertFalse(history.seen("home"))
        history.markSeen(listOf("home", "home", "schedule"))
        val reopened = GuideHistory(prefs)
        assertTrue(reopened.seen("home"))
        assertTrue(reopened.seen("schedule"))
        assertFalse(reopened.seen("new-guide"))
        reopened.reset(listOf("schedule", "unknown"))
        assertTrue(history.seen("home"))
        assertFalse(history.seen("schedule"))
        assertEquals(mapOf("home" to true), flags)
    }

    @Test fun emptyAndBlankIdsAreIgnored() {
        val history = GuideHistory(prefs)
        history.markSeen(emptyList())
        history.markSeen(listOf("", "  ", "home"))
        history.reset(emptyList())
        history.reset(listOf("", "  "))
        assertFalse(history.seen(""))
        assertFalse(history.seen("  "))
        assertEquals(mapOf("home" to true), flags)
    }

    @Test fun concurrentBatchesFromDifferentInstancesKeepAllFlags() = runBlocking {
        val ids = List(80) { "guide-$it" }
        coroutineScope {
            ids.chunked(2).forEach { batch ->
                launch(Dispatchers.Default) { GuideHistory(prefs).markSeen(batch) }
            }
        }
        assertEquals(ids.toSet(), flags.keys)
    }
}
