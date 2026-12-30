package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.core.chat.ReplyMedia
import dev.hermeskotlin.core.chat.ReplyPart
import dev.hermeskotlin.core.chat.extractReplyContent
import kotlin.test.Test
import kotlin.test.assertEquals

class ReplyFlowBlocksTest {
    @Test
    fun blocksFollowTheReplyAndGroupOnlyConsecutivePictures() {
        val blocks = extractReplyContent(
            "First\nMEDIA:/tmp/a.png\nMEDIA:/tmp/b.png\nSecond\n::preview{file=\"/tmp/chart.html\"}\nMEDIA:/tmp/c.png\nThird",
        ).parts
        assertEquals(
            listOf(
                ReplyPart.Prose("First"),
                ReplyPart.Media(
                    listOf(
                        ReplyMedia("/tmp/a.png", "a.png", isImage = true),
                        ReplyMedia("/tmp/b.png", "b.png", isImage = true),
                    ),
                ),
                ReplyPart.Prose("Second"),
                ReplyPart.Media(listOf(ReplyMedia("/tmp/chart.html", "chart.html", isImage = false, preview = true))),
                ReplyPart.Media(listOf(ReplyMedia("/tmp/c.png", "c.png", isImage = true))),
                ReplyPart.Prose("Third"),
            ),
            blocks,
        )
    }

    @Test
    fun picturesSeparatedByTextStayInTheirOwnPlaces() {
        val blocks = extractReplyContent("MEDIA:/tmp/a.png\nBetween\n![B](/tmp/b.png)").parts
        assertEquals(
            listOf(
                ReplyPart.Media(listOf(ReplyMedia("/tmp/a.png", "a.png", isImage = true))),
                ReplyPart.Prose("Between"),
                ReplyPart.Media(listOf(ReplyMedia("/tmp/b.png", "b.png", isImage = true))),
            ),
            blocks,
        )
    }
}
