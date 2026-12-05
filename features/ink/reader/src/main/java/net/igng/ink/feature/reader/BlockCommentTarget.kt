package net.igng.ink.feature.reader

import net.igng.ink.core.model.InkBodyBlockDto

/**
 * Paragraph (block) anchored comment surface, aligned with the Ink web reader.
 *
 * A text selection only locates the paragraph a comment belongs to; the comment itself is always
 * bound to the whole block, and the quote shown in the discussion drawer is the full paragraph
 * (`blockFullText` on the site). The selected slice is never used as the comment quote.
 */
internal const val BLOCK_COMMENT_TITLE_TEXT = "段落想法"
internal const val BLOCK_COMMENT_TITLE_IMAGE = "插图讨论"
internal const val BLOCK_COMMENT_IMAGE_FALLBACK = "正文插图"

internal fun blockCommentTitle(block: InkBodyBlockDto): String =
    if (block.type == "image") BLOCK_COMMENT_TITLE_IMAGE else BLOCK_COMMENT_TITLE_TEXT

/**
 * Full paragraph quote for the discussion drawer. Mirrors the site's `blockFullText`: text blocks
 * quote every run untrimmed-to-trimmed, image blocks fall back to caption, alt text, then a
 * generic label. Never truncated: truncation made readers unable to tell same-opening paragraphs
 * apart and diverged from the web drawer.
 */
internal fun blockCommentQuote(block: InkBodyBlockDto): String {
    if (block.type == "image") {
        return block.caption.cleanBlockText()
            ?: block.alt.cleanBlockText()
            ?: BLOCK_COMMENT_IMAGE_FALLBACK
    }
    return block.plainText().trim()
}

private fun String?.cleanBlockText(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
