package cn.xjtu.launcher.feature.community

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import kotlinx.coroutines.launch

internal val articleId = Regex("[0-9]{1,18}")
internal data class Destination(val host: String, val path: String)

internal fun chatPage(channel: String, rename: Boolean = false): Destination {
    require(channel in channels)
    return Destination(chatSite, "?channel=" + channel + if (rename) "&action=rename" else "")
}

internal fun lifePage(article: String) = Destination(openLife, when {
    article == "saved" -> "?saved=1"
    articleId.matches(article) -> "article/$article"
    else -> ""
})

@Composable
internal fun Community(feed: CommunityFeed, account: String) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf<Destination?>(null) }
    var entry by remember(feed) { mutableStateOf(FeedEntry.Open) }
    var attempt by remember { mutableIntStateOf(0) }
    cn.xjtu.launcher.design.ShowSecondaryRoute(page != null)
    LaunchedEffect(feed, page) { if (page == null) feed.refresh(entry = entry) }
    AnimatedContent(page, label = "社区页面", transitionSpec = {
        val direction = if (targetState == null) -1 else 1
        (slideInHorizontally(tween(230)) { direction * it / 5 } + fadeIn(tween(180)))
            .togetherWith(slideOutHorizontally(tween(200)) { -direction * it / 6 } + fadeOut(tween(150)))
    }) { target ->
        if (target == null) {
            CommunityHome(feed, scroll, { scope.launch { feed.refresh(true) } },
                { page = chatPage(it) }, { page = lifePage(it) })
        } else key(attempt) {
            CommunityWebView(feed.session, target, account, { attempt++ }) {
                entry = FeedEntry.Return
                page = null
            }
        }
    }
}
