package net.igng.ink.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import kotlinx.coroutines.launch
import net.igng.core.designsystem.IgngConfirmDialog
import net.igng.ink.core.model.InkWorkDetailDto
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import net.igng.core.designsystem.IgngPrimaryButton
import net.igng.core.designsystem.IgngSecondaryButton
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTile
import net.igng.core.network.ApiResult
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.model.InkMediaDeliveryDto
import net.igng.ink.core.model.InkSupplementalWarningDto

/** A read has a viewer and a lifetime. Confirmed payloads and challenges never enter saved state. */
class InkReadingVisit<T> {
    var data by mutableStateOf<T?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var request by mutableIntStateOf(0)
        private set
    private var loading by mutableStateOf(true)
    val isInitialLoading get() = loading && data == null
    val isUserRefreshing get() = loading && data != null

    fun refresh() { request++ }

    fun showLocal(value: T) {
        if (request == 0 && loading) data = value
    }

    suspend fun load(fetch: suspend () -> ApiResult<T>) {
        error = null
        loading = true
        when (val result = fetch()) {
            is ApiResult.Success -> data = result.data
            is ApiResult.Failure -> {
                data = null
                error = result.error.message
            }
        }
        loading = false
    }
}

@Composable
fun <T> rememberInkReadingVisit(
    container: InkAppContainer,
    key: String,
    enabled: Boolean = true,
    fetch: suspend InkReadingVisit<T>.() -> ApiResult<T>,
): InkReadingVisit<T> {
    val stamp by container.swrCache.sessionStamp.collectAsState()
    val visit = remember(key, stamp, enabled) { InkReadingVisit<T>() }
    LaunchedEffect(visit, visit.request) { if (enabled) visit.load { visit.fetch() } }
    return visit
}

class InkShelfAction(val busy: Boolean, val toggle: () -> Unit)

@Composable
fun rememberInkShelfAction(
    container: InkAppContainer,
    work: InkWorkDetailDto?,
    signedIn: Boolean,
    onRequireLogin: () -> Unit,
    onShowMessage: (String) -> Unit,
    reload: () -> Unit,
): InkShelfAction {
    val stamp by container.swrCache.sessionStamp.collectAsState()
    val scope = rememberCoroutineScope()
    var confirming by remember(work, stamp) { mutableStateOf(false) }
    var busy by remember(work, stamp) { mutableStateOf(false) }
    fun submit(confirmed: Boolean) {
        if (work == null || busy || stamp != container.swrCache.sessionStamp.value) return
        busy = true
        scope.launch {
            try {
                when (val result = container.libraryRepository.setFavorite(work.id, !work.favorite, confirmed)) {
                    is ApiResult.Success -> {
                        onShowMessage(if (result.data.favorite) "已加入书架" else "已移出书架")
                        // Re-fetch the server's cover, chapter and offline decisions together.
                        reload()
                    }
                    is ApiResult.Failure -> {
                        onShowMessage(result.error.message)
                        if (result.error.statusCode == 409) reload()
                    }
                }
            } finally {
                busy = false
            }
        }
    }
    if (confirming) {
        IgngConfirmDialog(
            title = "将限制查看的作品加入书架？",
            message = "作品可能含敏感或尚未审核的内容。加入后，封面、正文和附图中的受限内容将直接显示，移出书架后恢复提示。",
            confirmLabel = "确认加入",
            onConfirm = { confirming = false; submit(true) },
            onDismiss = { confirming = false },
        )
    }
    return InkShelfAction(busy) {
        when {
            !signedIn -> onRequireLogin()
            work?.needsShelfConfirmation == true -> confirming = true
            else -> submit(false)
        }
    }
}

@Composable
fun InkWorkWarning(
    container: InkAppContainer,
    work: InkWorkDetailDto,
    signedIn: Boolean,
    onRequireLogin: () -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit,
    reload: () -> Unit,
) {
    val shelf = rememberInkShelfAction(container, work, signedIn, onRequireLogin, onShowMessage, reload)
    Column(
        Modifier.fillMaxWidth().statusBarsPadding().verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (work.coverDelivery != null) {
            InkCoverArt(
                coverUrl = work.coverUrl, title = work.title, isGallery = work.isGallery,
                endpoints = container.endpoints, modifier = Modifier.size(120.dp, 160.dp),
                workId = work.id, coverDelivery = work.coverDelivery,
            )
        }
        InkReadingWarning(container, work.id, work.warningChallenge, work.warningMessage, onBack, reload)
        if (!work.favorite) {
            IgngSecondaryButton(
                text = if (shelf.busy) "正在加入…" else "加入书架",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                onClick = shelf.toggle,
            )
        }
    }
}

@Composable
fun InkReadingWarning(
    container: InkAppContainer,
    workId: Int,
    challenge: String?,
    message: String?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    subject: String = "",
    webURL: String = container.endpoints.workWebUrl(workId),
) {
    val browser = LocalUriHandler.current
    Box(Modifier.padding(20.dp)) {
        IgngTile(Modifier.fillMaxWidth()) {
            Text("限制查看", style = IgngTheme.type.sectionTitle, color = IgngTheme.colors.warning)
            Text(
                message ?: "这篇内容及其附图可能包含敏感或尚未审核的内容。继续后会在本次阅读中显示。",
                modifier = Modifier.padding(vertical = 14.dp),
                style = IgngTheme.type.body,
            )
            IgngPrimaryButton(
                text = if (challenge.isNullOrBlank()) "前往网页" else "继续阅读",
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (container.workRepository.confirmReading(workId, challenge, subject)) onRetry()
                    else browser.openUri(webURL)
                },
            )
            IgngSecondaryButton(text = "返回", modifier = Modifier.fillMaxWidth(), onClick = onBack)
        }
    }
}

/** A warning for one card or picture never blocks the surrounding text. */
@Composable
fun InkAdditionalWarnings(
    container: InkAppContainer,
    workId: Int,
    media: Map<String, InkMediaDeliveryDto>,
    supplemental: List<InkSupplementalWarningDto> = emptyList(),
    onRetry: () -> Unit,
) {
    val pictures = remember(media) { media.filterValues { it.display == "WARN_IMAGE" } }
    if (pictures.isEmpty() && supplemental.isEmpty()) return
    var expanded by remember(pictures, supplemental) { mutableStateOf(false) }
    val browser = LocalUriHandler.current
    fun confirm(challenge: String?, subject: String) {
        expanded = false
        if (container.workRepository.confirmReading(workId, challenge, subject)) onRetry()
        else browser.openUri(container.endpoints.workWebUrl(workId))
    }
    Box {
        IgngSecondaryButton(
            text = if (supplemental.isEmpty()) "图片限制查看" else "部分资料限制查看",
            onClick = { expanded = true },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            supplemental.forEach { entry ->
                DropdownMenuItem(
                    text = { Text("确认查看受限资料 · " + (entry.name ?: entry.kind ?: "角色与设定")) },
                    onClick = { confirm(entry.warningChallenge, "supplement:" + entry.id) },
                )
            }
            pictures.entries.forEachIndexed { index, (id, picture) ->
                DropdownMenuItem(
                    text = { Text("确认查看受限图片 " + (index + 1)) },
                    onClick = { confirm(picture.warningChallenge, "picture:" + id) },
                )
            }
        }
    }
}
