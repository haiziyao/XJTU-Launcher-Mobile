package cn.xjtu.launcher

import cn.xjtu.launcher.data.*
import java.nio.file.Files
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SelectionTest {
    @Test fun localSlotsArePrivateAuthenticatedAndAtomic() {
        val dir = Files.createTempDirectory("launcher-selection").toFile()
        val keys = mutableMapOf<String, SecretKey>()
        fun store(user: String) = SelectionStorage(dir, user) { name, create ->
            keys[name] ?: KeyGenerator.getInstance("AES").generateKey().also { check(create); keys[name] = it }
        }
        fun SelectionStorage.read(slot: String) = access(JSONObject().put("key", slot).put("action", "read"))
            .getJSONObject("data").getString("value")
        fun SelectionStorage.save(slot: String, body: String) {
            access(JSONObject().put("key", slot).put("action", "save").put("value", body))
        }
        try {
            val a = store("A:undergrad")
            val marker = "example-private-local-plan"
            a.save("wishes", "old")
            a.save("wishes", marker)
            assertEquals(marker, store("A:undergrad").read("wishes"))
            assertEquals("", store("A:graduate").read("wishes"))
            assertEquals("", store("B:undergrad").read("wishes"))
            val file = dir.listFiles()!!.single()
            assertFalse(file.readText().contains(marker))
            a.save("roster", "r".repeat(600000))
            val roster = dir.listFiles()!!.single { it.name.endsWith("-roster") }
            file.copyTo(roster, overwrite = true)
            assertTrue(runCatching { a.read("roster") }.isFailure)
            file.writeBytes(file.readBytes().dropLast(1).toByteArray())
            assertTrue(runCatching { a.read("wishes") }.isFailure)
            assertTrue(runCatching { a.read("../unexpected") }.isFailure)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun acceptsOnlyLocalSlotsAndReadOnlyOperations() {
        for (body in listOf("{}", "null", "{", """{"serial":0,"action":"terms"}""",
            """{"serial":1,"action":"submit"}""", """{"serial":1,"action":"read","key":"session"}""",
            """{"serial":1,"action":"save","key":"wishes"}""")) {
            assertNull(selectionMessage(body))
        }
        val msg = JSONObject().put("serial", 42).put("action", "save").put("key", "wishes").put("value", "{}")
        assertNotNull(selectionMessage(msg.toString()))
        assertNull(selectionMessage(msg.put("value", "a".repeat(131073)).toString()))
        assertNull(selectionMessage(msg.put("action", "terms").toString()))
    }

    @Test fun noNewPromptsForSlowBackgroundCounts() = runBlocking {
        val calls = mutableListOf<String>()
        val data = CampusData { kind, interactive, params ->
            calls.add("$kind/" + params!!.getString("action") + "/$interactive")
            JSONObject()
        }
        for (op in listOf("terms", "count", "detail")) data.tools.selection(JSONObject().put("action", op))
        assertTrue(runCatching { data.tools.selection(JSONObject().put("action", "book")) }.isFailure)
        assertEquals(listOf("selection/terms/true", "selection/count/false", "selection/detail/false"), calls)
    }
}
