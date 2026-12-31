package com.projectmemory.core.engine

import com.projectmemory.core.model.Message
import com.projectmemory.core.text.Text
import com.projectmemory.core.util.DeterministicId

data class MessageMergeResult(
    val messages: List<Message>,
    val addedCount: Int,
    val skippedDuplicateCount: Int
)

/**
 * Merges conversations deterministically without duplicating re-imported messages
 * while preserving genuinely repeated identical messages inside the same conversation.
 *
 * Each message receives an occurrence-indexed key scoped to its conversationId:
 *   (conversationId, role, normalizedText, occurrenceIndexWithinConversation)
 */
object MessageMerger {
    private fun normalizedText(text: String): String =
        Text.normalizeNewlines(text).trim()

    fun fallbackConversationId(messages: List<Message>, hint: String = "default"): String {
        val first = messages.firstOrNull() ?: return DeterministicId.of("conv", "empty", hint)
        val seed = listOfNotNull(
            first.conversationTitle?.takeIf { it.isNotBlank() }?.let { Text.fold(it) },
            first.role.name,
            normalizedText(first.text)
        ).joinToString("|")
        return DeterministicId.of("conv", seed)
    }

    fun assignKeys(messages: List<Message>, defaultConversationHint: String = "text"): List<Message> {
        if (messages.isEmpty()) return emptyList()
        val fallbackConvId by lazy { fallbackConversationId(messages, defaultConversationHint) }
        val occurrences = HashMap<Triple<String, String, String>, Int>()
        return messages.map { msg ->
            val convId = msg.conversationId.ifBlank { fallbackConvId }
            val normText = normalizedText(msg.text)
            val bucket = Triple(convId, msg.role.name, normText)
            val occ = occurrences[bucket] ?: 0
            occurrences[bucket] = occ + 1
            val key = DeterministicId.of("msg", convId, msg.role.name, normText, occ.toString())
            msg.copy(conversationId = convId, sourceMessageKey = key)
        }
    }

    fun merge(existing: List<Message>, incoming: List<Message>): MessageMergeResult {
        val keyedExisting = ensureKeyed(existing, "existing")
        val keyedIncoming = ensureKeyed(incoming, "incoming")

        val merged = mutableListOf<Message>()
        val seenKeys = HashSet<String>(keyedExisting.size + keyedIncoming.size)

        for (msg in keyedExisting) {
            if (seenKeys.add(msg.sourceMessageKey)) {
                merged.add(msg)
            }
        }

        var added = 0
        var skipped = 0
        for (msg in keyedIncoming) {
            if (seenKeys.add(msg.sourceMessageKey)) {
                merged.add(msg)
                added++
            } else {
                skipped++
            }
        }

        val reindexed = merged.mapIndexed { idx, msg -> msg.copy(index = idx + 1) }
        return MessageMergeResult(
            messages = reindexed,
            addedCount = added,
            skippedDuplicateCount = skipped
        )
    }

    /**
     * Preserves pre-assigned conversationId/sourceMessageKey when valid, and backfills
     * missing keys (e.g., rows migrated from Room schema v1) per conversation group.
     */
    private fun ensureKeyed(messages: List<Message>, defaultHint: String): List<Message> {
        if (messages.isEmpty()) return emptyList()
        val needsBackfill = messages.any { it.conversationId.isBlank() || it.sourceMessageKey.isBlank() }
        if (!needsBackfill) return messages

        val fallbackConvId by lazy { fallbackConversationId(messages, defaultHint) }
        val occurrences = HashMap<Triple<String, String, String>, Int>()
        return messages.map { msg ->
            val convId = msg.conversationId.ifBlank { fallbackConvId }
            val normText = normalizedText(msg.text)
            val bucket = Triple(convId, msg.role.name, normText)
            val occ = occurrences[bucket] ?: 0
            occurrences[bucket] = occ + 1
            val key = msg.sourceMessageKey.ifBlank {
                DeterministicId.of("msg", convId, msg.role.name, normText, occ.toString())
            }
            msg.copy(conversationId = convId, sourceMessageKey = key)
        }
    }
}
