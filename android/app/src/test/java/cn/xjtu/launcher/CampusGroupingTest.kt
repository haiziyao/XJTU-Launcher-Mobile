package cn.xjtu.launcher

import cn.xjtu.launcher.feature.campus.Operation
import cn.xjtu.launcher.feature.campus.serviceGroups
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class CampusGroupingTest {
    @Test fun everyKindHasOneOwnerAndEachGroupHasANamedEntryPoint() {
        assertTrue(serviceGroups.isNotEmpty())
        assertEquals(serviceGroups.size, serviceGroups.map { it.title }.distinct().size)
        val owners = mutableMapOf<String, String>()
        for (group in serviceGroups) {
            assertTrue(group.title.isNotBlank() && group.hint.isNotBlank())
            assertTrue("Empty service group: ${group.title}", group.kinds.isNotEmpty())
            for (kind in group.kinds) {
                assertTrue(kind.isNotBlank())
                val previous = owners.put(kind, group.title)
                assertTrue("$kind occurs in $previous and ${group.title}", previous == null)
            }
        }
    }

    @Test fun offlineCatalogMatchesGroupsIncludingActionsButExcludingDedicatedPages() {
        assumeTrue(System.getProperty("hostJni") == "true")
        val reply = JSONObject(LiveBridge.request("""{"op":"campus","kind":"catalog"}"""))
        val rows = reply.getJSONArray("data")
        val items = List(rows.length()) { Operation(rows.getJSONObject(it)) }
        val catalog = items.associateBy { it.kind }
        assertEquals("Duplicate kinds in native catalog", items.size, catalog.size)

        val expected = items.filterNot { it.group == "教务" || it.kind == "notices" }
        val assigned = serviceGroups.flatMap { it.kinds }
        assertEquals(expected.map { it.kind }.toSet(), assigned.toSet())
        assertEquals(expected.size, assigned.size)
        assertEquals(items.filter { it.write }.map { it.kind }.toSet(),
            assigned.filter { catalog.getValue(it).write }.toSet())
        for (group in serviceGroups) {
            val operations = group.kinds.map { catalog.getValue(it) }
            assertFalse("${group.title} must open a query, not an action", operations.first().write)
            assertEquals("${group.title} crosses campus categories", 1, operations.map { it.group }.distinct().size)
        }
    }
}
