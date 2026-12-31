package com.projectmemory.app.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("projectId"),
        Index(value = ["projectId", "conversationId"])
    ]
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val projectId: String,
    val messageIndex: Int,
    val role: String,
    val text: String,
    val conversationTitle: String? = null,
    val conversationId: String = "",
    val sourceMessageKey: String = ""
)

@Entity(
    tableName = "memory_items",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("projectId"),
        Index(value = ["projectId", "deterministicKey"], unique = true)
    ]
)
data class MemoryItemEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val projectId: String,
    val deterministicKey: String,
    val type: String,
    val text: String,
    val sourceMessage: Int,
    val updatedMessage: Int,
    val confidence: String,
    val status: String? = null,
    val claimed: Boolean = false,
    val historySerialized: String = "",
    val isSuggestion: Boolean = false,
    val isUserEdited: Boolean = false,
    val isUserConfirmed: Boolean = false,
    val isDeletedByUser: Boolean = false
)

@Entity(
    tableName = "code_blocks",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class CodeBlockEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val projectId: String,
    val language: String,
    val raw: String,
    val sourceMessage: Int
)

@Entity(
    tableName = "links",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class LinkEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val projectId: String,
    val url: String
)

@Entity(
    tableName = "import_warnings",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class ImportWarningEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val projectId: String,
    val code: String,
    val message: String,
    val fileName: String? = null
)
