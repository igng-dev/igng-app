package net.igng.mcstatus.common

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import net.igng.core.designsystem.*

@Composable
fun McChoices(options: Map<String, String>, selected: String, onChange: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (key, title) ->
            IgngButton(
                title, onClick = { onChange(key) }, compact = true,
                style = if (key == selected) IgngButtonStyle.Primary else IgngButtonStyle.Secondary,
            )
        }
    }
}

@Composable
fun McCaption(text: String) {
    Text(text, style = IgngTheme.type.caption, color = IgngTheme.colors.textSecondary)
}

@Composable
fun McHeading(text: String) {
    Text(text, style = IgngTheme.type.cardTitle, color = IgngTheme.colors.textPrimary)
}

@Composable
fun McPages(page: Int, pages: Int, total: Int, onPage: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        IgngButton("上一页", { onPage(page - 1) }, compact = true, enabled = page > 1, style = IgngButtonStyle.Secondary)
        McCaption("$page / ${pages.coerceAtLeast(1)} · 共 $total 条")
        IgngButton("下一页", { onPage(page + 1) }, compact = true, enabled = page < pages)
    }
}

/** Responses are scoped to one request. A replaced filter never displays the previous results. */
@Composable
fun <T : Any> McLoad(
    request: Any,
    load: suspend () -> T,
    content: @Composable (T) -> Unit,
) {
    var retry by remember(request) { mutableIntStateOf(0) }
    var result by remember(request, retry) { mutableStateOf<Result<T>?>(null) }
    LaunchedEffect(request, retry) {
        result = try {
            Result.success(load())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    val current = result
    when {
        current == null -> IgngSkeletonRows(3)
        current.isFailure -> IgngStateBlock(
            "读取失败", current.exceptionOrNull()?.message, isError = true,
            actionLabel = "重试", onAction = { retry++ },
        )
        else -> content(current.getOrThrow())
    }
}
