package cn.xjtu.launcher.design.components

import cn.xjtu.launcher.design.skinPanel
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import cn.xjtu.launcher.design.panelShape
import cn.xjtu.launcher.design.profileInk

@Composable
internal fun LauncherCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().skinPanel(),
        color = Color.Transparent,
        contentColor = profileInk,
        shape = panelShape,
        content = content
    )
}
