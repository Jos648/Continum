package com.projectmemory.app.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.withTransaction
import com.projectmemory.core.engine.Engine
import com.projectmemory.core.engine.MessageMerger
import com.projectmemory.core.importer.ChatReader
import com.projectmemory.core.importer.ZipImporter
import com.projectmemory.core.model.CodeBlock
import com.projectmemory.core.model.Confidence
import com.projectmemory.core.model.ImportWarning
import com.projectmemory.core.model.Item
import com.projectmemory.core.model.Memory
import com.projectmemory.core.model.Message
import com.projectmemory.core.model.Role
import com.projectmemory.core.model.Status
import com.projectmemory.core.model.Type
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlin.coroutines.coroutineContext

data class ImportOutcome(
    val importedMessages: Int,
    val addedMessages: Int,
    val skippedDuplicates: Int,
    val extractedItems: Int,
    val maskedSecrets: Int,
    val warnings: List<ImportWarning>
)

class MemoryRepository(
    private val context: Context,
    private val database: ProjectMemoryDatabase,
    private val dao: ProjectMemoryDao = database.dao()
) {
    companion object {
        const val MAX_FILE_BYTES = 25L * 1024L * 1024L // 25 MB per file
    }

    fun observeProjects(): Flow<List<ProjectEntity>> = dao.observeProjects()
    fun observeMessages(projectId: String): Flow<List<MessageEntity>> = dao.observeMessages(projectId)
    fun observeActiveItems(projectId: String): Flow<List<MemoryItemEntity>> = dao.observeActiveItems(projectId)
    fun observeCodeBlocks(projectId: String): Flow<List<CodeBlockEntity>> = dao.observeCodeBlocks(projectId)
    fun observeLinks(projectId: String): Flow<List<LinkEntity>> = dao.observeLinks(projectId)
    fun observeWarnings(projectId: String): Flow<List<ImportWarningEntity>> = dao.observeWarnings(projectId)

    suspend fun createProject(name: String, description: String = ""): ProjectEntity =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val entity = ProjectEntity(
                id = "prj_${UUID.randomUUID().toString().replace("-", "").take(16)}",
                name = name.trim(),
                description = description.trim(),
                createdAtMs = now,
                updatedAtMs = now
            )
            dao.upsertProject(entity)
            entity
        }

    suspend fun deleteProject(projectId: String) = withContext(Dispatchers.IO) {
        dao.deleteProject(projectId)
    }

    suspend fun addManualItem(
        projectId: String,
        type: Type,
        text: String,
        status: Status?
    ) = withContext(Dispatchers.IO) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return@withContext
        val resolvedStatus = if (type == Type.GOAL || type == Type.DECISION) null else (status ?: Status.PENDING)
        val entity = MemoryItemEntity(
            projectId = projectId,
            deterministicKey = "manual_${UUID.randomUUID().toString().take(12)}",
            type = type.name,
            text = cleanText,
            sourceMessage = 0,
            updatedMessage = 0,
            confidence = Confidence.HIGH.name,
            status = resolvedStatus?.name,
            claimed = false,
            historySerialized = "Əl ilə əlavə edildi",
            isSuggestion = false,
            isUserEdited = true,
            isUserConfirmed = true,
            isDeletedByUser = false
        )
        dao.insertItem(entity)
        dao.touchProject(projectId, System.currentTimeMillis())
    }

    suspend fun editItem(
        item: MemoryItemEntity,
        newText: String,
        newType: Type,
        newStatus: Status?
    ) = withContext(Dispatchers.IO) {
        val clean = newText.trim()
        if (clean.isEmpty()) return@withContext
        val statusVal = if (newType == Type.GOAL || newType == Type.DECISION) {
            null
        } else {
            newStatus?.name ?: Status.PENDING.name
        }
        val histEntry = if (item.status != statusVal) {
            val prev = item.status ?: "null"
            val next = statusVal ?: "null"
            listOf(item.historySerialized, "$prev -> $next (əl ilə)").filter { it.isNotBlank() }.joinToString("\n")
        } else {
            item.historySerialized
        }
        dao.updateItem(
            item.copy(
                type = newType.name,
                text = clean,
                status = statusVal,
                claimed = false,
                confidence = Confidence.HIGH.name,
                historySerialized = histEntry,
                isSuggestion = false,
                isUserEdited = true,
                isUserConfirmed = true
            )
        )
        dao.touchProject(item.projectId, System.currentTimeMillis())
    }

    suspend fun confirmSuggestion(item: MemoryItemEntity) = withContext(Dispatchers.IO) {
        val nextStatus = if (item.claimed) Status.COMPLETED.name else item.status
        val note = if (item.claimed) "AI iddiası istifadəçi tərəfindən təsdiqləndi (COMPLETED)" else "İstifadəçi tərəfindən təsdiqləndi"
        dao.updateItem(
            item.copy(
                status = nextStatus,
                isSuggestion = false,
                isUserConfirmed = true,
                claimed = false,
                confidence = Confidence.HIGH.name,
                historySerialized = listOf(item.historySerialized, note)
                    .filter { it.isNotBlank() }
                    .joinToString("\n")
            )
        )
        dao.touchProject(item.projectId, System.currentTimeMillis())
    }

    suspend fun softDeleteItem(item: MemoryItemEntity) = withContext(Dispatchers.IO) {
        // Tombstone keeps the item deleted across future re-imports.
        dao.updateItem(item.copy(isDeletedByUser = true, isUserEdited = true))
        dao.touchProject(item.projectId, System.currentTimeMillis())
    }

    suspend fun importUris(
        projectId: String,
        uris: List<Uri>,
        titleFilter: String? = null,
        appendToExisting: Boolean = false
    ): ImportOutcome = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val incomingMessages = mutableListOf<Message>()
        val collectedWarnings = mutableListOf<ImportWarning>()

        for (uri in uris) {
            coroutineContext.ensureActive()
            val name = resolveDisplayName(uri) ?: "imported_file"
            val declaredSize = resolveFileSize(uri)
            if (declaredSize > MAX_FILE_BYTES) {
                collectedWarnings.add(
                    ImportWarning(
                        "FILE_TOO_LARGE",
                        "$name 25 MB limitini aşdı və ötürüldü.",
                        name
                    )
                )
                continue
            }

            try {
                val lower = name.lowercase()
                val mime = resolver.getType(uri)?.lowercase().orEmpty()
                val isZip = lower.endsWith(".zip") || mime == "application/zip" || mime == "application/x-zip-compressed"
                val isPdf = PdfBoxAndroidExtractor.isPdfMimeOrName(context, uri, name)

                val parsed = when {
                    isZip -> {
                        resolver.openInputStream(uri)?.use { stream ->
                            ZipImporter.importZip(stream, name, titleFilter?.takeIf { it.isNotBlank() })
                        } ?: error("Fayl axını açılmadı")
                    }
                    isPdf -> {
                        resolver.openInputStream(uri)?.use { stream ->
                            PdfBoxAndroidExtractor.extract(context, stream, name)
                        } ?: error("PDF axını açılmadı")
                    }
                    else -> {
                        val bytes = resolver.openInputStream(uri)?.use { stream ->
                            readLimited(stream, MAX_FILE_BYTES)
                        } ?: error("Fayl axını açılmadı")
                        if (bytes == null) {
                            collectedWarnings.add(
                                ImportWarning("FILE_TOO_LARGE", "$name 25 MB limitini aşdı.", name)
                            )
                            continue
                        }
                        val text = bytes.toString(StandardCharsets.UTF_8)
                        ChatReader.readDetailed(text, titleFilter?.takeIf { it.isNotBlank() }, name)
                    }
                }

                incomingMessages.addAll(parsed.messages)
                collectedWarnings.addAll(parsed.warnings)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                collectedWarnings.add(
                    ImportWarning(
                        "READ_ERROR",
                        "$name oxunarkən xəta: ${e.message ?: "naməlum xəta"}",
                        name
                    )
                )
            }
        }

        coroutineContext.ensureActive()

        // Single atomic Room transaction for read + dedup merge + edit preservation + write.
        database.withTransaction {
            val existingMessages = if (appendToExisting) {
                dao.getMessagesOnce(projectId).map {
                    Message(
                        index = it.messageIndex,
                        role = runCatching { Role.valueOf(it.role) }.getOrDefault(Role.UNKNOWN),
                        text = it.text,
                        conversationTitle = it.conversationTitle,
                        conversationId = it.conversationId,
                        sourceMessageKey = it.sourceMessageKey
                    )
                }
            } else {
                emptyList()
            }

            // Never wipe existing messages when a merge/append attempt yields zero valid messages.
            if (appendToExisting && incomingMessages.isEmpty() && existingMessages.isNotEmpty()) {
                val warnEntities = collectedWarnings.map {
                    ImportWarningEntity(
                        projectId = projectId,
                        code = it.code,
                        message = it.message,
                        fileName = it.fileName
                    )
                }
                dao.clearWarnings(projectId)
                dao.insertWarnings(warnEntities)
                dao.touchProject(projectId, System.currentTimeMillis())
                val existingItemCount = dao.getAllItemsIncludingDeleted(projectId)
                    .count { !it.isDeletedByUser && !it.isSuggestion }
                return@withTransaction ImportOutcome(
                    importedMessages = existingMessages.size,
                    addedMessages = 0,
                    skippedDuplicates = 0,
                    extractedItems = existingItemCount,
                    maskedSecrets = 0,
                    warnings = collectedWarnings
                )
            }

            val mergeResult = MessageMerger.merge(existingMessages, incomingMessages)
            val reindexed = mergeResult.messages
            val memory = Engine.analyze(reindexed, collectedWarnings)

            val existingRows = dao.getAllItemsIncludingDeleted(projectId)
            val existingDomain = existingRows.map { it.toDomain() }
            val existingRowIds = existingRows.associate { it.deterministicKey to it.rowId }
            val protectedKeys = existingRows
                .filter { it.isUserEdited || it.isUserConfirmed || it.isDeletedByUser }
                .map { it.deterministicKey }
                .toSet()

            val mergedItems = Engine.mergePreservingEdits(existingDomain, memory.items)
            val mergedKeys = mergedItems.map { it.id }.toSet()

            val suggestionEntities = memory.suggestions
                .filter { it.id !in mergedKeys && it.id !in protectedKeys }
                .distinctBy { it.id }
                .map { it.toEntity(projectId, isSuggestion = true, existingRowId = existingRowIds[it.id] ?: 0L) }

            val itemEntities = (mergedItems.map {
                it.toEntity(projectId, isSuggestion = false, existingRowId = existingRowIds[it.id] ?: 0L)
            } + suggestionEntities).distinctBy { it.deterministicKey }

            val msgEntities = reindexed.map {
                MessageEntity(
                    projectId = projectId,
                    messageIndex = it.index,
                    role = it.role.name,
                    text = it.text,
                    conversationTitle = it.conversationTitle,
                    conversationId = it.conversationId,
                    sourceMessageKey = it.sourceMessageKey
                )
            }

            val codeEntities = memory.codeBlocks.map {
                CodeBlockEntity(
                    projectId = projectId,
                    language = it.language,
                    raw = it.raw,
                    sourceMessage = it.sourceMessage
                )
            }

            val linkEntities = memory.links.map { LinkEntity(projectId = projectId, url = it) }
            val warnEntities = collectedWarnings.map {
                ImportWarningEntity(projectId = projectId, code = it.code, message = it.message, fileName = it.fileName)
            }

            dao.replaceAnalysisPreservingEdits(
                projectId = projectId,
                messages = msgEntities,
                mergedItems = itemEntities,
                codeBlocks = codeEntities,
                links = linkEntities,
                warnings = warnEntities,
                nowMs = System.currentTimeMillis()
            )

            ImportOutcome(
                importedMessages = reindexed.size,
                addedMessages = mergeResult.addedCount,
                skippedDuplicates = mergeResult.skippedDuplicateCount,
                extractedItems = itemEntities.count { !it.isDeletedByUser && !it.isSuggestion },
                maskedSecrets = memory.maskedSecretCount,
                warnings = collectedWarnings
            )
        }
    }

    suspend fun buildPromptAsync(
        items: List<MemoryItemEntity>,
        codeBlocks: List<CodeBlockEntity>,
        links: List<LinkEntity>,
        messages: List<MessageEntity>,
        lastCount: Int
    ): Pair<String, Int> = withContext(Dispatchers.Default) {
        coroutineContext.ensureActive()
        val result = buildPrompt(items, codeBlocks, links, messages, lastCount)
        coroutineContext.ensureActive()
        result
    }

    fun buildPrompt(
        items: List<MemoryItemEntity>,
        codeBlocks: List<CodeBlockEntity>,
        links: List<LinkEntity>,
        messages: List<MessageEntity>,
        lastCount: Int
    ): Pair<String, Int> {
        val domainItems = items.filter { !it.isDeletedByUser && !it.isSuggestion }.map { it.toDomain() }
        val suggestions = items.filter { !it.isDeletedByUser && it.isSuggestion }.map { it.toDomain() }
        val domainCode = codeBlocks.map { CodeBlock(it.language, it.raw, it.sourceMessage) }
        val domainMessages = messages.map {
            Message(
                index = it.messageIndex,
                role = runCatching { Role.valueOf(it.role) }.getOrDefault(Role.UNKNOWN),
                text = it.text,
                conversationTitle = it.conversationTitle,
                conversationId = it.conversationId,
                sourceMessageKey = it.sourceMessageKey
            )
        }
        val maskCount = Engine.countSecrets(domainMessages)
        val memory = Memory(
            items = domainItems,
            suggestions = suggestions,
            code = domainCode.map { it.raw },
            links = links.map { it.url },
            messages = domainMessages,
            codeBlocks = domainCode,
            maskedSecretCount = maskCount
        )
        return Engine.prompt(memory, lastCount = lastCount) to maskCount
    }

    private fun resolveDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun resolveFileSize(uri: Uri): Long = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
        } ?: -1L
    }.getOrDefault(-1L)

    private fun readLimited(stream: InputStream, maxBytes: Long): ByteArray? {
        val buffer = ByteArray(8192)
        val out = ByteArrayOutputStream()
        var total = 0L
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun MemoryItemEntity.toDomain(): Item = Item(
        type = runCatching { Type.valueOf(type) }.getOrDefault(Type.TASK),
        text = text,
        source = sourceMessage,
        confidence = runCatching { Confidence.valueOf(confidence) }.getOrDefault(Confidence.LOW),
        status = status?.let { runCatching { Status.valueOf(it) }.getOrNull() },
        updated = updatedMessage,
        claimed = claimed,
        history = historySerialized.split("\n").filter { it.isNotBlank() }.toMutableList(),
        id = deterministicKey,
        isUserEdited = isUserEdited,
        isUserConfirmed = isUserConfirmed,
        isDeletedByUser = isDeletedByUser
    )

    private fun Item.toEntity(
        projectId: String,
        isSuggestion: Boolean,
        existingRowId: Long
    ): MemoryItemEntity = MemoryItemEntity(
        rowId = existingRowId,
        projectId = projectId,
        deterministicKey = id,
        type = type.name,
        text = text,
        sourceMessage = source,
        updatedMessage = updated,
        confidence = confidence.name,
        status = status?.name,
        claimed = claimed,
        historySerialized = history.joinToString("\n"),
        isSuggestion = isSuggestion,
        isUserEdited = isUserEdited,
        isUserConfirmed = isUserConfirmed,
        isDeletedByUser = isDeletedByUser
    )
}
