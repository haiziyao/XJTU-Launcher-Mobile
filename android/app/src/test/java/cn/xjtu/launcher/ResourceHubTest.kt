package cn.xjtu.launcher

import cn.xjtu.launcher.feature.campus.resourceBatch
import cn.xjtu.launcher.feature.campus.resourceParams
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ResourceHubTest {
    @Test fun rootsOmitFolderAndContactsNeedNoPageInput() {
        val root = resourceParams(null, " ", 1)
        assertFalse(root.has("folder"))
        assertFalse(root.has("keyword"))
        val child = resourceParams(42, " 讲义 ", 2)
        assertEquals(42, child.getInt("folder"))
        assertEquals("讲义", child.getString("keyword"))
        val teachers = JSONObject().put("data", JSONObject().put("totalnum", "21")
            .put("teacherData", JSONArray(List(20) { JSONObject().put("name", "同名") })))
        assertTrue(resourceBatch("teachers", teachers, 1).more)
        teachers.getJSONObject("data").put("teacherData", JSONArray().put(JSONObject().put("name", "同名")))
        assertFalse(resourceBatch("teachers", teachers, 2).more)
    }

    @Test fun unknownTotalsAllowAnotherBatchAndEmptyIsNotAReadError() {
        val data = JSONObject().put("items", JSONArray(List(30) { JSONObject().put("id", it) }))
        val reply = JSONObject().put("data", data)
        assertTrue(resourceBatch("drive", reply, 1).more)
        data.put("items", JSONArray())
        assertFalse(resourceBatch("drive", reply, 2).more)
        assertTrue(resourceBatch("departments", JSONObject().put("data", JSONArray()), 1).rows.isEmpty())
        assertTrue(runCatching { resourceBatch("teachers", JSONObject(), 1) }.isFailure)
    }
}
