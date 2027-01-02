package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.EnrollmentDiagnostics
import cn.xjtu.launcher.design.Spacing
import cn.xjtu.launcher.design.profileMuted

@Composable
internal fun EnrollmentDiagnosis(sample: EnrollmentDiagnostics, expanded: Boolean, toggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = toggle)
            .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(if (expanded) "收起本次诊断" else "查看本次诊断", Modifier.weight(1f), color = profileMuted, fontSize = 14.sp)
        Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null,
            Modifier.size(20.dp), tint = profileMuted)
    }
    if (!expanded) return

    val stage = when (sample.stage) {
        "entry" -> "未能连接校园服务入口"
        "route" -> "无法使用当前访问线路"
        "authentication" -> "未能完成校园认证"
        "siteAuthorization" -> "未能取得学籍查询授权"
        "identity" -> "未能核对校园身份"
        "session" -> "登录会话已失效"
        "read" -> "读取学籍信息时出错"
        "parse" -> "解析返回数据时出错"
        else -> "暂时无法确定出错环节"
    }
    val status = sample.httpStatus?.takeIf { sample.code == "Http" && it in 100..599 }
    Text(if (status == null) stage else "$stage · HTTP $status", fontSize = 14.sp)
    sample.code?.takeIf { it.isNotBlank() && it != "Unknown" }?.let { code ->
        Text("错误分类：$code", fontSize = 12.sp, color = profileMuted)
    }
    sample.reason?.takeIf { it.isNotBlank() }?.let { reason ->
        Text("失败原因：$reason", fontSize = 12.sp, color = profileMuted)
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.caption)) {
        @Composable fun Time(label: String, ms: Long?) {
            if (ms == null || ms < 0) return
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.related)) {
                Text(label, Modifier.weight(1f), color = profileMuted, fontSize = 13.sp)
                Text(if (ms == 0L) "不足 1 毫秒" else "$ms 毫秒", color = profileMuted, fontSize = 13.sp)
            }
        }
        Time("本次查询总耗时", sample.clientMs)
        Time("等待上一次查询", sample.queueMs.takeIf { it > 0 })
        Time("等待任务调度", sample.bridgeQueueMs?.takeIf { it > 0 })
        Time("认证、读取与解析合计", sample.coreMs)
        Time("等待完成验证", sample.challengeMs?.takeIf { it > 0 })
        Time("整理查询结果", sample.presentationMs?.takeIf { it > 0 })
    }
}
