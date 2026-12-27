package com.lenshub.domain.logic

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Bullet(val text: String) : MarkdownBlock
    data class CodeLine(val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
}

/**
 * Lightweight pure-JVM parser for GitHub release notes (headings, bullets, code fences, paragraphs).
 */
object MarkdownLines {

    fun parse(markdown: String): List<MarkdownBlock> {
        if (markdown.isBlank()) return emptyList()
        val blocks = mutableListOf<MarkdownBlock>()
        var inFence = false

        for (rawLine in markdown.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.startsWith("```")) {
                inFence = !inFence
                continue
            }
            if (inFence) {
                blocks.add(MarkdownBlock.CodeLine(rawLine))
                continue
            }
            if (trimmed.isEmpty()) continue
            when {
                trimmed.startsWith("### ") -> blocks.add(MarkdownBlock.Heading(3, cleanInline(trimmed.removePrefix("### "))))
                trimmed.startsWith("## ") -> blocks.add(MarkdownBlock.Heading(2, cleanInline(trimmed.removePrefix("## "))))
                trimmed.startsWith("# ") -> blocks.add(MarkdownBlock.Heading(1, cleanInline(trimmed.removePrefix("# "))))
                trimmed.startsWith("- ") || trimmed.startsWith("* ") ->
                    blocks.add(MarkdownBlock.Bullet(cleanInline(trimmed.substring(2))))
                else -> blocks.add(MarkdownBlock.Paragraph(cleanInline(trimmed)))
            }
        }
        return blocks
    }

    private fun cleanInline(s: String): String =
        s.replace("**", "")
            .replace("__", "")
            .replace(Regex("""\[([^\]]+)]\(([^)]+)\)"""), "$1")
            .trim()
}
