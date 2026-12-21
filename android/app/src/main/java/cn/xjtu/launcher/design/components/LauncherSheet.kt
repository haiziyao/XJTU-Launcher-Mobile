@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package cn.xjtu.launcher.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.xjtu.launcher.design.profileInk
import cn.xjtu.launcher.design.LocalLook
import kotlinx.coroutines.launch

@Composable
internal fun LauncherSheet(title: String, close: () -> Unit, content: @Composable ColumnScope.(() -> Unit) -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val dismiss: () -> Unit = {
        scope.launch {
            state.hide()
            if (!state.isVisible) close()
        }
    }
    ModalBottomSheet(onDismissRequest = close, containerColor = LocalLook.current.dialogSurface,
        sheetState = state) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp, 0.dp, 20.dp, 20.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), color = profileInk, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                LauncherIconButton(dismiss, Modifier.background(Color.White, CircleShape)) {
                    Icon(Icons.Default.Close, "关闭", tint = profileInk)
                }
            }
            content(dismiss)
        }
    }
}
