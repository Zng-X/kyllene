package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.media.replyWebLinks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReplyMediaTest {

    @Test
    fun markdownImagesAndMediaTokensBecomeMedia() {
        val (text, media) = extractReplyMedia(
            """
            Yes, I rendered the full CV as a PNG:

            ![CV page 1](/opt/data/attachments/CV_page_1.png)

            The report is at MEDIA:/opt/data/out/report.xlsx. And again MEDIA:/opt/data/attachments/CV_page_1.png
            """.trimIndent(),
        )
        assertEquals(
            "Yes, I rendered the full CV as a PNG:\n\nThe report is at. And again",
            text,
        )
        assertEquals(listOf("CV_page_1.png", "report.xlsx"), media.map { it.name })
        assertTrue(media[0].isImage && media[0].onGateway)
        assertFalse(media[1].isImage)
        assertEquals("/opt/data/out/report.xlsx", media[1].gatewayPath)
    }

    @Test
    fun imagesKeepDeliveryOrderAcrossMarkdownAndMediaTokens() {
        val (_, media) = extractReplyMedia(
            "`MEDIA:/tmp/mountains.jpg`\nMEDIA:/tmp/coast.png\n" +
                "::preview{file=\"/tmp/chart.html\"}\n![Mountains](/tmp/mountains.jpg)\nMEDIA:/tmp/coast.png",
        )
        assertEquals(listOf("coast.png", "mountains.jpg"), media.filter { it.isImage }.map { it.name })
        assertEquals("chart.html", media.single { it.preview }.name)
    }

    @Test
    fun aMediaImageImmediatelyBeforeMarkdownStillComesFirst() {
        val (_, media) = extractReplyMedia("MEDIA:/tmp/first.jpg.![Second](/tmp/second.jpg)")
        assertEquals(listOf("first.jpg", "second.jpg"), media.map { it.name })
    }

    @Test
    fun anImagePreviewDirectiveKeepsItsPositionAfterMarkdownIsRemoved() {
        val (_, media) = extractReplyMedia(
            "![First](/x.png) ::preview{file=\"/y.png\"}\nMEDIA:/z.png\n![Second](/y.png)",
        )
        assertEquals(listOf("x.png", "y.png", "z.png"), media.map { it.name })
        assertTrue(media[1].isImage && media[1].preview)
    }

    @Test
    fun remoteAndInlineImagesAreKeptAsSources() {
        val (_, media) = extractReplyMedia("""![chart](https://example.com/c.png "Chart") ![](data:image/png;base64,AAAA)""")
        assertEquals(listOf("https://example.com/c.png", "data:image/png;base64,AAAA"), media.map { it.source })
        assertFalse(media[0].onGateway)
        assertEquals("image", media[1].name)
    }

    @Test
    fun previewWidgetsBecomeTheirFile() {
        val (text, media) = extractReplyMedia("Here is the chart:\n::preview{file=\"/opt/data/out/chart.html\"}\nEnjoy.")
        assertEquals("Here is the chart:\n\nEnjoy.", text)
        assertEquals(ReplyMedia("/opt/data/out/chart.html", "chart.html", isImage = false, preview = true), media.single())
    }

    @Test
    fun explicitPreviewWinsOverAnImageMentionOfTheSameFile() {
        val (_, media) = extractReplyMedia("![chart](/tmp/chart.html)\n::preview{file=\"/tmp/chart.html\"}\nMEDIA:/tmp/chart.html")
        assertEquals(1, media.size)
        assertFalse(media.single().isImage)
        assertTrue(media.single().preview)
    }

    @Test
    fun aNonHtmlPreviewDoesNotReplaceAnExistingImage() {
        val (_, media) = extractReplyMedia("![cat](/tmp/cat.png)\n::preview{file=\"/tmp/cat.png\"}")
        assertTrue(media.single().isImage)
        assertTrue(media.single().preview)
    }

    @Test
    fun aLaterPreviewDoesNotMoveAPicturePastItsCaption() {
        for (first in listOf("![a](/a.png)", "MEDIA:/a.png")) {
            val reply = extractReplyContent("$first\nCaption\n::preview{file=\"/a.png\"}")
            assertEquals(listOf(ReplyPart.Media(reply.media), ReplyPart.Prose("Caption")), reply.parts)
            assertTrue(reply.media.single().isImage)
        }
    }

    @Test
    fun mentionsOfAGeneratedPictureGo() {
        val host = "/root/.hermes/cache/generated/images/cat.png"
        val sandbox = "/workspace/.hermes/cache/generated/images/cat.png"
        val generated = listOf(GeneratedImage(host, listOf(host, sandbox)))
        val (text, media) = extractReplyMedia(
            "Here is your cat:\n\n![cat]($sandbox)\n\nAlso at MEDIA:$host and saved to $sandbox.\n\nMEDIA:/opt/data/out/notes.txt",
            generated,
        )
        assertEquals("Here is your cat:\n\nAlso at and saved to.", text)
        // Other files the reply delivers stay.
        assertEquals(listOf("/opt/data/out/notes.txt"), media.map { it.source })
    }

    @Test
    fun aBarePathGoesWithoutAnyOtherMarkup() {
        val sandbox = "/workspace/.hermes/cache/generated/images/cat.png"
        val (text, media) = extractReplyMedia("Done! It's at $sandbox", listOf(GeneratedImage("/root/cat.png", listOf(sandbox))))
        assertEquals("Done! It's at", text)
        assertTrue(media.isEmpty())
    }

    @Test
    fun aGeneratedPathInCodeOrALongerPathStays() {
        val host = "/tmp/a.png"
        val (text, _) = extractReplyMedia("See `/tmp/a.png` and /tmp/a.png.bak", listOf(GeneratedImage(host, listOf(host))))
        assertEquals("See `/tmp/a.png` and /tmp/a.png.bak", text)
    }

    @Test
    fun markupInCodeIsASampleNotMedia() {
        val reply = "Use this syntax:\n```markdown\n![cat](/opt/data/cat.png)\nMEDIA:/opt/data/report.pdf\n```\n" +
            "Inline, type `MEDIA:/tmp/x.png` or `![a](b.png)`. Here it is: MEDIA:/opt/data/real.pdf"
        val (text, media) = extractReplyMedia(reply)
        assertEquals(
            "Use this syntax:\n```markdown\n![cat](/opt/data/cat.png)\nMEDIA:/opt/data/report.pdf\n```\n" +
                "Inline, type `MEDIA:/tmp/x.png` or `![a](b.png)`. Here it is:",
            text,
        )
        assertEquals(listOf("/opt/data/real.pdf"), media.map { it.source })
    }

    @Test
    fun aFenceStillStreamingIsCodeToTheEnd() {
        val (text, media) = extractReplyMedia("```bash\necho MEDIA:/tmp/a.png")
        assertEquals("```bash\necho MEDIA:/tmp/a.png", text)
        assertTrue(media.isEmpty())
    }

    @Test
    fun backticksMidSentenceOpenNoFence() {
        val (text, media) = extractReplyMedia("Wrap it in ``` fences.\nHere is the chart: MEDIA:/opt/data/chart.png")
        assertEquals("Wrap it in ``` fences.\nHere is the chart:", text)
        assertEquals(listOf("/opt/data/chart.png"), media.map { it.source })
    }

    @Test
    fun aLongerFenceHoldsAShorterOne() {
        val reply = "Example:\n````markdown\n```markdown\n![cat](/opt/data/cat.png)\n```\n````\nDone."
        assertEquals(reply to emptyList(), extractReplyMedia(reply))
    }

    @Test
    fun aCodeSpanClosesOnTheSameNumberOfBackticks() {
        val reply = "Type ``MEDIA:`x` `` or ``` `![a](b.png)` ```."
        assertEquals(reply to emptyList(), extractReplyMedia(reply))
    }

    @Test
    fun aStrayBacktickRunDoesNotReachIntoTheNextFence() {
        val code = "```py\nprint(\"MEDIA:/opt/data/a.png\")\n```"
        val (text, media) = extractReplyMedia("Wrap it in ``` fences, like this:\n$code\nHere is the chart: MEDIA:/opt/data/chart.png")
        assertEquals("Wrap it in ``` fences, like this:\n$code\nHere is the chart:", text)
        assertEquals(listOf("/opt/data/chart.png"), media.map { it.source })
    }

    @Test
    fun aFenceInAListItemIsCode() {
        val item = "1. ```python\n   def a():\n       return \"MEDIA:/opt/data/in.png\"\n\n   def b(): pass\n   ```"
        val (text, media) = extractReplyMedia("$item\n2. Result: MEDIA:/opt/data/out.png")
        assertEquals("$item\n2. Result:", text)
        assertEquals(listOf("/opt/data/out.png"), media.map { it.source })
    }

    @Test
    fun anUnclosedFenceEndsWithItsQuoteOrListItem() {
        val (quoteText, quoteMedia) = extractReplyMedia("> ```py\n> MEDIA:/opt/in.png\n\nAfter: MEDIA:/opt/out.png")
        assertEquals("> ```py\n> MEDIA:/opt/in.png\n\nAfter:", quoteText)
        assertEquals(listOf("/opt/out.png"), quoteMedia.map { it.source })
        val (listText, listMedia) = extractReplyMedia("1. ```bash\n   ls MEDIA:/opt/in.png\n\n   pwd\n2. Then MEDIA:/opt/out.png")
        assertEquals("1. ```bash\n   ls MEDIA:/opt/in.png\n\n   pwd\n2. Then", listText)
        assertEquals(listOf("/opt/out.png"), listMedia.map { it.source })
    }

    @Test
    fun aTabIndentsToTheNextFourColumns() {
        val item = "1. ```go\n\tfmt.Println(\"MEDIA:/opt/in.png\")\n   ```"
        val (text, media) = extractReplyMedia("$item\nMEDIA:/opt/out.png")
        assertEquals(item, text)
        assertEquals(listOf("/opt/out.png"), media.map { it.source })
    }

    @Test
    fun onlyAFirstNumberedItemBreaksASpan() {
        val text = "In `x\n2. MEDIA:/opt/in.png`"
        assertEquals(text to emptyList(), extractReplyMedia(text))
    }

    @Test
    fun aCodeSpanStaysInItsListItemOrHeading() {
        val (listText, listMedia) = extractReplyMedia("- a stray `\n- MEDIA:/opt/a.png and `b`")
        assertEquals("- a stray `\n- and `b`", listText)
        assertEquals(listOf("/opt/a.png"), listMedia.map { it.source })
        val (_, headingMedia) = extractReplyMedia("# Title `x\nMEDIA:/opt/h.png `y`")
        assertEquals(listOf("/opt/h.png"), headingMedia.map { it.source })
    }

    @Test
    fun aMediaPathEndsWhereCodeStarts() {
        val (text, media) = extractReplyMedia("MEDIA:/opt/a.png`x\ny` end")
        assertEquals("`x\ny` end", text)
        assertEquals(listOf("/opt/a.png"), media.map { it.source })
    }

    @Test
    fun markupInCodeNeitherStartsNorSwallowsAMatch() {
        val (text, media) = extractReplyMedia("Type `![` then the alt. Here: ![chart](/opt/data/c.png)")
        assertEquals("Type `![` then the alt. Here:", text)
        assertEquals(listOf("/opt/data/c.png"), media.map { it.source })
        val sample = "Use ![ syntax:\n```md\n![cat](/opt/data/cat.png)\n```\nok"
        assertEquals(sample to emptyList(), extractReplyMedia(sample))
    }

    @Test
    fun longRepliesDoNotOverflowTheMatcher() {
        val list = (1..20_000).joinToString("\n") { "- item $it" }
        val dataUrl = "data:image/png;base64," + "A".repeat(200_000)
        val (text, media) = extractReplyMedia("A ` stray\n$list\n```\nMEDIA:/x.png\n```\n![big]($dataUrl) MEDIA:/opt/data/z.png")
        assertTrue(text.endsWith("```\nMEDIA:/x.png\n```"))
        assertEquals(listOf(dataUrl, "/opt/data/z.png"), media.map { it.source })
    }

    @Test
    fun windowsLineBreaksAreTidiedToo() {
        val (text, media) = extractReplyMedia("Here:\r\nMEDIA:/opt/data/a.png\r\n\r\n\r\n\r\nNext  \r\nline")
        assertEquals("Here:\n\nNext\nline", text)
        assertEquals(listOf("/opt/data/a.png"), media.map { it.source })
    }

    @Test
    fun aCodeSpanInAnImagesAltKeepsItAnImage() {
        val (text, media) = extractReplyMedia("The run: ![`plot.py` output](/opt/data/plot.png)")
        assertEquals("The run:", text)
        assertEquals(listOf("/opt/data/plot.png"), media.map { it.source })
    }

    @Test
    fun aDirectiveAfterACodeSpanIsNotAloneOnItsLine() {
        val text = "Run `x` ::preview{file=\"a.html\"}"
        assertEquals(text to emptyList(), extractReplyMedia(text))
    }

    @Test
    fun anEchoInCodeStays() {
        val generated = GeneratedImage("/opt/data/img.png", echoes = listOf("/tmp/sandbox/img.png"))
        val reply = "Done.\n```bash\nls /tmp/sandbox/img.png\n```"
        assertEquals(reply, extractReplyMedia(reply, listOf(generated)).first)
    }

    @Test
    fun theTidyingUpLeavesCodeAlone() {
        val code = "```python\ndef a():\n    pass\n\n\ndef b():  \n    pass\n```"
        val (text, media) = extractReplyMedia("Here: MEDIA:/opt/data/a.py\n\n\n\n$code")
        assertEquals("Here:\n\n$code", text)
        assertEquals(listOf("/opt/data/a.py"), media.map { it.source })
    }

    @Test
    fun anImageAddressKeepsItsBrackets() {
        val (text, media) = extractReplyMedia("See ![Foo](https://en.wikipedia.org/wiki/Foo_(bar).png) for details.")
        assertEquals("See  for details.", text)
        assertEquals(listOf("https://en.wikipedia.org/wiki/Foo_(bar).png"), media.map { it.source })
    }

    @Test
    fun aLoneBracketInAnImageAddressRunsToTheFirstClose() {
        val (text, media) = extractReplyMedia("Saved ![x](/opt/data/a(1.png)")
        assertEquals("Saved", text)
        assertEquals(listOf("/opt/data/a(1.png"), media.map { it.source })
    }

    @Test
    fun mediaInsideAWordIsProse() {
        val text = "MULTIMEDIA:notes.txt is a heading"
        assertEquals(text to emptyList(), extractReplyMedia(text))
    }

    @Test
    fun partsKeepImagesAndWidgetsWhereTheReplyPutThem() {
        val parts = extractReplyContent(
            "First\n\nMEDIA:/tmp/a.png\n\nSecond\n\n![B](/tmp/b.png)\n\n::preview{file=\"/tmp/chart.html\"}\n\nThird",
        ).parts
        assertEquals(
            listOf(
                ReplyPart.Prose("First"),
                ReplyPart.Media(listOf(ReplyMedia("/tmp/a.png", "a.png", isImage = true))),
                ReplyPart.Prose("Second"),
                ReplyPart.Media(listOf(ReplyMedia("/tmp/b.png", "b.png", isImage = true))),
                ReplyPart.Media(listOf(ReplyMedia("/tmp/chart.html", "chart.html", isImage = false, preview = true))),
                ReplyPart.Prose("Third"),
            ),
            parts,
        )
    }

    @Test
    fun aPictureInsideMarkdownFollowsTheTableOrLink() {
        val image = ReplyPart.Media(listOf(ReplyMedia("/a.png", "a.png", isImage = true)))
        val samples = listOf(
            "| a | b |\n|---|---|\n| x | ![a](/a.png) |\n| y | z |" to "| a | b |\n|---|---|\n| x |  |\n| y | z |",
            "[![logo](/a.png)](https://example.org)" to "[](https://example.org)",
        )
        for ((input, markdown) in samples) {
            val parts = extractReplyContent("$input\n\nAfter").parts
            assertEquals(listOf(ReplyPart.Prose(markdown), image, ReplyPart.Prose("After")), parts, input)
        }
    }

    @Test
    fun picturesStayWithTheirListItems() {
        for ((first, second) in listOf("- One" to "- Two", "1. One" to "2. Two")) {
            val reply = extractReplyContent("$first MEDIA:/a.png\n$second ![b](/b.png)")
            assertEquals(
                listOf(
                    ReplyPart.Prose(first),
                    ReplyPart.Media(listOf(ReplyMedia("/a.png", "a.png", isImage = true))),
                    ReplyPart.Prose(second),
                    ReplyPart.Media(listOf(ReplyMedia("/b.png", "b.png", isImage = true))),
                ),
                reply.parts,
            )
            assertEquals("$first\n$second", reply.text)
        }
        val reply = extractReplyContent("1. One ![a](/a.png) end\n2. Two")
        assertEquals(listOf(ReplyPart.Prose("1. One  end"), ReplyPart.Media(reply.media), ReplyPart.Prose("2. Two")), reply.parts)
    }

    @Test
    fun aSublistDoesNotMergePicturesFromDifferentItems() {
        for ((one, two) in listOf("- One" to "- Two", "1. One" to "2. Two")) {
            val reply = extractReplyContent("- Group\n  $one ![a](/a.png)\n  $two ![b](/b.png)")
            assertEquals(
                listOf(
                    ReplyPart.Prose("- Group\n  $one"),
                    ReplyPart.Media(listOf(ReplyMedia("/a.png", "a.png", isImage = true))),
                    ReplyPart.Prose(two),
                    ReplyPart.Media(listOf(ReplyMedia("/b.png", "b.png", isImage = true))),
                ),
                reply.parts,
            )
            assertEquals("- Group\n  $one\n  $two", reply.text)
        }
    }

    @Test
    fun emphasisAfterAPictureIsNotAThematicBreak() {
        for (tail in listOf("***important***", "___important___", "---continued")) {
            val reply = extractReplyContent("Before MEDIA:/a.png $tail")
            assertEquals(ReplyPart.Prose(tail), reply.parts.last())
            assertEquals("Before $tail", reply.text)
        }
        for (rule in listOf("***", "----", "___")) {
            val reply = extractReplyContent("Before MEDIA:/a.png $rule\nAfter")
            assertEquals(ReplyPart.Prose("\\$rule\nAfter"), reply.parts.last())
        }
    }

    @Test
    fun aPictureDoesNotTurnInlineTextIntoAMarkdownBlock() {
        for ((tail, escaped) in listOf("# 42" to "\\# 42", "1. note" to "1\\. note", "> text" to "\\> text", "- item" to "\\- item")) {
            val reply = extractReplyContent("Before MEDIA:/a.png $tail")
            assertEquals(ReplyPart.Prose(escaped), reply.parts.last())
            assertEquals("Before $tail", reply.text)
        }
        assertEquals(ReplyPart.Prose("# Title"), extractReplyContent("Before MEDIA:/a.png\n# Title").parts.last())
    }

    @Test
    fun referenceLinksStillResolveAcrossAPictureInEitherDirection() {
        val before = "[Guide][1]\n\n[Site]: https://example.org/site"
        val after = "[site][]\n\n[1]: https://example.org/guide \"Guide\""
        val reply = extractReplyContent("$before\n\nMEDIA:/a.png\n\n$after")
        assertEquals(3, reply.parts.size)
        assertEquals(ReplyPart.Media(reply.media), reply.parts[1])
        assertEquals(listOf("https://example.org/guide"), replyWebLinks((reply.parts.first() as ReplyPart.Prose).text))
        assertEquals(listOf("https://example.org/site"), replyWebLinks((reply.parts.last() as ReplyPart.Prose).text))
        assertEquals("$before\n\n$after", reply.text)
    }

    @Test
    fun codeAfterAPictureKeepsItsIndent() {
        val code = "    val n = 1\n    run()"
        val reply = extractReplyContent("Before\n\n![a](/a.png)\n\n$code")
        assertEquals(ReplyPart.Prose(code), reply.parts.last())
    }

    @Test
    fun partsKeepInlineMediaBetweenTheWordsAroundIt() {
        val parts = extractReplyContent("Before MEDIA:/tmp/a.png after").parts
        assertEquals(
            listOf(
                ReplyPart.Prose("Before"),
                ReplyPart.Media(listOf(ReplyMedia("/tmp/a.png", "a.png", isImage = true))),
                ReplyPart.Prose("after"),
            ),
            parts,
        )
    }

    @Test
    fun partsKeepADuplicateMentionOnceAtItsFirstPlace() {
        val parts = extractReplyContent("A\nMEDIA:/tmp/a.png\nB\nMEDIA:/tmp/a.png\nC").parts
        assertEquals(
            listOf(
                ReplyPart.Prose("A"),
                ReplyPart.Media(listOf(ReplyMedia("/tmp/a.png", "a.png", isImage = true))),
                ReplyPart.Prose("B\n\nC"),
            ),
            parts,
        )
    }

    @Test
    fun aLaterMarkdownImageDoesNotMoveAnEarlierDelivery() {
        val first = ReplyPart.Media(listOf(ReplyMedia("/a.png", "a.png", isImage = true)))
        val between = ReplyPart.Prose("Between")
        assertEquals(listOf(first, between), extractReplyContent("MEDIA:/a.png\r\nBetween\r\n![copy](/a.png)").parts)
        assertEquals(listOf(first, between), extractReplyContent("![first](/a.png)\nBetween\nMEDIA:/a.png").parts)
    }

    @Test
    fun generatedImagesAreNotDeliveredAgainByAnyOfTheirPaths() {
        val generated = GeneratedImage("/g.png", listOf("/g.png", "/sandbox/g.png"))
        val reply = "MEDIA:/g.png\nBetween\n![copy](/sandbox/g.png)\nMEDIA:file:///g.png\n/sandbox/g.png"
        assertEquals(listOf(ReplyPart.Prose("Between")), extractReplyContent(reply, listOf(generated)).parts)
        val earlier = generated.copy(echoes = listOf("/sandbox/g.png"))
        assertEquals(
            listOf(ReplyPart.Media(listOf(ReplyMedia("/g.png", "g.png", isImage = true)))),
            extractReplyContent("MEDIA:/g.png\nMEDIA:/sandbox/g.png", listOf(earlier)).parts,
        )
    }

    @Test
    fun privateUseCharactersInTheReplyAreNeverMediaReferences() {
        val literal = "\uE10079\uE101 and `\uE1000\uE101`"
        assertEquals(
            listOf(ReplyPart.Prose(literal), ReplyPart.Media(listOf(ReplyMedia("/a.png", "a.png", isImage = true)))),
            extractReplyContent("$literal\nMEDIA:/a.png").parts,
        )
    }

    @Test
    fun aRepeatedWidgetAppearsOnlyAtItsFirstExplicitPreview() {
        val preview = "::preview{file=\"/chart.html\"}"
        val reply = "MEDIA:/chart.html\nBefore\n![old](/chart.html)\n$preview\nAfter\n$preview"
        assertEquals(
            listOf(
                ReplyPart.Prose("Before"),
                ReplyPart.Media(listOf(ReplyMedia("/chart.html", "chart.html", isImage = false, preview = true))),
                ReplyPart.Prose("After"),
            ),
            extractReplyContent(reply).parts,
        )
    }

    @Test
    fun partsLeaveCodeUntouched() {
        val parts = extractReplyContent("```\nMEDIA:/tmp/a.png\n```\nAfter MEDIA:/tmp/b.png").parts
        assertEquals(
            listOf(
                ReplyPart.Prose("```\nMEDIA:/tmp/a.png\n```\nAfter"),
                ReplyPart.Media(listOf(ReplyMedia("/tmp/b.png", "b.png", isImage = true))),
            ),
            parts,
        )
    }

    @Test
    fun plainTextIsUntouched() {
        val text = "No pictures here, just [a link](https://example.com)."
        assertEquals(text to emptyList(), extractReplyMedia(text))
        assertEquals(listOf(ReplyPart.Prose(text)), extractReplyContent(text).parts)
    }
}
