package cn.xjtu.launcher.data

import org.json.JSONObject

internal val noticeChannels = listOf(
    Choice("dean", "教务处"), Choice("student", "学生处"), Choice("graduate", "研究生院"),
    Choice("network", "网信中心"), Choice("exam", "教务考试"), Choice("course", "教学通知"),
    Choice("competition", "竞赛")
)

internal data class NoticeBody(val text: String, val date: String, val extras: Boolean) {
    companion object {
        fun read(data: JSONObject): NoticeBody {
            val text = data.getString("text").trim()
            val extras = data.getBoolean("extras")
            require(text.isNotEmpty() || extras)
            return NoticeBody(text, data.getString("date"), extras)
        }
    }
}

private val noticePath = Regex("""[0-9]{1,12}/[0-9]{1,12}\.html?""")

// Check the same canonical address before either an in-app read or a user-requested browser visit.
internal fun noticeQuery(channel: String?, url: String?): ToolQuery? {
    if (url == null || channel == null) return null
    val host = when (channel) {
        "dean", "exam", "course", "competition" -> "dean"
        "student" -> "xsc"
        "graduate" -> "gs"
        "network" -> "nic"
        else -> return null
    }
    val prefix = "https://$host.xjtu.edu.cn/info/"
    if (!url.startsWith(prefix) || !noticePath.matches(url.removePrefix(prefix))) return null
    return ToolQuery("notices", mapOf("channel" to channel, "url" to url))
}
