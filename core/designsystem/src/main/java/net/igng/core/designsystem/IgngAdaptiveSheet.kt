package net.igng.core.designsystem

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

enum class IgngSheetPresentation { Side, Center }

internal fun IgngWindow.useWideSheet() = sizeClass >= IgngWindowClass.Expanded && height >= 480.dp

internal fun IgngWindow.hasFoldPadding() = foldPadding.run {
    calculateLeftPadding(LayoutDirection.Ltr) > 0.dp || calculateRightPadding(LayoutDirection.Ltr) > 0.dp ||
        calculateTopPadding() > 0.dp || calculateBottomPadding() > 0.dp
}

private fun IgngWindow.modalPane() = Modifier.padding(foldPadding).consumeWindowInsets(foldPadding)

/**
 * Presents one modal task. Keep task state above this boundary so resize only replaces the window.
 * The content owns its close button, scroll container and fixed bottom actions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IgngAdaptiveSheet(
    onDismiss: () -> Unit,
    widePresentation: IgngSheetPresentation,
    sheetGesturesEnabled: Boolean = true,
    dragHandleColor: Color? = null,
    contentWindowInsets: @Composable () -> WindowInsets = { BottomSheetDefaults.windowInsets },
    content: @Composable (wide: Boolean, close: () -> Unit) -> Unit,
) {
    val window = LocalIgngWindow.current
    val colors = IgngTheme.colors
    if (!window.useWideSheet()) {
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        val folded = window.hasFoldPadding()
        ModalBottomSheet(
            // Constrain to the active fold region before applying the regular sheet width cap.
            modifier = if (folded) window.modalPane().igngContentWidth(BottomSheetDefaults.SheetMaxWidth) else Modifier,
            sheetMaxWidth = if (folded) Dp.Unspecified else BottomSheetDefaults.SheetMaxWidth,
            onDismissRequest = onDismiss,
            sheetState = state,
            sheetGesturesEnabled = sheetGesturesEnabled,
            dragHandle = if (sheetGesturesEnabled) {
                {
                    if (dragHandleColor == null) BottomSheetDefaults.DragHandle()
                    else BottomSheetDefaults.DragHandle(color = dragHandleColor)
                }
            } else null,
            containerColor = colors.tile,
            contentColor = colors.textPrimary,
            scrimColor = colors.scrim,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            contentWindowInsets = contentWindowInsets,
        ) {
            content(false) {
                scope.launch {
                    state.hide()
                    if (!state.isVisible) onDismiss()
                }
            }
        }
        return
    }

    IgngModalSurface(onDismiss, widePresentation) {
        content(true, onDismiss)
    }
}

// Both presentations use a separate modal window for Back, focus containment and restoration.
@Composable
internal fun IgngModalSurface(
    onDismiss: () -> Unit,
    presentation: IgngSheetPresentation,
    content: @Composable () -> Unit,
) {
    val window = LocalIgngWindow.current
    val colors = IgngTheme.colors
    val side = presentation == IgngSheetPresentation.Side
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onKeyEvent {
                    if (it.key != Key.Escape) return@onKeyEvent false
                    if (it.type == KeyEventType.KeyUp) onDismiss()
                    true
                },
        ) {
            // The dialog window fills the screen. Only taps outside the Surface dismiss it.
            Box(Modifier.matchParentSize().pointerInput(onDismiss) { detectTapGestures { onDismiss() } })
            Box(
                modifier = window.modalPane().fillMaxSize().safeDrawingPadding().padding(if (side) 0.dp else window.margin),
                contentAlignment = if (side) Alignment.CenterEnd else Alignment.Center,
            ) {
                Surface(
                    modifier = if (side) {
                        Modifier.width((window.width * 0.4f).coerceIn(360.dp, 480.dp)).fillMaxHeight()
                    } else {
                        Modifier.width(480.dp)
                    },
                    color = colors.tile,
                    contentColor = colors.textPrimary,
                    shape = if (side) RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp) else IgngTheme.radii.lg,
                    content = content,
                )
            }
        }
    }
}
