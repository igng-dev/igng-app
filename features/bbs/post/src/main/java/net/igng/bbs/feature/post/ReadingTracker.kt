package net.igng.bbs.feature.post

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import net.igng.bbs.core.data.BbsAppContainer
import net.igng.bbs.core.model.*
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.markdown.MarkdownDocument
import kotlin.math.roundToInt

internal data class ReadingPoint(val percent: Int, val anchor: String?, val end: Boolean)

@Composable
internal fun ReadingTracker(
    container: BbsAppContainer, uid: Long?, post: PostDetailDto, document: MarkdownDocument,
    list: LazyListState, header: Int, resume: Boolean, fromStart: Boolean,
    articleVisible: Boolean, openedForComments: Boolean, modifier: Modifier,
) {
    val index = remember(document) { ReadingIndex(document) }
    val state = post.readingState
    val repo = container.reading
    val scope = rememberCoroutineScope()
    var foreground by remember { mutableStateOf(false) }
    var initialized by remember(uid, post.id) { mutableStateOf(false) }
    var saved by remember(uid, post.id) { mutableStateOf<ReadingPoint?>(null) }
    var jump by remember(uid, post.id) { mutableStateOf(false) }
    var interacted by remember(uid, post.id) { mutableStateOf(false) }
    var lastActivity by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var lastPosition by remember { mutableStateOf<ReadingPoint?>(null) }
    var completed by remember { mutableStateOf(false) }
    var furthest by remember { mutableIntStateOf(0) }
    var visited by rememberSaveable(uid, post.id) { mutableStateOf(false) }
    var seconds by rememberSaveable(uid, post.id) { mutableIntStateOf(0) }
    var resumeHandled by rememberSaveable(uid, post.id) { mutableStateOf(false) }
    LifecycleResumeEffect(uid, post.id) {
        foreground = true
        lastActivity = SystemClock.elapsedRealtime()
        onPauseOrDispose { foreground = false }
    }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.collect {
            if (it) {
                lastActivity = SystemClock.elapsedRealtime()
                if (initialized) interacted = true
            }
        }
    }
    LaunchedEffect(uid, post.id, state) {
        if (document.blocks.isEmpty() || (uid != null && state?.accountId != "usr_$uid")) return@LaunchedEffect
        val cache = repo.cache(uid).first()
        val local = cache.entries.firstOrNull { it.postId == post.id }
        val remote = post.readingProgress
        val useLocal = uid == null || cache.queue.any { it.op.postId == post.id } ||
            (local != null && local.revision > (state?.revision ?: 0))
        val percent = if (useLocal) ((local?.progressRatio ?: 0f) * 100).roundToInt() else remote?.percent ?: 0
        val anchor = if (useLocal) local?.anchor else remote?.anchor
        val done = if (useLocal) local?.completed == true else remote?.completed == true
        val point = ReadingPoint(percent, anchor, false)
        val changed = !initialized || point != lastPosition
        if (initialized && (done || percent == 0)) saved = null
        if (!initialized || !interacted) {
            lastPosition = point
            completed = done
            furthest = if (useLocal) local?.maxPercent ?: 0 else remote?.maxPercent ?: 0
        }
        if (!openedForComments && !done && percent > 0 && !fromStart && changed) {
            saved = point
            if (resume && !resumeHandled && !initialized && !interacted && list.firstVisibleItemIndex == 0) {
                index.restore(list, header, point)
                jump = true
            }
        }
        resumeHandled = true
        initialized = true
    }

    LaunchedEffect(foreground, initialized, uid, post.id, state, articleVisible) {
        if (!foreground || !articleVisible || !initialized || state?.paused == true) return@LaunchedEffect
        val minimum = if (post.wordCount in 1..160 && post.content.length <= 160) 5 else (post.readingMinutes * 12).coerceIn(15, 60)
        var pending = 0
        var endTicks = 0
        var lastSaved = lastPosition
        fun persist(force: Boolean): Boolean {
            val current = lastPosition ?: return false
            if (pending == 0 && current == lastSaved) return false
            if (!visited && seconds < 3 && !interacted) return false
            val elapsed = pending
            val first = !visited
            visited = true
            pending = 0
            lastSaved = current
            val entry = LocalReadingHistoryEntry(post.id, post.numericId, post.title, post.author?.displayName ?: "匿名用户",
                post.category?.name, current.percent / 100f, anchor = current.anchor, revision = state?.revision ?: 0,
                completed = completed, maxPercent = furthest, series = post.series?.name, postVersion = state?.postVersion ?: 0)
            container.appScope.launch {
                repo.record(uid, state, entry, elapsed, first)
                if (force) repo.refresh(uid)
            }
            return true
        }
        try {
            while (true) {
                delay(1000)
                if (openedForComments && !interacted) continue
                val point = index.sample(list, header)
                if (point == null || SystemClock.elapsedRealtime() - lastActivity >= 90_000) {
                    endTicks = 0
                    continue
                }
                seconds++
                pending++
                if (list.isScrollInProgress) {
                    lastActivity = SystemClock.elapsedRealtime()
                    endTicks = 0
                    continue
                }
                if (interacted || lastPosition?.percent == 0) {
                    lastPosition = point
                    furthest = maxOf(furthest, point.percent)
                }
                endTicks = if (point.end && lastPosition?.percent == 100) endTicks + 1 else 0
                val finished = !completed && endTicks >= 2 && seconds >= minimum
                if (finished) completed = true
                if (finished || lastSaved != lastPosition || !visited || pending >= 20) persist(finished)
            }
        } finally {
            if (interacted && !list.isScrollInProgress) index.sample(list, header)?.let { lastPosition = it }
            if (!persist(true) && visited) repo.refresh(uid)
        }
    }

    val target = saved ?: return
    if (jump) LaunchedEffect(target) { delay(5000); saved = null }
    IgngTile(modifier = modifier.padding(horizontal = 16.dp), padding = PaddingValues(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (jump) "已回到上次阅读位置" else "上次读到 ${target.percent}%",
                Modifier.weight(1f), color = IgngTheme.colors.textPrimary, style = IgngTheme.type.caption)
            TextButton(onClick = {
                scope.launch {
                    if (jump) { list.scrollToItem(0); saved = null }
                    else { index.restore(list, header, target); jump = true }
                }
            }) { Text(if (jump) "回到开头" else "继续阅读", color = IgngTheme.colors.accent) }
            TextButton(onClick = { saved = null }) { Text("关闭", color = IgngTheme.colors.textSecondary) }
        }
    }
}
