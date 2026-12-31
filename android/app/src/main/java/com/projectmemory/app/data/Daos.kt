package com.projectmemory.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectMemoryDao {
    @Query("SELECT * FROM projects ORDER BY updatedAtMs DESC")
    fun observeProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
    suspend fun getProject(projectId: String): ProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProject(project: ProjectEntity)

    @Query("DELETE FROM projects WHERE id = :projectId")
    suspend fun deleteProject(projectId: String)

    @Query("SELECT * FROM messages WHERE projectId = :projectId ORDER BY messageIndex ASC")
    fun observeMessages(projectId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE projectId = :projectId ORDER BY messageIndex ASC")
    suspend fun getMessagesOnce(projectId: String): List<MessageEntity>

    @Query("SELECT * FROM memory_items WHERE projectId = :projectId AND isDeletedByUser = 0 ORDER BY updatedMessage DESC, rowId ASC")
    fun observeActiveItems(projectId: String): Flow<List<MemoryItemEntity>>

    @Query("SELECT * FROM memory_items WHERE projectId = :projectId ORDER BY rowId ASC")
    suspend fun getAllItemsIncludingDeleted(projectId: String): List<MemoryItemEntity>

    @Query("SELECT * FROM code_blocks WHERE projectId = :projectId ORDER BY sourceMessage ASC, rowId ASC")
    fun observeCodeBlocks(projectId: String): Flow<List<CodeBlockEntity>>

    @Query("SELECT * FROM links WHERE projectId = :projectId ORDER BY rowId ASC")
    fun observeLinks(projectId: String): Flow<List<LinkEntity>>

    @Query("SELECT * FROM import_warnings WHERE projectId = :projectId ORDER BY rowId DESC")
    fun observeWarnings(projectId: String): Flow<List<ImportWarningEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessages(messages: List<MessageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItems(items: List<MemoryItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItem(item: MemoryItemEntity)

    @Update
    suspend fun updateItem(item: MemoryItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCodeBlocks(blocks: List<CodeBlockEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLinks(links: List<LinkEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWarnings(warnings: List<ImportWarningEntity>)

    @Query("DELETE FROM messages WHERE projectId = :projectId")
    suspend fun clearMessages(projectId: String)

    @Query("DELETE FROM memory_items WHERE projectId = :projectId AND isUserEdited = 0 AND isUserConfirmed = 0 AND isDeletedByUser = 0")
    suspend fun clearUneditedItems(projectId: String)

    @Query("DELETE FROM code_blocks WHERE projectId = :projectId")
    suspend fun clearCodeBlocks(projectId: String)

    @Query("DELETE FROM links WHERE projectId = :projectId")
    suspend fun clearLinks(projectId: String)

    @Query("DELETE FROM import_warnings WHERE projectId = :projectId")
    suspend fun clearWarnings(projectId: String)

    @Query("UPDATE projects SET updatedAtMs = :nowMs WHERE id = :projectId")
    suspend fun touchProject(projectId: String, nowMs: Long)

    @Transaction
    suspend fun replaceAnalysisPreservingEdits(
        projectId: String,
        messages: List<MessageEntity>,
        mergedItems: List<MemoryItemEntity>,
        codeBlocks: List<CodeBlockEntity>,
        links: List<LinkEntity>,
        warnings: List<ImportWarningEntity>,
        nowMs: Long
    ) {
        clearMessages(projectId)
        insertMessages(messages)

        // Preserve all user-edited, user-confirmed, and user-deleted rows unconditionally.
        clearUneditedItems(projectId)
        insertItems(mergedItems)

        clearCodeBlocks(projectId)
        insertCodeBlocks(codeBlocks)

        clearLinks(projectId)
        insertLinks(links)

        clearWarnings(projectId)
        insertWarnings(warnings)

        touchProject(projectId, nowMs)
    }
}
