package cn.xjtu.launcher.feature.home

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.vector.ImageVector
import cn.xjtu.launcher.feature.campus.Service

internal data class Shortcut(val id: String, val name: String, val icon: ImageVector, val keywords: String = "")

internal val shortcutCatalog = with(Icons.Rounded) {
    val campus = listOf(Service.Library, Service.Wallet, Service.Grades, Service.Homework,
        Service.Rooms, Service.Notices, Service.Exams, Service.Classes)
    campus.map {
        val label = if (it == Service.Homework) "思源学堂" else it.label
        Shortcut(label, label, it.icon, it.label + " " + it.scope)
    } + listOf(
        Shortcut("社区","社区", Groups,"Welcome"),
        Shortcut("聊天室","聊天室", Forum,"Chat"),
        Shortcut("OpenLife","OpenLife", AutoStories,"文章 访谈 自述"),
        Shortcut("我的收藏","我的收藏", BookmarkBorder,"OpenLife"),
        Shortcut("外观与壁纸","外观与壁纸", Image,"背景 主题"),
        Shortcut("字体美化","字体美化", TextFields),
        Shortcut("个人头像","个人头像", PersonOutline),
        Shortcut("账号管理","账号管理", ManageAccounts),
        Shortcut("检查更新","检查更新", SystemUpdate)
    )
}
internal fun pinnedIds(raw: String?): List<String> {
    if (raw == null) return shortcutCatalog.take(7).map { it.id }
    return raw.split('|').distinct().filter { id -> shortcutCatalog.any { it.id == id } }
}
