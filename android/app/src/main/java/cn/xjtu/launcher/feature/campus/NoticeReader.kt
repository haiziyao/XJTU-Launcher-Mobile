package cn.xjtu.launcher.feature.campus

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.CampusTools
import cn.xjtu.launcher.data.ToolQuery
import cn.xjtu.launcher.data.ToolRow
import cn.xjtu.launcher.data.noticeChannels
import cn.xjtu.launcher.data.noticeQuery
import cn.xjtu.launcher.design.components.LauncherSheet
import cn.xjtu.launcher.design.components.LauncherTextButton
import cn.xjtu.launcher.design.profileInk
import cn.xjtu.launcher.design.profileMuted

@Composable
internal fun NoticeReader(tools: CampusTools, list: ToolQuery, row: ToolRow, close: () -> Unit) {
    val context = LocalContext.current
    val channel = list.filters["channel"]
    val query = noticeQuery(channel, row.url)
    LauncherSheet(row.title, close) {
        if (query == null) {
            Text("这条公告的地址无法识别，请刷新公告列表。", color = profileMuted)
            return@LauncherSheet
        }
        LauncherTextButton({
            val original = Uri.parse(query.filters.getValue("url"))
            if (runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, original)) }.isFailure) {
                Toast.makeText(context, "无法打开公告原文", Toast.LENGTH_SHORT).show()
            }
        }) {
            Text("在浏览器查看原文")
            Spacer(Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null)
        }
        ToolLoad(tools, query, 0) { page ->
            val body = page.notice
            if (body == null) {
                Text("暂时无法读取正文，请查看原文。", color = profileMuted)
                return@ToolLoad
            }
            val source = noticeChannels.first { it.id == channel }.name
            Text(listOf(source, body.date).filter { it.isNotBlank() }.joinToString(" · "),
                color = profileMuted, fontSize = 13.sp)
            if (body.extras) {
                Text("图片、附件或链接请在原文中查看。", color = profileMuted, fontSize = 13.sp)
            }
            if (body.text.isNotBlank()) {
                SelectionContainer {
                    Text(body.text, color = profileInk, fontSize = 16.sp, lineHeight = 26.sp)
                }
            }
        }
    }
}
