package com.projectmemory.core.importer

import com.projectmemory.core.engine.MessageMerger
import com.projectmemory.core.model.ImportResult
import com.projectmemory.core.model.ImportWarning
import com.projectmemory.core.model.Message
import com.projectmemory.core.model.Role
import com.projectmemory.core.model.SourceFormat
import com.projectmemory.core.text.Text
import com.projectmemory.core.util.DeterministicId
import java.util.Locale

object ChatReader {
    private val header = Regex("^\\s*(?:#+\\s*)?\\**([\\p{L}\\p{M} ]{2,20}?)\\**\\s*:\\**\\s*(.*)$")
    private val users = setOf(
        "user", "you", "you said", "human", "me", "men", "ben",
        "istifadeci", "kullanici", "пользователь", "я"
    )
    private val assistants = setOf(
        "assistant", "asistent", "asistan", "ai", "chatgpt", "chatgpt said",
        "claude", "gemini", "suni intellekt", "ассистент"
    )

    fun read(source: String, title: String? = null): List<Message> =
        readDetailed(source, title).messages

    fun readDetailed(
        source: String,
        title: String? = null,
        fileName: String? = null
    ): ImportResult {
        val clean = source.removePrefix("\uFEFF").trim()
        if (clean.isEmpty()) {
            return ImportResult(
                messages = emptyList(),
                warnings = listOf(ImportWarning("EMPTY_FILE", "Fayl boşdur.", fileName)),
                format = SourceFormat.UNKNOWN
            )
        }

        val lowerName = fileName?.lowercase(Locale.ROOT).orEmpty()
        val looksJson = clean.startsWith("{") || clean.startsWith("[") || lowerName.endsWith(".json")
        if (looksJson) {
            val parseAttempt = runCatching { Json(clean).parseRoot() }
            val parsed = parseAttempt.getOrNull()
            if (parsed != null) {
                return fromJson(parsed, title, fileName)
            }
            val reason = parseAttempt.exceptionOrNull()?.message ?: "JSON strukturu xarabdır"
            return ImportResult(
                messages = emptyList(),
                warnings = listOf(
                    ImportWarning("CORRUPT_JSON", "JSON faylı oxunmadı: $reason", fileName)
                ),
                format = SourceFormat.UNKNOWN
            )
        }

        if (lowerName.endsWith(".html") || lowerName.endsWith(".htm") || HtmlTextExtractor.looksLikeHtml(clean)) {
            val extracted = HtmlTextExtractor.extract(clean)
            if (extracted.isBlank()) {
                return ImportResult(
                    messages = emptyList(),
                    warnings = listOf(ImportWarning("EMPTY_HTML", "HTML faylından mətn çıxarılmadı.", fileName)),
                    format = SourceFormat.HTML
                )
            }
            return fromText(extracted, SourceFormat.HTML, fileName)
        }

        val fmt = if (lowerName.endsWith(".md") || lowerName.endsWith(".markdown")) {
            SourceFormat.MARKDOWN
        } else {
            SourceFormat.TEXT
        }
        return fromText(clean, fmt, fileName)
    }

    private fun Any?.field(key: String): Any? = (this as? Map<*, *>)?.get(key)

    private fun fromJson(root: Any, title: String?, fileName: String?): ImportResult {
        val warnings = mutableListOf<ImportWarning>()
        val items = (root as? List<*> ?: listOf(root))
        if (items.isEmpty()) {
            return ImportResult(
                messages = emptyList(),
                warnings = listOf(ImportWarning("EMPTY_JSON", "JSON siyahısı boşdur.", fileName)),
                format = SourceFormat.UNKNOWN
            )
        }

        // Do NOT invent a Gemini JSON schema until a real export sample is provided.
        val sampleKeys = (items.firstOrNull() as? Map<*, *>)?.keys?.mapNotNull { it as? String }?.toSet().orEmpty()
        if (sampleKeys.isNotEmpty() &&
            "mapping" !in sampleKeys &&
            "chat_messages" !in sampleKeys &&
            (sampleKeys.any { it.contains("gemini", ignoreCase = true) || it.contains("bard", ignoreCase = true) } ||
                (fileName?.contains("gemini", ignoreCase = true) == true))
        ) {
            return ImportResult(
                messages = emptyList(),
                warnings = listOf(
                    ImportWarning(
                        "GEMINI_UNSUPPORTED",
                        "Gemini JSON ixrac formatı real nümunə olmadan yazılmayıb. Mətni TXT/MD kimi idxal edə bilərsiniz.",
                        fileName
                    )
                ),
                format = SourceFormat.GEMINI_UNSUPPORTED
            )
        }

        val availableTitles = items.mapNotNull { c ->
            ((c.field("title") ?: c.field("name")) as? String)?.trim()?.takeIf { it.isNotEmpty() }
        }.distinct()

        val conversations = items
            .filter { c ->
                val name = (c.field("title") ?: c.field("name")) as? String ?: ""
                title == null || Text.fold(name).contains(Text.fold(title))
            }
            .sortedBy { c ->
                val ct = c.field("create_time") as? Double
                if (ct != null && ct.isFinite() && ct >= 0.0) {
                    "%020.3f".format(Locale.ROOT, ct)
                } else {
                    c.field("created_at") as? String ?: ""
                }
            }

        if (conversations.isEmpty()) {
            return ImportResult(
                messages = emptyList(),
                warnings = listOf(
                    ImportWarning("TITLE_NOT_FOUND", "Başlığa uyğun söhbət tapılmadı: ${title.orEmpty()}", fileName)
                ),
                format = SourceFormat.UNKNOWN,
                availableTitles = availableTitles
            )
        }

        var detectedFormat = SourceFormat.UNKNOWN
        val collected = mutableListOf<Message>()

        for (c in conversations) {
            val convTitle = ((c.field("title") ?: c.field("name")) as? String)?.trim()
            val explicitId = (c.field("id") ?: c.field("conversation_id") ?: c.field("uuid")) as? String
            val mapping = c.field("mapping") as? Map<*, *>
            val convMessages = mutableListOf<Pair<Role, String>>()
            var convFormat = SourceFormat.UNKNOWN

            if (mapping != null) {
                detectedFormat = SourceFormat.CHATGPT_JSON
                convFormat = SourceFormat.CHATGPT_JSON
                val chain = mutableListOf<Any?>()
                val seen = HashSet<String>()
                var id = c.field("current_node") as? String
                if (id == null || id !in mapping) {
                    id = findFallbackLeaf(mapping)
                    if (id != null) {
                        warnings.add(
                            ImportWarning(
                                "MISSING_CURRENT_NODE",
                                "ChatGPT söhbətində current_node tapılmadı, sonuncu budaq seçildi.",
                                fileName
                            )
                        )
                    }
                }
                while (id != null && seen.add(id)) {
                    val node = mapping[id] ?: break
                    chain.add(node)
                    id = node.field("parent") as? String
                }
                chain.reverse()
                for (node in chain) {
                    val message = node.field("message")
                    val role = message.field("author").field("role") as? String
                    val parts = message.field("content").field("parts") as? List<*>
                    add(convMessages, role, parts?.filterIsInstance<String>()?.joinToString("\n"))
                }
            } else {
                val list = c.field("chat_messages") as? List<*>
                if (list != null) {
                    detectedFormat = SourceFormat.CLAUDE_JSON
                    convFormat = SourceFormat.CLAUDE_JSON
                    for (message in list) {
                        val blocks = (message.field("content") as? List<*>)
                            ?.filter { it.field("type") == "text" }
                            ?.mapNotNull { it.field("text") as? String }
                            ?.joinToString("\n")
                        val text = if (blocks.isNullOrBlank()) message.field("text") as? String else blocks
                        add(convMessages, message.field("sender") as? String, text)
                    }
                }
            }

            if (convMessages.isNotEmpty()) {
                val convId = computeConversationId(convFormat, explicitId, convTitle, c, convMessages)
                val rawMsgs = convMessages.mapIndexed { idx, (role, text) ->
                    Message(
                        index = idx + 1,
                        role = role,
                        text = text,
                        conversationTitle = convTitle,
                        conversationId = convId
                    )
                }
                collected.addAll(MessageMerger.assignKeys(rawMsgs, convFormat.name))
            }
        }

        if (collected.isEmpty() && warnings.isEmpty()) {
            val code = if (detectedFormat == SourceFormat.UNKNOWN) "UNKNOWN_JSON_FORMAT" else "NO_MESSAGES"
            val msg = if (detectedFormat == SourceFormat.UNKNOWN) {
                "Tanınmayan JSON formatı (ChatGPT 'mapping' və ya Claude 'chat_messages' tapılmadı)."
            } else {
                "JSON daxilində oxunacaq mesaj tapılmadı."
            }
            warnings.add(ImportWarning(code, msg, fileName))
        }

        val reindexed = collected.mapIndexed { n, msg -> msg.copy(index = n + 1) }
        return ImportResult(reindexed, warnings, detectedFormat, availableTitles)
    }

    private fun computeConversationId(
        format: SourceFormat,
        explicitId: String?,
        convTitle: String?,
        rawConv: Any?,
        messages: List<Pair<Role, String>>
    ): String {
        if (!explicitId.isNullOrBlank()) {
            return DeterministicId.of("conv", format.name, explicitId.trim())
        }
        val first = messages.firstOrNull()
        val createTime = (rawConv.field("create_time") as? Double)
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?.let { "%.3f".format(Locale.ROOT, it) }
            ?: (rawConv.field("created_at") as? String).orEmpty()
        return DeterministicId.of(
            "conv",
            format.name,
            convTitle?.let { Text.fold(it) }.orEmpty(),
            createTime,
            first?.first?.name.orEmpty(),
            first?.second?.let { Text.normalizeNewlines(it).trim() }.orEmpty()
        )
    }

    private fun findFallbackLeaf(mapping: Map<*, *>): String? {
        val parentIds = mapping.values.mapNotNull { it.field("parent") as? String }.toSet()
        return mapping.keys.mapNotNull { it as? String }
            .firstOrNull { it !in parentIds && mapping[it].field("message") != null }
            ?: mapping.keys.mapNotNull { it as? String }.lastOrNull()
    }

    private fun add(
        out: MutableList<Pair<Role, String>>,
        sender: String?,
        text: String?
    ) {
        val role = when (sender?.lowercase(Locale.ROOT)) {
            "user", "human" -> Role.USER
            "assistant" -> Role.ASSISTANT
            else -> return
        }
        if (!text.isNullOrBlank()) out.add(role to text.trim())
    }

    private fun fromText(
        source: String,
        format: SourceFormat,
        fileName: String?
    ): ImportResult {
        val result = mutableListOf<Message>()
        val warnings = mutableListOf<ImportWarning>()
        // Fix bug #3: text without explicit role headers must NOT default to Role.USER.
        var role = Role.UNKNOWN
        var sawHeader = false
        val body = StringBuilder()
        var activeFence: String? = null

        fun flush() {
            val text = body.toString().trim()
            if (text.isNotEmpty()) result.add(Message(result.size + 1, role, text))
            body.setLength(0)
        }

        for (line in Text.normalizeNewlines(source).split('\n')) {
            val match = if (activeFence != null) null else header.find(line)
            val name = match?.let { Text.fold(it.groupValues[1].trim()) }
            if (match != null && name != null && (name in users || name in assistants)) {
                flush()
                sawHeader = true
                role = if (name in users) Role.USER else Role.ASSISTANT
                body.appendLine(match.groupValues[2])
            } else {
                body.appendLine(line)
            }
            val trimmed = line.trimStart()
            val marker = when {
                trimmed.startsWith("```") -> "```"
                trimmed.startsWith("~~~") -> "~~~"
                else -> null
            }
            if (marker != null) {
                // Avoid permanently flipping activeFence on single-line inline fenced blocks like ```x = 1```.
                val rest = trimmed.substring(3)
                val closesSameLine = rest.contains(marker)
                if (!closesSameLine) {
                    activeFence = when {
                        activeFence == null -> marker
                        activeFence == marker -> null
                        else -> activeFence
                    }
                }
            }
        }
        flush()

        if (!sawHeader && result.isNotEmpty()) {
            warnings.add(
                ImportWarning(
                    "NO_ROLE_HEADERS",
                    "Rol başlığı tapılmadı: mesajlar UNKNOWN kimi işarələndi və avtomatik qərar kimi qəbul edilmədi.",
                    fileName
                )
            )
        }

        val keyed = MessageMerger.assignKeys(result, format.name)
        return ImportResult(keyed, warnings, format)
    }
}
