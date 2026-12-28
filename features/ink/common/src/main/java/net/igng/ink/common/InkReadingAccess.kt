package net.igng.ink.common

import androidx.compose.foundation.layout.Box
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
    fetch: suspend () -> ApiResult<T>,
): InkReadingVisit<T> {
    val stamp by container.swrCache.sessionStamp.collectAsState()
    val visit = remember(key, stamp, enabled) { InkReadingVisit<T>() }
    LaunchedEffect(visit, visit.request) { if (enabled) visit.load(fetch) }
    return visit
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
