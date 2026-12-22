package net.igng.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass

object IgngContentWidths {
    val Reading = 720.dp
    val Form = 600.dp
    val Feed = 760.dp
    val Dashboard = 1440.dp
    val Editor = 820.dp
}

fun Modifier.igngContentWidth(maxWidth: Dp): Modifier =
    fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = maxWidth).fillMaxWidth()

enum class IgngNavigation(val startWidth: Dp, val hasDock: Boolean = false) {
    None(0.dp), Dock(0.dp, true), Pill(0.dp, true), Rail(80.dp), Sidebar(240.dp),
}

enum class IgngWindowClass(val navigation: IgngNavigation, val margin: Dp, val gap: Dp) {
    Compact(IgngNavigation.Dock, 16.dp, 12.dp),
    Medium(IgngNavigation.Pill, 24.dp, 16.dp),
    Expanded(IgngNavigation.Rail, 24.dp, 20.dp),
    Large(IgngNavigation.Sidebar, 32.dp, 24.dp),
}

internal fun windowClass(minWidthDp: Int) = when {
    // Adaptive 1.2 exposes the Large lower bound via minWidthDp, but window-core 1.4 has no named constant.
    minWidthDp >= 1200 -> IgngWindowClass.Large
    minWidthDp >= WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND -> IgngWindowClass.Expanded
    minWidthDp >= WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND -> IgngWindowClass.Medium
    else -> IgngWindowClass.Compact
}

@Immutable
data class IgngWindow(
    val width: Dp,
    val height: Dp,
    val sizeClass: IgngWindowClass,
    val horizontalInsets: Dp,
    val navigationVisible: Boolean,
    val fontScale: Float,
    val foldPadding: PaddingValues = PaddingValues(0.dp),
) {
    val navigation = if (navigationVisible) sizeClass.navigation else IgngNavigation.None
    val margin = sizeClass.margin
    val gap = sizeClass.gap
    val contentWidth = (width - horizontalInsets - navigation.startWidth - margin * 2).coerceAtLeast(0.dp)

    // The list and detail share one width budget. Never resize chrome to force a split.
    val listWidth: Dp? = if (height >= 480.dp && contentWidth >= 300.dp + gap + 440.dp && fontScale < 2f) {
        (contentWidth * 0.34f).coerceIn(300.dp, minOf(400.dp, contentWidth - gap - 440.dp))
    } else null

    val dockHeight = 58.dp + (14.dp * fontScale - 20.dp).coerceAtLeast(0.dp)

    fun bottomPadding(systemBottom: Dp, revealingDock: Boolean = false): Dp {
        val dock = navigation.hasDock || (revealingDock && sizeClass.navigation.hasDock)
        return systemBottom + if (dock) dockHeight + 4.dp else 0.dp
    }
}

val LocalIgngWindow = compositionLocalOf {
    IgngWindow(0.dp, 0.dp, IgngWindowClass.Compact, 0.dp, false, 1f)
}

// Use one uninterrupted region until individual surfaces support hinge-separated panes.
internal fun foldInsets(extent: Dp, start: Dp, end: Dp): Pair<Dp, Dp> =
    if (start >= extent - end) 0.dp to (extent - start) else end to 0.dp

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun IgngAdaptiveScaffold(
    items: List<IgngNavTabItem>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    snackbarHostState: SnackbarHostState,
    overlays: @Composable BoxScope.() -> Unit,
    content: @Composable () -> Unit,
) {
    val adaptive = currentWindowAdaptiveInfo(supportLargeAndXLargeWidth = true)
    val directive = calculatePaneScaffoldDirective(adaptive)
    val density = LocalDensity.current
    val size = LocalWindowInfo.current.containerDpSize
    val vertical = directive.excludedBounds.firstOrNull()
    val horizontal = adaptive.windowPosture.hingeList.firstOrNull {
        !it.isVertical && (it.isSeparating || it.isOccluding)
    }?.bounds
    val (left, right) = with(density) {
        vertical?.let { foldInsets(size.width, it.left.toDp(), it.right.toDp()) } ?: (0.dp to 0.dp)
    }
    val (top, bottom) = with(density) {
        horizontal?.let { foldInsets(size.height, it.top.toDp(), it.bottom.toDp()) } ?: (0.dp to 0.dp)
    }
    val safe = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    val insets = safe.asPaddingValues()
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    val safeLeft = insets.calculateLeftPadding(direction)
    val safeRight = insets.calculateRightPadding(direction)
    val width = size.width - left - right
    val window = IgngWindow(
        width = width,
        height = size.height - top - bottom,
        sizeClass = windowClass(if (vertical == null) adaptive.windowSizeClass.minWidthDp else width.value.toInt()),
        horizontalInsets = (safeLeft - left).coerceAtLeast(0.dp) + (safeRight - right).coerceAtLeast(0.dp),
        navigationVisible = selectedId != null,
        fontScale = density.fontScale,
        foldPadding = PaddingValues.Absolute(left, top, right, bottom),
    )
    val nav = window.navigation
    val systemBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val predictive = LocalIgngPredictiveBackState.current
    val revealingDock = predictive?.willRevealDock == true && predictive.phase != IgngPredictiveBackPhase.Idle
    val clearance = PaddingValues(bottom = window.bottomPadding(
        systemBottom = if (bottom > 0.dp) 0.dp else systemBottom,
        revealingDock = revealingDock,
    ))

    CompositionLocalProvider(
        LocalIgngWindow provides window,
        LocalIgngDockBottomPadding provides clearance,
    ) {
        // Bubble shortcuts after focused controls so editors can consume their own keys first.
        IgngAmbientCanvas(modifier = Modifier.onKeyEvent { event ->
            if (selectedId == null || !event.isCtrlPressed || event.type != KeyEventType.KeyUp) {
                return@onKeyEvent false
            }
            val index = when (event.key) {
                Key.One -> 0
                Key.Two -> 1
                Key.Three -> 2
                Key.Four -> 3
                else -> return@onKeyEvent false
            }
            val tab = items.getOrNull(index) ?: return@onKeyEvent false
            if (tab.id != selectedId) onSelect(tab.id)
            true
        }) {
            val bounds = PaddingValues.Absolute(maxOf(left, safeLeft), top, maxOf(right, safeRight), bottom)
            Row(Modifier.fillMaxSize().padding(bounds).consumeWindowInsets(bounds)) {
                if (nav.startWidth > 0.dp) {
                    SideNavigation(nav, items, selectedId, onSelect)
                }
                // Keep the host at the same composition site across all resize transitions.
                Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                    content()
                    if (window.sizeClass.navigation.hasDock) {
                        val pill = window.sizeClass == IgngWindowClass.Medium
                        IgngDockHost(
                            visible = nav.hasDock,
                            items = items,
                            selectedId = selectedId,
                            onSelect = onSelect,
                            modifier = Modifier.align(Alignment.BottomCenter).then(
                                if (pill) Modifier.widthIn(max = 480.dp).navigationBarsPadding()
                                    .padding(bottom = 3.dp).clip(CircleShape) else Modifier,
                            ),
                        )
                    }
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .padding(bottom = clearance.calculateBottomPadding() + 8.dp),
                    )
                }
            }
            overlays()
        }
    }
}

@Composable
private fun SideNavigation(
    nav: IgngNavigation,
    items: List<IgngNavTabItem>,
    selectedId: String?,
    onSelect: (String) -> Unit,
) {
    val colors = IgngTheme.colors
    val haptic = rememberIgngHaptics()
    val rail = nav == IgngNavigation.Rail
    Row(Modifier.width(nav.startWidth).fillMaxHeight().background(colors.glassBar)) {
        Column(
            modifier = Modifier.weight(1f).fillMaxHeight()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
                .verticalScroll(rememberScrollState()).selectableGroup()
                .padding(horizontal = if (rail) 6.dp else 12.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items.forEach { item ->
                val selected = item.id == selectedId
                val tint = if (selected) colors.accent else colors.textSecondary
                val cell = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(IgngRadius.control))
                    .background(if (selected) colors.accentSoft else colors.glassBar)
                    .selectable(selected, role = Role.Tab) {
                        if (!selected) {
                            haptic(IgngHapticKind.Tick)
                            onSelect(item.id)
                        }
                    }.padding(vertical = 10.dp)
                val icon = @Composable {
                    Box {
                        Icon(if (selected) item.icon else item.unselectedIcon, null, tint = tint)
                        if (item.badgeCount > 0) {
                            Box(Modifier.align(Alignment.TopEnd).size(7.dp).background(colors.danger, CircleShape))
                        }
                    }
                }
                if (rail) {
                    Column(cell, horizontalAlignment = Alignment.CenterHorizontally) {
                        icon()
                        Text(item.label, style = IgngTheme.type.caption, color = tint, textAlign = TextAlign.Center)
                    }
                } else {
                    Row(
                        cell.padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        icon()
                        Text(item.label, style = IgngTheme.type.body, color = tint)
                    }
                }
            }
        }
        Box(Modifier.fillMaxHeight().width(IgngStroke.hairline).background(colors.line))
    }
}
