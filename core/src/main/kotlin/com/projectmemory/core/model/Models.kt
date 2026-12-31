package com.projectmemory.core.model

import com.projectmemory.core.util.DeterministicId

enum class Role { USER, ASSISTANT, UNKNOWN }
enum class Type { GOAL, TASK, DECISION, ERROR, RISK }
enum class Status { PENDING, IN_PROGRESS, BLOCKED, COMPLETED, CANCELLED }
enum class Confidence { HIGH, MEDIUM, LOW }
enum class Kind {
    CANCEL,
    REOPEN,
    NOT_DONE,
    CLEAN,
    REQUEST,
    DECISION,
    FUTURE,
    DONE,
    IMPERATIVE,
    ERROR,
    RISK,
    GOAL,
    IN_PROGRESS,
    BLOCKED,
    TASK
}

enum class SourceFormat {
    CHATGPT_JSON,
    CLAUDE_JSON,
    GEMINI_UNSUPPORTED,
    TEXT,
    MARKDOWN,
    HTML,
    ZIP,
    PDF,
    UNKNOWN
}

data class Message(
    val index: Int,
    val role: Role,
    val text: String,
    val conversationTitle: String? = null,
    val branchId: String? = null,
    val conversationId: String = "",
    val sourceMessageKey: String = ""
)

data class CodeBlock(
    val language: String,
    val raw: String,
    val sourceMessage: Int
)

data class Item(
    val type: Type,
    val text: String,
    val source: Int,
    val confidence: Confidence,
    var status: Status? = null,
    var updated: Int = source,
    var claimed: Boolean = false, // AI "etdim" deyib, istifadəçi təsdiqləməyib
    val history: MutableList<String> = mutableListOf(),
    val id: String = computeKey(type, text),
    var isUserEdited: Boolean = false,
    var isUserConfirmed: Boolean = false,
    var isDeletedByUser: Boolean = false
) {
    companion object {
        fun computeKey(type: Type, text: String): String =
            DeterministicId.of("itm", type.name, text.trim().lowercase())
    }
}

data class ImportWarning(
    val code: String,
    val message: String,
    val fileName: String? = null
)

data class ImportResult(
    val messages: List<Message>,
    val warnings: List<ImportWarning> = emptyList(),
    val format: SourceFormat = SourceFormat.UNKNOWN,
    val availableTitles: List<String> = emptyList()
)

data class Memory(
    val items: List<Item>,
    val suggestions: List<Item>,
    val code: List<String>,
    val links: List<String>,
    val messages: List<Message>,
    val codeBlocks: List<CodeBlock> = emptyList(),
    val warnings: List<ImportWarning> = emptyList(),
    val maskedSecretCount: Int = 0
)
