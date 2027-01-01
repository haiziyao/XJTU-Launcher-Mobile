package cn.xjtu.launcher

import cn.xjtu.launcher.feature.campus.*
import cn.xjtu.launcher.diagnostics.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class ServiceNavigationTest {
    @Test fun deniedAndUnavailableCampusReadsGiveDifferentAdviceAndReportOnce() {
        val events = mutableListOf<Incident>()
        val previous = Diagnostics.sink
        try {
            Diagnostics.sink = { events += it }
            for ((status, help) in listOf(403 to "服务权限", 502 to "稍后重试", 503 to "暂时不可用")) {
                val text = operationProblem(JSONObject().put("code", "Http").put("httpStatus", status)
                    .put("detail", "private-test-response").put("message", "body-must-never-appear"))
                assertTrue(text, help in text && "C01" in text)
                assertFalse(text, "private" in text || "body" in text || status.toString() in text)
                assertEquals(Incident(Fault.Campus, null, status), events.last())
            }
            assertEquals(3, events.size)
            assertEquals(Fault.Campus.message(), campusHttpProblem(909))
            assertNull(events.last().http)
        } finally {
            Diagnostics.sink = previous
        }
    }

    private fun catalog(): Map<String, Operation> {
        assumeTrue(System.getProperty("hostJni") == "true")
        val reply = JSONObject(LiveBridge.request("""{"op":"campus","kind":"catalog"}"""))
        return reply.getJSONArray("data").objects().map(::Operation).associateBy { it.kind }
    }

    @Test fun emptyReadsNameTheMissingDataWithoutAssumingAnOutcome() {
        val menu = catalog()
        for ((kind, expected) in mapOf(
            "balance" to "校园卡余额", "venueOrders" to "场馆订单", "coupons" to "加餐券",
            "runningTerms" to "校园跑学期", "scanPermission" to "扫码权限信息", "myEvents" to "报名记录"
        )) {
            val message = menu.getValue(kind).emptyResult()
            assertTrue(kind, expected in message)
            assertFalse(kind, listOf("已取消", "无权限", "¥", "已撤销").any { it in message })
        }
    }

    @Test fun courseSearchOffersBothContextsAndOnlyTheMatchingLeafForActions() {
        val menu = catalog()
        assertTrue(Service.Selection.matchesCampusSearch("课程查询"))
        assertTrue(menu.getValue("courses").matchesCampusSearch("课程查询"))
        assertTrue(menu.getValue("courses").matchesCampusSearch("查课"))
        assertTrue(menu.getValue("activities").matchesCampusSearch("课件"))
        assertFalse(menu.getValue("submitWork").matchesCampusSearch("课程查询"))
        assertFalse(Service.Selection.matchesCampusSearch("课程作业"))
        assertTrue(menu.getValue("courseWork").matchesCampusSearch("课程作业"))
    }

    @Test fun allCourseEntrypointsStartFromCoursesAndNeverEditRecordIds() {
        val menu = catalog()
        val children = listOf("activity", "submissions", "attachment", "replay", "saveWork", "submitWork")
        for (key in listOf("courses", "activities", "courseWork") + children) {
            val item = menu.getValue(key)
            assertTrue(key, Destination(item).needsCourseBrowser())
            assertTrue(key, item.userFields().all { it.getString("key") in listOf("file", "comment") })
            if (key !in children) continue
            val id = if (item.write) "activity" else "id"
            val scoped = Destination(item, JSONObject().put(id, 41L).put("_context", "大学物理"))
            assertFalse(key, scoped.needsCourseBrowser())
            assertFalse(key, scoped.missingSelection())
            assertEquals(setOf(id), item.parameters(mapOf(id to "41", "_context" to "大学物理")).keys().asSequence().toSet())
        }
    }

    @Test fun searchAndCategoryLinksResolveToAReadOnlySource() {
        val menu = catalog()
        for ((child, parent) in mapOf(
            "openMessage" to "messages", "cancelLeave" to "leaveHistory", "withdrawLeave" to "leaveHistory",
            "sportsWork" to "sportsGrades", "fitnessClass" to "fitnessPlans", "termExams" to "term",
            "registerEvent" to "sportsEvents", "bookVenue" to "venueProjects"
        )) {
            val item = menu.getValue(child)
            assertEquals(parent, item.source)
            assertTrue(child, Destination(item).missingSelection())
            assertFalse(parent, menu.getValue(parent).write)
            assertTrue(child, item.userFields().isEmpty())
        }
        val order = menu.getValue("sportsOrder")
        assertNull(order.source)
        assertTrue(order.userFields().isEmpty())
        val action = menu.getValue("applyLeave")
        assertFalse(action.userFields().any { it.getString("key") == "evidence" })
        assertFalse(Destination(menu.getValue("openMessage"), JSONObject().put("message", "M2")).missingSelection())
    }
}
