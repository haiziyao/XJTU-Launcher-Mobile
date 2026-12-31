package cn.xjtu.launcher.design

import android.content.res.Configuration
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp

// Read window orientation independently of the IME. A portrait keyboard should never open two panes.
internal val landscape: Boolean
    @Composable get() = LocalConfiguration.current.let {
        it.orientation == Configuration.ORIENTATION_LANDSCAPE && it.screenWidthDp >= 500
    }
internal val wideTablet: Boolean
    @Composable get() = landscape && LocalConfiguration.current.screenWidthDp >= 960 &&
        LocalConfiguration.current.screenHeightDp >= 540

// Each tab owns its secondary routes, including while the previous tab is still fading out.
internal val LocalAccountKey = staticCompositionLocalOf { "" }
internal val LocalSecondaryRoute = staticCompositionLocalOf<MutableState<Boolean>?> { null }

@Composable
internal fun ShowSecondaryRoute(open: Boolean) {
    val owner = LocalSecondaryRoute.current ?: return
    SideEffect { owner.value = open }
    DisposableEffect(owner) { onDispose { owner.value = false } }
}

@Composable
internal fun SplitPanes(
    modifier: Modifier = Modifier, left: Float = .46f,
    first: @Composable ColumnScope.() -> Unit, second: @Composable ColumnScope.() -> Unit
) {
    Row(modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(left).fillMaxHeight(), content = first)
        Column(Modifier.weight(1f - left).fillMaxHeight(), content = second)
    }
}
