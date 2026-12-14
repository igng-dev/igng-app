package net.igng.bbs.feature.creator

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatClear
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.FormatStrikethrough
import androidx.compose.material.icons.rounded.FormatUnderlined
import androidx.compose.material.icons.rounded.Highlight
import androidx.compose.material.icons.rounded.HorizontalRule
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardHide
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.Subscript
import androidx.compose.material.icons.rounded.Superscript
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.igng.core.designsystem.IgngButton
import net.igng.core.designsystem.IgngButtonStyle
import net.igng.core.designsystem.IgngDetailSheet
import net.igng.core.designsystem.IgngHapticKind
import net.igng.core.designsystem.IgngMotion
import net.igng.core.designsystem.IgngRadius
import net.igng.core.designsystem.IgngStroke
import net.igng.core.designsystem.IgngTagChip
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.IgngTone
import net.igng.core.designsystem.rememberIgngHaptics

@Composable
internal fun EditorAccessoryDock(
    selection: EditorSelectionState,
    activePanel: EditorAccessoryPanel,
    uploadingCount: Int,
    onTogglePanel: (EditorAccessoryPanel) -> Unit,
    onPickImages: () -> Unit,
    onExec: (String) -> Unit,
    onOpenLinkDialog: () -> Unit,
    onOpenTablePrompt: () -> Unit,
    onOpenVideoDialog: () -> Unit,
    onHideKeyboard: () -> Unit,
) {
    val colors = IgngTheme.colors
    val intensity = IgngTheme.motionIntensity
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    val dockBottomMod = if (imeVisible || activePanel != EditorAccessoryPanel.NONE) {
        Modifier
    } else {
        Modifier.navigationBarsPadding()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.tile)
            .then(dockBottomMod),
    ) {
        // Dynamic table contextual bar when cursor is inside a table
        AnimatedVisibility(
            visible = selection.isTable,
            enter = fadeIn(IgngMotion.microTween(intensity)) + expandVertically(),
            exit = fadeOut(IgngMotion.microTween(intensity)) + shrinkVertically(),
        ) {
            Column {
                HorizontalDivider(thickness = IgngStroke.hairline, color = colors.line)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.accentSoft)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "表格",
                        style = IgngTheme.type.meta.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.accent,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                    IgngTagChip("前插行", onClick = { onExec("addRowBefore") })
                    IgngTagChip("后插行", onClick = { onExec("addRowAfter") })
                    IgngTagChip("前插列", onClick = { onExec("addColumnBefore") })
                    IgngTagChip("后插列", onClick = { onExec("addColumnAfter") })
                    IgngTagChip("删行", tone = IgngTone.DANGER, onClick = { onExec("deleteRow") })
                    IgngTagChip("删列", tone = IgngTone.DANGER, onClick = { onExec("deleteColumn") })
                    IgngTagChip("删表", tone = IgngTone.DANGER, onClick = { onExec("deleteTable") })
                }
            }
        }

        HorizontalDivider(thickness = IgngStroke.hairline, color = colors.line)

        // Single-row compact accessory bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // Left fixed trio: [+] [Image] [Aa]
            ToolbarTextIconButton(
                label = null,
                icon = Icons.Rounded.Add,
                contentDescription = "插入块",
                selected = activePanel == EditorAccessoryPanel.INSERT,
                accentTint = true,
                onClick = {
                    onTogglePanel(
                        if (activePanel == EditorAccessoryPanel.INSERT) EditorAccessoryPanel.NONE
                        else EditorAccessoryPanel.INSERT,
                    )
                },
            )
            ToolbarTextIconButton(
                label = if (uploadingCount > 0) "$uploadingCount" else null,
                icon = Icons.Rounded.Image,
                contentDescription = "插入图片",
                selected = uploadingCount > 0,
                onClick = onPickImages,
            )
            ToolbarTextIconButton(
                label = "Aa",
                icon = null,
                contentDescription = "排版样式",
                selected = activePanel == EditorAccessoryPanel.STYLE || selection.headingLevel > 0,
                onClick = {
                    onTogglePanel(
                        if (activePanel == EditorAccessoryPanel.STYLE) EditorAccessoryPanel.NONE
                        else EditorAccessoryPanel.STYLE,
                    )
                },
            )

            Box(
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .width(1.dp)
                    .height(20.dp)
                    .background(colors.line),
            )

            // Center scrollable formatting strip
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ToolbarIconButton(
                    icon = Icons.Rounded.FormatBold,
                    contentDescription = "加粗",
                    selected = selection.isBold,
                    onClick = { onExec("bold") },
                )
                ToolbarIconButton(
                    icon = Icons.Rounded.FormatItalic,
                    contentDescription = "斜体",
                    selected = selection.isItalic,
                    onClick = { onExec("italic") },
                )
                ToolbarIconButton(
                    icon = Icons.Rounded.FormatUnderlined,
                    contentDescription = "下划线",
                    selected = selection.isUnderline,
                    onClick = { onExec("underline") },
                )
                ToolbarIconButton(
                    icon = Icons.Rounded.FormatStrikethrough,
                    contentDescription = "删除线",
                    selected = selection.isStrike,
                    onClick = { onExec("strike") },
                )
                ToolbarIconButton(
                    icon = Icons.Rounded.Highlight,
                    contentDescription = "高亮",
                    selected = selection.isHighlight,
                    onClick = { onExec("highlight") },
                )
                ToolbarIconButton(
                    icon = Icons.Rounded.Code,
                    contentDescription = "行内代码",
                    selected = selection.isCode,
                    onClick = { onExec("code") },
                )
                ToolbarIconButton(
                    icon = Icons.Rounded.Link,
                    contentDescription = "链接",
                    selected = selection.isLink,
                    onClick = onOpenLinkDialog,
                )
                ToolbarIconButton(
                    icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                    contentDescription = "无序列表",
                    selected = selection.isBulletList,
                    onClick = { onExec("bulletList") },
                )
                ToolbarIconButton(
                    icon = Icons.Rounded.FormatListNumbered,
                    contentDescription = "有序列表",
                    selected = selection.isOrderedList,
                    onClick = { onExec("orderedList") },
                )
                ToolbarIconButton(
                    icon = Icons.Rounded.CheckBox,
                    contentDescription = "待办清单",
                    selected = selection.isTaskList,
                    onClick = { onExec("taskList") },
                )
                ToolbarIconButton(
                    icon = Icons.Rounded.FormatQuote,
                    contentDescription = "引用块",
                    selected = selection.isBlockquote,
                    onClick = { onExec("blockquote") },
                )
                ToolbarIconButton(
                    icon = Icons.AutoMirrored.Rounded.Undo,
                    contentDescription = "撤销",
                    enabled = selection.canUndo,
                    onClick = { onExec("undo") },
                )
                ToolbarIconButton(
                    icon = Icons.AutoMirrored.Rounded.Redo,
                    contentDescription = "重做",
                    enabled = selection.canRedo,
                    onClick = { onExec("redo") },
                )
            }

            if (imeVisible || activePanel != EditorAccessoryPanel.NONE) {
                Box(
                    modifier = Modifier
                        .padding(horizontal = 3.dp)
                        .width(1.dp)
                        .height(20.dp)
                        .background(colors.line),
                )
                ToolbarIconButton(
                    icon = Icons.Rounded.KeyboardHide,
                    contentDescription = "收起面板或键盘",
                    onClick = onHideKeyboard,
                )
            }
        }

        // Keyboard-slot native panel ([Aa] Style or [+] Insert)
        AnimatedVisibility(
            visible = activePanel != EditorAccessoryPanel.NONE,
            enter = fadeIn(IgngMotion.microTween(intensity)) + expandVertically(),
            exit = fadeOut(IgngMotion.microTween(intensity)) + shrinkVertically(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.tileSoft)
                    .navigationBarsPadding(),
            ) {
                HorizontalDivider(thickness = IgngStroke.hairline, color = colors.line)
                when (activePanel) {
                    EditorAccessoryPanel.STYLE -> StyleAccessoryPanel(
                        selection = selection,
                        onExec = onExec,
                    )
                    EditorAccessoryPanel.INSERT -> InsertAccessoryPanel(
                        onPickImages = onPickImages,
                        onExec = { cmd ->
                            onExec(cmd)
                            onTogglePanel(EditorAccessoryPanel.NONE)
                        },
                        onOpenTablePrompt = {
                            onTogglePanel(EditorAccessoryPanel.NONE)
                            onOpenTablePrompt()
                        },
                        onOpenVideoDialog = {
                            onTogglePanel(EditorAccessoryPanel.NONE)
                            onOpenVideoDialog()
                        },
                        onOpenLinkDialog = {
                            onTogglePanel(EditorAccessoryPanel.NONE)
                            onOpenLinkDialog()
                        },
                    )
                    EditorAccessoryPanel.NONE -> Unit
                }
            }
        }
    }
}

@Composable
private fun StyleAccessoryPanel(
    selection: EditorSelectionState,
    onExec: (String) -> Unit,
) {
    val colors = IgngTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Row 1: Paragraph & Headings
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                Triple("正文", selection.isParagraph, "paragraph"),
                Triple("H1", selection.headingLevel == 1, "h1"),
                Triple("H2", selection.headingLevel == 2, "h2"),
                Triple("H3", selection.headingLevel == 3, "h3"),
                Triple("H4", selection.headingLevel == 4, "h4"),
            ).forEach { (label, active, cmd) ->
                PanelGridChip(
                    label = label,
                    selected = active,
                    onClick = { onExec(cmd) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Row 2: Inline Marks
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                Triple("加粗", selection.isBold, "bold"),
                Triple("斜体", selection.isItalic, "italic"),
                Triple("下划线", selection.isUnderline, "underline"),
                Triple("删除线", selection.isStrike, "strike"),
                Triple("代码", selection.isCode, "code"),
                Triple("高亮", selection.isHighlight, "highlight"),
            ).forEach { (label, active, cmd) ->
                PanelGridChip(
                    label = label,
                    selected = active,
                    onClick = { onExec(cmd) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Row 3: Alignment, Sub/Sup & Clear
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PanelIconChip(
                icon = Icons.AutoMirrored.Rounded.FormatAlignLeft,
                label = "左对齐",
                selected = selection.textAlign == "left",
                onClick = { onExec("alignLeft") },
                modifier = Modifier.weight(1f),
            )
            PanelIconChip(
                icon = Icons.Rounded.FormatAlignCenter,
                label = "居中",
                selected = selection.textAlign == "center",
                onClick = { onExec("alignCenter") },
                modifier = Modifier.weight(1f),
            )
            PanelIconChip(
                icon = Icons.AutoMirrored.Rounded.FormatAlignRight,
                label = "右对齐",
                selected = selection.textAlign == "right",
                onClick = { onExec("alignRight") },
                modifier = Modifier.weight(1f),
            )
            PanelIconChip(
                icon = Icons.Rounded.Subscript,
                label = "下标",
                selected = selection.isSubscript,
                onClick = { onExec("subscript") },
                modifier = Modifier.weight(1f),
            )
            PanelIconChip(
                icon = Icons.Rounded.Superscript,
                label = "上标",
                selected = selection.isSuperscript,
                onClick = { onExec("superscript") },
                modifier = Modifier.weight(1f),
            )
            PanelIconChip(
                icon = Icons.Rounded.FormatClear,
                label = "清除",
                selected = false,
                tintOverride = colors.danger,
                onClick = { onExec("clearFormat") },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun InsertAccessoryPanel(
    onPickImages: () -> Unit,
    onExec: (String) -> Unit,
    onOpenTablePrompt: () -> Unit,
    onOpenVideoDialog: () -> Unit,
    onOpenLinkDialog: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            InsertTileButton(
                icon = Icons.Rounded.Image,
                label = "多图相册",
                accent = true,
                onClick = onPickImages,
                modifier = Modifier.weight(1f),
            )
            InsertTileButton(
                icon = Icons.Rounded.DataObject,
                label = "代码块",
                onClick = { onExec("codeBlock") },
                modifier = Modifier.weight(1f),
            )
            InsertTileButton(
                icon = Icons.Rounded.TableChart,
                label = "表格",
                onClick = onOpenTablePrompt,
                modifier = Modifier.weight(1f),
            )
            InsertTileButton(
                icon = Icons.Rounded.OndemandVideo,
                label = "嵌入视频",
                onClick = onOpenVideoDialog,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            InsertTileButton(
                icon = Icons.Rounded.CheckBox,
                label = "待办清单",
                onClick = { onExec("taskList") },
                modifier = Modifier.weight(1f),
            )
            InsertTileButton(
                icon = Icons.Rounded.FormatQuote,
                label = "引用块",
                onClick = { onExec("blockquote") },
                modifier = Modifier.weight(1f),
            )
            InsertTileButton(
                icon = Icons.Rounded.HorizontalRule,
                label = "分割线",
                onClick = { onExec("horizontalRule") },
                modifier = Modifier.weight(1f),
            )
            InsertTileButton(
                icon = Icons.Rounded.Link,
                label = "超链接",
                onClick = onOpenLinkDialog,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ToolbarIconButton(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = IgngTheme.colors
    val haptic = rememberIgngHaptics()
    val bg = if (selected) colors.accentSoft else Color.Transparent
    val tint = when {
        !enabled -> colors.textMuted.copy(alpha = 0.4f)
        selected -> colors.accent
        else -> colors.textPrimary
    }
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .clickable(enabled = enabled) {
                haptic(IgngHapticKind.Tap)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(19.dp),
        )
    }
}

@Composable
private fun ToolbarTextIconButton(
    label: String?,
    icon: ImageVector?,
    contentDescription: String,
    selected: Boolean = false,
    accentTint: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = IgngTheme.colors
    val haptic = rememberIgngHaptics()
    val bg = when {
        selected -> colors.accentSoft
        accentTint -> colors.tileSoft
        else -> Color.Transparent
    }
    val tint = when {
        selected || accentTint -> colors.accent
        else -> colors.textPrimary
    }
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .clickable {
                haptic(IgngHapticKind.Tap)
                onClick()
            }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(19.dp),
            )
        }
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                style = IgngTheme.type.bodyMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                color = tint,
            )
        }
    }
}

@Composable
private fun PanelGridChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IgngTheme.colors
    val haptic = rememberIgngHaptics()
    Surface(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(IgngRadius.control))
            .clickable {
                haptic(IgngHapticKind.Tap)
                onClick()
            },
        shape = RoundedCornerShape(IgngRadius.control),
        color = if (selected) colors.accentSoft else colors.tile,
        border = BorderStroke(
            IgngStroke.hairline,
            if (selected) colors.accent.copy(alpha = 0.45f) else colors.line,
        ),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
            Text(
                text = label,
                style = IgngTheme.type.caption.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                color = if (selected) colors.accent else colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PanelIconChip(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tintOverride: Color? = null,
) {
    val colors = IgngTheme.colors
    val haptic = rememberIgngHaptics()
    val fg = tintOverride ?: if (selected) colors.accent else colors.textPrimary
    Surface(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(IgngRadius.control))
            .clickable {
                haptic(IgngHapticKind.Tap)
                onClick()
            },
        shape = RoundedCornerShape(IgngRadius.control),
        color = if (selected) colors.accentSoft else colors.tile,
        border = BorderStroke(
            IgngStroke.hairline,
            if (selected) colors.accent.copy(alpha = 0.45f) else colors.line,
        ),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 4.dp),
        ) {
            Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(16.dp))
            Text(
                text = label,
                style = IgngTheme.type.badge,
                color = fg,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun InsertTileButton(
    icon: ImageVector,
    label: String,
    accent: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IgngTheme.colors
    val haptic = rememberIgngHaptics()
    val fg = if (accent) colors.accent else colors.textPrimary
    Surface(
        modifier = modifier
            .height(60.dp)
            .clip(RoundedCornerShape(IgngRadius.card))
            .clickable {
                haptic(IgngHapticKind.Tap)
                onClick()
            },
        shape = RoundedCornerShape(IgngRadius.card),
        color = if (accent) colors.accentSoft else colors.tile,
        border = BorderStroke(
            IgngStroke.hairline,
            if (accent) colors.accent.copy(alpha = 0.35f) else colors.line,
        ),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(6.dp),
        ) {
            Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(20.dp))
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                style = IgngTheme.type.badge.copy(fontWeight = FontWeight.Medium),
                color = fg,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun LinkEditorDialog(
    initialText: String,
    initialHref: String,
    clipboardUrl: String?,
    isExistingLink: Boolean,
    onConfirm: (href: String, text: String) -> Unit,
    onRemoveLink: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IgngTheme.colors
    var text by remember(initialText) { mutableStateOf(initialText) }
    var href by remember(initialHref) { mutableStateOf(initialHref) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.tile,
        shape = IgngTheme.radii.lg,
        title = { Text(if (isExistingLink) "编辑超链接" else "插入超链接", style = IgngTheme.type.sectionTitle, color = colors.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("显示文本（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = href,
                    onValueChange = {
                        href = it
                        errorText = null
                    },
                    label = { Text("链接地址（https://...）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (clipboardUrl != null && href.isBlank()) {
                    IgngTagChip(
                        text = "粘贴剪贴板链接",
                        tone = IgngTone.ACCENT,
                        onClick = { href = clipboardUrl },
                    )
                }
                if (errorText != null) {
                    Text(errorText!!, style = IgngTheme.type.caption, color = colors.danger)
                }
                if (isExistingLink) {
                    IgngButton(
                        text = "移除当前链接",
                        style = IgngButtonStyle.Danger,
                        icon = Icons.Rounded.LinkOff,
                        compact = true,
                        onClick = onRemoveLink,
                    )
                }
            }
        },
        confirmButton = {
            IgngButton(
                text = "确定",
                compact = true,
                onClick = {
                    val clean = sanitizeHttpUrlOrNull(href)
                    if (clean == null) {
                        errorText = "请输入以 http:// 或 https:// 开头的有效地址"
                    } else {
                        onConfirm(clean, text.trim())
                    }
                },
            )
        },
        dismissButton = {
            IgngButton(text = "取消", style = IgngButtonStyle.Secondary, compact = true, onClick = onDismiss)
        },
    )
}

@Composable
internal fun TableSizeDialog(
    onConfirm: (rows: Int, cols: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IgngTheme.colors
    var rows by remember { mutableStateOf("3") }
    var cols by remember { mutableStateOf("3") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.tile,
        shape = IgngTheme.radii.lg,
        title = { Text("插入表格", style = IgngTheme.type.sectionTitle, color = colors.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = rows,
                        onValueChange = { rows = it.filter(Char::isDigit).take(2) },
                        label = { Text("行数（2–12）") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = cols,
                        onValueChange = { cols = it.filter(Char::isDigit).take(1) },
                        label = { Text("列数（2–8）") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text("含表头行；创建后点击任意单元格可在键盘上方增删行列。", style = IgngTheme.type.caption, color = colors.textSecondary)
            }
        },
        confirmButton = {
            IgngButton(
                text = "插入",
                compact = true,
                onClick = {
                    val r = (rows.toIntOrNull() ?: 3).coerceIn(2, 12)
                    val c = (cols.toIntOrNull() ?: 3).coerceIn(2, 8)
                    onConfirm(r, c)
                },
            )
        },
        dismissButton = {
            IgngButton(text = "取消", style = IgngButtonStyle.Secondary, compact = true, onClick = onDismiss)
        },
    )
}

@Composable
internal fun VideoEmbedDialog(
    initialSrc: String,
    initialTitle: String,
    isEditing: Boolean,
    onConfirm: (src: String, title: String) -> Unit,
    onDelete: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val colors = IgngTheme.colors
    var src by remember(initialSrc) { mutableStateOf(initialSrc) }
    var title by remember(initialTitle) { mutableStateOf(initialTitle) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.tile,
        shape = IgngTheme.radii.lg,
        title = { Text(if (isEditing) "编辑嵌入视频" else "嵌入视频", style = IgngTheme.type.sectionTitle, color = colors.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = src,
                    onValueChange = {
                        src = it
                        errorText = null
                    },
                    label = { Text("嵌入地址（https://...）") },
                    placeholder = { Text("https://player.bilibili.com/player.html?...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("视频标题（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (errorText != null) {
                    Text(errorText!!, style = IgngTheme.type.caption, color = colors.danger)
                }
                if (isEditing && onDelete != null) {
                    IgngButton(
                        text = "删除视频卡片",
                        style = IgngButtonStyle.Danger,
                        icon = Icons.Rounded.DeleteOutline,
                        compact = true,
                        onClick = onDelete,
                    )
                }
            }
        },
        confirmButton = {
            IgngButton(
                text = if (isEditing) "更新" else "插入",
                compact = true,
                onClick = {
                    val clean = sanitizeHttpUrlOrNull(src)
                    if (clean == null) {
                        errorText = "请输入以 https:// 或 http:// 开头的嵌入链接"
                    } else {
                        onConfirm(clean, title.trim())
                    }
                },
            )
        },
        dismissButton = {
            IgngButton(text = "取消", style = IgngButtonStyle.Secondary, compact = true, onClick = onDismiss)
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ImageNodeSheet(
    payload: TappedImagePayload,
    pendingUpload: PendingImageUpload?,
    onSaveMeta: (alt: String, align: String) -> Unit,
    onReplaceImage: () -> Unit,
    onRetryUpload: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IgngTheme.colors
    var alt by remember(payload) { mutableStateOf(payload.alt) }
    var align by remember(payload) { mutableStateOf(payload.align.ifBlank { "center" }) }

    IgngDetailSheet(
        onDismiss = onDismiss,
        title = if (payload.uploadFailed) "图片上传失败" else "图片设置",
        scrollable = true,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (payload.uploadFailed && pendingUpload != null) {
                Text(
                    text = pendingUpload.errorMessage ?: "请检查网络或图片大小后重试。",
                    style = IgngTheme.type.caption,
                    color = colors.danger,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    IgngButton(
                        text = "重新上传",
                        onClick = onRetryUpload,
                        modifier = Modifier.weight(1f),
                    )
                    IgngButton(
                        text = "移除占位",
                        style = IgngButtonStyle.Danger,
                        onClick = onDelete,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else if (payload.uploadId.isNotBlank()) {
                Text("图片正在上传至云端，请稍候…", style = IgngTheme.type.body, color = colors.textSecondary)
            } else {
                OutlinedTextField(
                    value = alt,
                    onValueChange = { alt = it },
                    label = { Text("图注说明（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("对齐方式", style = IgngTheme.type.caption.copy(fontWeight = FontWeight.Medium), color = colors.textSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("left" to "居左", "center" to "居中", "right" to "居右").forEach { (key, label) ->
                        IgngTagChip(
                            text = label,
                            selected = align == key,
                            onClick = { align = key },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    IgngButton(
                        text = "替换图片",
                        style = IgngButtonStyle.Secondary,
                        onClick = onReplaceImage,
                        modifier = Modifier.weight(1f),
                    )
                    IgngButton(
                        text = "删除图片",
                        style = IgngButtonStyle.Danger,
                        onClick = onDelete,
                        modifier = Modifier.weight(1f),
                    )
                }
                IgngButton(
                    text = "应用图注与对齐",
                    onClick = { onSaveMeta(alt.trim(), align) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CodeLanguageSheet(
    initialLanguage: String,
    onSelect: (String) -> Unit,
    onDeleteBlock: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IgngTheme.colors
    var custom by remember(initialLanguage) { mutableStateOf(initialLanguage) }
    val presets = remember {
        listOf(
            "plaintext", "kotlin", "java", "javascript", "typescript",
            "python", "go", "rust", "bash", "json", "yaml", "sql", "xml", "css", "markdown", "diff",
        )
    }

    IgngDetailSheet(
        onDismiss = onDismiss,
        title = "代码块语言",
        scrollable = true,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { lang ->
                    IgngTagChip(
                        text = lang,
                        selected = initialLanguage.equals(lang, ignoreCase = true) || (lang == "plaintext" && initialLanguage.isBlank()),
                        onClick = { onSelect(lang) },
                    )
                }
            }
            OutlinedTextField(
                value = custom,
                onValueChange = { custom = it },
                label = { Text("自定义语言标识") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                IgngButton(
                    text = "删除代码块",
                    style = IgngButtonStyle.Danger,
                    onClick = onDeleteBlock,
                    modifier = Modifier.weight(1f),
                )
                IgngButton(
                    text = "应用",
                    onClick = { onSelect(custom.trim().ifBlank { "plaintext" }) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
