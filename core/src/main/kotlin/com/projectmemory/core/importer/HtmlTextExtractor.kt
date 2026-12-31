package com.projectmemory.core.importer

/**
 * Zero-dependency HTML-to-text extractor.
 * Drops script/style/noscript/svg/comments, converts <pre><code> blocks into fenced markdown,
 * and decodes common and numeric HTML entities safely.
 */
object HtmlTextExtractor {
    private val comment = Regex("<!--[\\s\\S]*?-->")
    private val ignoredBlocks = Regex(
        "<(script|style|noscript|svg|head)\\b[^>]*>[\\s\\S]*?</\\1>",
        RegexOption.IGNORE_CASE
    )
    private val preCodeBlock = Regex(
        "<pre\\b[^>]*>\\s*<code\\b([^>]*)>([\\s\\S]*?)</code>\\s*</pre>",
        RegexOption.IGNORE_CASE
    )
    private val langClass = Regex("language-([A-Za-z0-9_+.#\\-/]+)", RegexOption.IGNORE_CASE)
    private val blockBreak = Regex(
        "<(?:br\\s*/?|/p|/div|/li|/tr|/h[1-6]|/blockquote|/section|/article|/pre)\\b[^>]*>",
        RegexOption.IGNORE_CASE
    )
    private val anyTag = Regex("<[^>]+>")
    private val entity = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);")
    private val extraBlankLines = Regex("\\n{3,}")

    fun looksLikeHtml(source: String): Boolean {
        val sample = source.trimStart().take(1000).lowercase()
        return sample.startsWith("<!doctype html") ||
            sample.startsWith("<html") ||
            (sample.contains("<body") && sample.contains("</body>")) ||
            (sample.contains("<div") && sample.contains("</div>")) ||
            (sample.contains("<p>") && sample.contains("</p>"))
    }

    fun extract(html: String): String {
        var text = html
            .replace(comment, "")
            .replace(ignoredBlocks, "\n")

        val codePlaceholders = mutableListOf<String>()
        text = preCodeBlock.replace(text) { match ->
            val attrs = match.groupValues[1]
            val lang = langClass.find(attrs)?.groupValues?.get(1).orEmpty()
            val codeBody = decodeEntities(match.groupValues[2].replace(anyTag, ""))
                .replace("\r\n", "\n")
                .replace('\r', '\n')
            val token = "__PM_CODE_BLOCK_${codePlaceholders.size}__"
            codePlaceholders.add("\n```$lang\n$codeBody\n```\n")
            token
        }

        text = text
            .replace(blockBreak, "\n")
            .replace(anyTag, "")

        text = decodeEntities(text)
            .replace("\r\n", "\n")
            .replace('\r', '\n')

        for ((index, block) in codePlaceholders.withIndex()) {
            text = text.replace("__PM_CODE_BLOCK_${index}__", block)
        }

        return text
            .lines()
            .joinToString("\n") { it.trimEnd() }
            .replace(extraBlankLines, "\n\n")
            .trim()
    }

    private fun decodeEntities(input: String): String =
        entity.replace(input) { match ->
            when (val token = match.groupValues[1]) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                "nbsp" -> " "
                else -> when {
                    token.startsWith("#x", ignoreCase = true) -> {
                        val cp = token.substring(2).toIntOrNull(16)
                        if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp))
                        else match.value
                    }
                    token.startsWith("#") -> {
                        val cp = token.substring(1).toIntOrNull(10)
                        if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp))
                        else match.value
                    }
                    else -> match.value
                }
            }
        }
}
