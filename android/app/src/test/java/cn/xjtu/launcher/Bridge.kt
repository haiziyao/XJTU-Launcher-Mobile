package cn.xjtu.launcher

import cn.xjtu.launcher.data.Course
import java.time.DayOfWeek
import java.time.LocalDate
import org.json.JSONArray

/** Offline review data only. A real session will need a cancellable, asynchronous query. */
object Bridge {
    init {
        System.loadLibrary("xjtu_launcher_mobile")
    }

    private external fun demoWeek(epochDay: Long): String

    fun week(monday: LocalDate): List<Course> {
        require(monday.dayOfWeek == DayOfWeek.MONDAY)
        val rows = JSONArray(demoWeek(monday.toEpochDay()))
        return List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            Course(
                title = row.getString("title"),
                room = row.getString("room"),
                date = LocalDate.parse(row.getString("date")),
                start = row.getInt("start"),
                end = row.getInt("end")
            )
        }
    }
}
