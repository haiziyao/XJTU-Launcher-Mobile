package cn.xjtu.launcher.feature.campus

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.data.EnrollmentPreview
import cn.xjtu.launcher.design.Spacing
import cn.xjtu.launcher.design.components.LauncherCard
import cn.xjtu.launcher.design.profileMuted

@Composable
internal fun EnrollmentPreviewCard(preview: EnrollmentPreview) {
    LauncherCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(Spacing.related)) {
            val source = if (preview.fromLms) "思源学堂资料" else "上次查询的学籍信息"
            Text("$source · ${preview.updated}", fontWeight = FontWeight.SemiBold)
            preview.fields.forEach { (label, value) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.content)) {
                    Text(label, color = profileMuted, fontSize = 14.sp)
                    Text(value, Modifier.weight(1f), fontSize = 14.sp)
                }
            }
            if (preview.fromLms) Text("学堂资料仅供参考，请以学校学籍系统为准。", color = profileMuted, fontSize = 13.sp)
        }
    }
}
