package net.igng.bbs.feature.post

import net.igng.bbs.core.model.CommentDto
import org.junit.Assert.assertEquals
import org.junit.Test

class PostCommentsLocatorTest {

    @Test
    fun findCommentRootIndexMatchesTopLevelAndNestedReply() {
        val comments = listOf(
            CommentDto(
                id = "cmt_10",
                content = "root 1",
                replies = listOf(
                    CommentDto(id = "cmt_11", parentId = "cmt_10", content = "reply 1"),
                    CommentDto(id = "cmt_12", parentId = "cmt_10", content = "reply 2"),
                ),
            ),
            CommentDto(
                id = "cmt_20",
                content = "root 2",
            ),
        )

        assertEquals(0, findCommentRootIndex(comments, "cmt_10"))
        assertEquals(0, findCommentRootIndex(comments, "cmt_12"))
        assertEquals(1, findCommentRootIndex(comments, "cmt_20"))
        assertEquals(-1, findCommentRootIndex(comments, "cmt_999"))
    }
}
