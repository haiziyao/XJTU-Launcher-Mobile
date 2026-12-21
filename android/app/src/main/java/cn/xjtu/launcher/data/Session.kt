package cn.xjtu.launcher.data

import java.time.*
import java.time.format.DateTimeFormatter

data class Challenge(val kind: String, val hint: String?, val image: String?, val choices: List<String>)
data class AuthState(
    val account: String? = null, val busy: Boolean = false,
    val error: String? = null, val challenge: Challenge? = null,
    val offline: Boolean = false
)

internal fun syncLabel(millis: Long): String = Instant.ofEpochMilli(millis)
    .atZone(ZoneId.of("Asia/Shanghai")).format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))

internal fun campusToday(): LocalDate = LocalDate.now(ZoneId.of("Asia/Shanghai"))
internal fun LocalDate.monday(): LocalDate = minusDays(dayOfWeek.value - 1L)
internal fun messageFor(code: String) = when (code) {
    "Unsupported" -> "研究生教务暂不支持成绩和考试查询"
    "UnsupportedRoute" -> "请切换登录线路后重试"
    "Network" -> "网络连接失败，请检查网络或切换登录线路"
    "NoSemester" -> "所选日期不在已知学期内"
    "Rejected" -> "认证未通过，请核对账号、密码或验证码"
    "Parse" -> "无法读取学校返回的课表，请稍后重试"
    "SessionExpired", "CredentialsRequired" -> "会话已失效，请重新登录"
    "IdentityRequired", "IdentityConflict", "Unauthorized" -> "请确认本研身份及教务访问权限"
    "CaptchaRequired", "MfaRequired" -> "需要再次验证，请重新登录"
    "LibraryLogin" -> "图书馆要求单独认证，当前未取得座位系统登录状态"
    "LibraryDenied" -> "图书馆座位系统暂未允许本次访问"
    "RoomOptions" -> "教务系统未返回可用校区或教学楼，请稍后重试"
    "Bridge" -> "无法加载登录组件，请检查安装包和设备架构"
    else -> "请求未完成，请稍后重试"
}

// Rejected doesn't identify a bad password by itself. Explain the failing step.
internal fun loginMessage(code: String, challenge: Challenge?): String = when {
    code == "Rejected" -> when (challenge?.kind) {
        "confirmSms" -> "学校未能发送验证码，请稍后重新登录"
        "sms" -> "短信验证未通过，请核对验证码后重新登录"
        "captcha" -> "图形验证未通过，请核对验证码和登录信息"
        "identity" -> "所选身份验证未通过，请重新选择"
        else -> "登录未通过，请检查账号和密码"
    }
    code == "Parse" -> "无法识别学校登录响应，请稍后重试"
    else -> messageFor(code)
}
