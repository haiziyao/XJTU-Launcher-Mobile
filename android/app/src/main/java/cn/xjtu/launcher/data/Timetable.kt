package cn.xjtu.launcher.data

import java.time.*
import org.json.JSONObject

internal fun readCourses(reply: JSONObject, monday: LocalDate): List<Course> {
    val rows = reply.getJSONArray("courses")
    return List(rows.length()) { i ->
        val row = rows.getJSONObject(i)
        val day = LocalDate.parse(row.getString("date"))
        val start = row.getInt("start")
        val end = row.getInt("end")
        require(day.monday() == monday && start in 1..end && end <= 16)
        Course(row.getString("title"), row.optString("room"), day, start, end)
    }
}
