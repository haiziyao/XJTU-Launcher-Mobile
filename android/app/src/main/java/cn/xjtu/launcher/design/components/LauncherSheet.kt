@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package cn.xjtu.launcher.design.components

import android.os.Build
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import cn.xjtu.launcher.design.profileInk
import cn.xjtu.launcher.design.LocalLook
import kotlinx.coroutines.launch

// Material 3 creates a separate transparent dialog window using the system theme.
@Composable
private fun DarkSheetBars() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        val lightStatus = bars.isAppearanceLightStatusBars
        val lightNavigation = bars.isAppearanceLightNavigationBars
        val contrast = Build.VERSION.SDK_INT >= 29 && window.isNavigationBarContrastEnforced
        bars.isAppearanceLightStatusBars = false
        bars.isAppearanceLightNavigationBars = false
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        onDispose {
            bars.isAppearanceLightStatusBars = lightStatus
            bars.isAppearanceLightNavigationBars = lightNavigation
            if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = contrast
        }
    }
}

@Composable
internal fun LauncherSheet(
    title: String, close: () -> Unit, canDismiss: Boolean = true,
    listContent: Boolean = false,
    content: @Composable ColumnScope.(() -> Unit) -> Unit
) {
    val dismissible by rememberUpdatedState(canDismiss)
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || dismissible })
    val scope = rememberCoroutineScope()
    val dismiss: () -> Unit = {
        scope.launch {
            state.hide()
            if (!state.isVisible && dismissible) close()
        }
    }
    val look = LocalLook.current
    val closeSurface = if (look.dark) look.bloom else look.surface
    ModalBottomSheet(onDismissRequest = { if (dismissible) close() }, containerColor = look.dialogSurface,
        sheetState = state) {
        if (look.dark) DarkSheetBars()
        // A filtered list keeps the same viewport, even when narrowing to a single result.
        val size = if (listContent) Modifier.fillMaxHeight(.90f) else Modifier
        Column(size.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val longTitle = title.length > 14
                Text(
                    title,
                    Modifier.weight(1f).padding(top = 4.dp),
                    color = profileInk,
                    fontSize = if (longTitle) 19.sp else 22.sp,
                    lineHeight = if (longTitle) 26.sp else 29.sp,
                    fontWeight = FontWeight.Bold
                )
                LauncherIconButton(dismiss, Modifier.background(closeSurface, CircleShape), enabled = canDismiss) {
                    Icon(Icons.Default.Close, "关闭", tint = profileInk)
                }
            }
            val body = if (listContent) Modifier.weight(1f)
                else Modifier.verticalScroll(rememberScrollState())
            Column(body.fillMaxWidth().padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)) { content(dismiss) }
        }
    }
}
