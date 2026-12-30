package dev.hermeskotlin.core.chat

import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.LinkMap
import org.intellij.markdown.parser.MarkdownParser

/** Keep a list item's own text intact, but give each child item its own pictures. */
internal actual fun keepMarkdownTogether(text: String, breaks: MutableList<Int>): Map<Int, String> {
    if (breaks.none { it > 0 && it < text.length } || text.isBlank()) return emptyMap()
    var next = 0
    fun keep(node: ASTNode) {
        if (node.children.isEmpty()) return
        when (node.type) {
            MarkdownElementTypes.ORDERED_LIST, MarkdownElementTypes.UNORDERED_LIST,
            MarkdownElementTypes.LIST_ITEM -> {
                node.children.forEach(::keep)
                return
            }
        }
        while (next < breaks.size && breaks[next] < node.endOffset) {
            if (breaks[next] > node.startOffset) breaks[next] = node.endOffset
            next++
        }
    }
    val tree = MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(text)
    for (block in tree.children) {
        if (block.type == MarkdownElementTypes.PARAGRAPH) block.children.forEach(::keep) else keep(block)
    }

    // Each part renders on its own. Carry only definitions used across a break, never into the copy text.
    if ("]:" !in text) return emptyMap()
    val links = LinkMap.buildLinkMap(tree, text)
    val missing = mutableMapOf<Int, MutableSet<String>>()
    var part = 0
    fun collect(node: ASTNode) {
        if (node.type == MarkdownElementTypes.LINK_DEFINITION) return
        if (node.type == MarkdownElementTypes.LINK_LABEL) {
            val definition = links.getLinkInfo(node.getTextInNode(text))?.node ?: return
            while (part < breaks.size && breaks[part] <= node.startOffset) part++
            val start = breaks.getOrNull(part - 1) ?: 0
            val end = breaks.getOrNull(part) ?: text.length
            if (definition.startOffset !in start until end) {
                missing.getOrPut(start) { linkedSetOf() }.add(definition.getTextInNode(text).toString())
            }
        } else node.children.forEach(::collect)
    }
    collect(tree)
    return missing.mapValues { it.value.joinToString("\n") }
}
