package net.igng.bbs.feature.feed

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.igng.core.designsystem.IgngTheme

val LocalSelectedPostId = compositionLocalOf<String?> { null }

@Composable
internal fun Modifier.postSelection(postId: String): Modifier {
    if (postId != LocalSelectedPostId.current) return this
    val accent = IgngTheme.colors.accent
    return semantics { selected = true }.drawWithContent {
        drawContent()
        drawRect(accent.copy(alpha = 0.08f))
        drawRect(accent, size = Size(3.dp.toPx(), size.height))
    }
}
