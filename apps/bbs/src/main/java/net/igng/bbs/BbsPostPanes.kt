package net.igng.bbs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import net.igng.bbs.core.data.BbsAppContainer
import net.igng.bbs.feature.column.ColumnDetailScreen
import net.igng.bbs.feature.column.ColumnSquareScreen
import net.igng.bbs.feature.feed.LocalSelectedPostId
import net.igng.bbs.feature.post.PostReaderScreen
import net.igng.core.designsystem.IgngContentWidths
import net.igng.core.designsystem.IgngEmptyTile
import net.igng.core.designsystem.IgngLocalBackHandler
import net.igng.core.designsystem.LocalIgngDockBottomPadding
import net.igng.core.designsystem.LocalIgngWindow
import net.igng.core.designsystem.igngContentWidth

internal class BbsPostActions(
    val open: (BbsRoute.PostDetail) -> Unit,
    val back: () -> Unit,
)

// Retain only the selected reader's SWR resources and comment state across rotation.
// The list entry can outlive hundreds of article selections.
internal class BbsReaderStore : ViewModel(), ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()

    fun changeSelection(current: BbsRoute.PostDetail?, next: BbsRoute.PostDetail?) {
        if (current?.postId != next?.postId) viewModelStore.clear()
    }

    override fun onCleared() = viewModelStore.clear()
}

private val PostSelectionSaver = Saver<BbsRoute.PostDetail?, String>(
    save = { route -> route?.let { Json.encodeToString(it) } },
    restore = { Json.decodeFromString<BbsRoute.PostDetail>(it) },
)

@Composable
internal fun BbsPostPanes(
    container: BbsAppContainer,
    navController: NavHostController,
    onOpenLink: (String) -> Unit,
    onRequireLogin: () -> Unit,
    list: @Composable (BbsPostActions) -> Unit,
) {
    val listWidth = LocalIgngWindow.current.listWidth
    val readerStore = viewModel { BbsReaderStore() }
    var commentsRequest by rememberSaveable { mutableIntStateOf(0) }
    var selected by rememberSaveable(stateSaver = PostSelectionSaver) {
        mutableStateOf<BbsRoute.PostDetail?>(null)
    }

    fun closeReader() {
        readerStore.changeSelection(selected, null)
        selected = null
    }

    val actions = BbsPostActions(
        open = { route ->
            if (listWidth == null) {
                navController.navigate(route)
            } else {
                readerStore.changeSelection(selected, route)
                if (route.openComments || !route.targetCommentId.isNullOrBlank()) commentsRequest++
                selected = route
            }
        },
        back = { if (selected != null) closeReader() else navController.popBackStack() },
    )
    IgngLocalBackHandler(enabled = selected != null, onBack = ::closeReader)

    BbsListDetail(
        selected = selected,
        emptyTitle = "选择一篇文章",
        list = {
            CompositionLocalProvider(LocalSelectedPostId provides selected?.postId) {
                list(actions)
            }
        },
    ) { route ->
        CompositionLocalProvider(LocalViewModelStoreOwner provides readerStore) {
            BbsPostDestination(
                route, container, navController, onOpenLink, onRequireLogin,
                onBack = ::closeReader,
                commentsRequest = commentsRequest,
            )
        }
    }
}

@Composable
internal fun BbsColumnPanes(
    container: BbsAppContainer,
    navController: NavHostController,
    onRequireLogin: () -> Unit,
) {
    val split = LocalIgngWindow.current.listWidth != null
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val columnStore = viewModel { BbsReaderStore() }
    fun select(id: String?) {
        if (selected != id) columnStore.viewModelStore.clear()
        selected = id
    }
    IgngLocalBackHandler(enabled = selected != null) { select(null) }
    BbsListDetail(
        selected = selected,
        emptyTitle = "选择一个专栏",
        list = {
            ColumnSquareScreen(
                container = container,
                onOpenColumn = {
                    if (split) select(it) else navController.navigate(BbsRoute.ColumnDetail(it))
                },
                onOpenCreatorColumns = { navController.navigate(BbsRoute.CreatorColumns) },
                bottomInsetPadding = LocalIgngDockBottomPadding.current,
                selectedColumnId = selected,
            )
        },
    ) { id ->
        CompositionLocalProvider(LocalViewModelStoreOwner provides columnStore) {
            key(id) {
                ColumnDetailScreen(
                    container = container,
                    columnIdOrSlug = id,
                    onBack = { select(null) },
                    onOpenPost = { navController.navigate(BbsRoute.PostDetail(it)) },
                    onOpenColumn = { navController.navigate(BbsRoute.ColumnDetail(it)) },
                    onOpenUser = { navController.navigate(BbsRoute.UserProfile(it)) },
                    onOpenEditorForColumn = { navController.navigate(BbsRoute.CreatorEditor(columnId = it)) },
                    onRequireLogin = onRequireLogin,
                )
            }
        }
    }
}

// Keep the detail at one call site when resizing. Compact taps, nested links and external
// deep links remain real destinations. Resizing alone never mutates the back stack.
@Composable
private fun <T : Any> BbsListDetail(
    selected: T?,
    emptyTitle: String,
    list: @Composable () -> Unit,
    detail: @Composable (T) -> Unit,
) {
    val window = LocalIgngWindow.current
    val listWidth = window.listWidth
    val listState = rememberSaveableStateHolder()
    Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = if (listWidth != null) window.margin else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(window.gap),
    ) {
        if (listWidth != null || selected == null) {
            Box(if (listWidth != null) Modifier.width(listWidth) else Modifier.igngContentWidth(IgngContentWidths.Feed)) {
                listState.SaveableStateProvider("list", list)
            }
        }
        if (selected != null || listWidth != null) {
            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val dockExtra = (LocalIgngDockBottomPadding.current.calculateBottomPadding() - navBottom).coerceAtLeast(0.dp)
            Box(
                modifier = Modifier.weight(1f).fillMaxSize().padding(bottom = dockExtra),
                contentAlignment = Alignment.Center,
            ) {
                if (selected == null) {
                    IgngEmptyTile(
                        title = emptyTitle,
                        subtitle = "在这里阅读详情，列表会保留当前位置。",
                        modifier = Modifier.igngContentWidth(IgngContentWidths.Form),
                    )
                } else {
                    detail(selected)
                }
            }
        }
    }
}

@Composable
internal fun BbsPostDestination(
    route: BbsRoute.PostDetail,
    container: BbsAppContainer,
    navController: NavHostController,
    onOpenLink: (String) -> Unit,
    onRequireLogin: () -> Unit,
    onBack: () -> Unit,
    commentsRequest: Int = 0,
) = key(route.postId) {
    PostReaderScreen(
        onNextPost = { navController.navigate(BbsRoute.PostDetail(it, resume = true)) },
        resume = route.resume,
        fromStart = route.fromStart,
        container = container,
        postId = route.postId,
        initialOpenComments = route.openComments || !route.targetCommentId.isNullOrBlank(),
        targetCommentId = route.targetCommentId,
        commentsRequest = commentsRequest,
        onBack = onBack,
        onOpenPost = { navController.navigate(BbsRoute.PostDetail(it)) },
        onOpenColumn = { navController.navigate(BbsRoute.ColumnDetail(it)) },
        onOpenUser = { navController.navigate(BbsRoute.UserProfile(it)) },
        onOpenTag = { navController.navigate(BbsRoute.Tag(it)) },
        onOpenLink = onOpenLink,
        onEditPost = { navController.navigate(BbsRoute.CreatorEditor(postId = it)) },
        onRequireLogin = onRequireLogin,
    )
}
