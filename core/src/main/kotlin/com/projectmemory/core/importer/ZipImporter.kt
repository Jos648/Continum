package com.projectmemory.core.importer

import com.projectmemory.core.model.ImportResult
import com.projectmemory.core.model.ImportWarning
import com.projectmemory.core.model.Message
import com.projectmemory.core.model.SourceFormat
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Offline ZIP importer built solely on java.util.zip.ZipInputStream.
 * Guards against ZIP-slip path traversal, excessive entry counts, and ZIP bombs.
 */
object ZipImporter {
    const val DEFAULT_MAX_ENTRIES = 200
    const val DEFAULT_MAX_ENTRY_BYTES = 20L * 1024L * 1024L // 20 MB
    const val DEFAULT_MAX_TOTAL_BYTES = 50L * 1024L * 1024L // 50 MB

    private val supportedExtensions = setOf("json", "txt", "md", "markdown", "html", "htm")

    fun importZip(
        input: InputStream,
        zipFileName: String? = null,
        title: String? = null,
        maxEntries: Int = DEFAULT_MAX_ENTRIES,
        maxEntryBytes: Long = DEFAULT_MAX_ENTRY_BYTES,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES
    ): ImportResult {
        val messages = mutableListOf<Message>()
        val warnings = mutableListOf<ImportWarning>()
        val titles = LinkedHashSet<String>()
        var entryCount = 0
        var totalBytes = 0L
        var skippedUnsupported = 0

        try {
            ZipInputStream(input).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    entryCount++
                    if (entryCount > maxEntries) {
                        warnings.add(
                            ImportWarning(
                                "ZIP_TOO_MANY_ENTRIES",
                                "ZIP daxilində $maxEntries-dən çox fayl var; qalanları dayandırıldı.",
                                zipFileName
                            )
                        )
                        break
                    }
                    if (entry.isDirectory) {
                        zis.closeEntry()
                        continue
                    }

                    val safePath = sanitizeZipPath(entry.name)
                    if (safePath == null) {
                        warnings.add(
                            ImportWarning(
                                "ZIP_UNSAFE_PATH",
                                "Təhlükəli ZIP yolu rədd edildi: ${entry.name}",
                                zipFileName
                            )
                        )
                        zis.closeEntry()
                        continue
                    }

                    val lower = safePath.lowercase(Locale.ROOT)
                    val ext = lower.substringAfterLast('.', "")
                    if (ext !in supportedExtensions) {
                        skippedUnsupported++
                        zis.closeEntry()
                        continue
                    }

                    if (lower.endsWith("manifest.json")) {
                        // Claude exports sometimes include manifest.json metadata; skip message extraction cleanly.
                        zis.closeEntry()
                        continue
                    }

                    val remaining = maxTotalBytes - totalBytes
                    if (remaining <= 0L) {
                        warnings.add(
                            ImportWarning(
                                "ZIP_SIZE_LIMIT",
                                "ZIP ümumi ölçü limitini (${maxTotalBytes / (1024 * 1024)} MB) aşdı.",
                                zipFileName
                            )
                        )
                        zis.closeEntry()
                        break
                    }

                    val limit = minOf(maxEntryBytes, remaining)
                    val bytes = readLimited(zis, limit)
                    if (bytes == null) {
                        warnings.add(
                            ImportWarning(
                                "ZIP_ENTRY_TOO_LARGE",
                                "ZIP faylı ölçü limitini aşdı və ötürüldü: $safePath",
                                zipFileName
                            )
                        )
                        zis.closeEntry()
                        continue
                    }

                    totalBytes += bytes.size.toLong()
                    val text = bytes.toString(StandardCharsets.UTF_8)
                    val parsed = ChatReader.readDetailed(text, title, safePath)
                    warnings.addAll(parsed.warnings)
                    titles.addAll(parsed.availableTitles)
                    messages.addAll(parsed.messages)
                    zis.closeEntry()
                }
            }
        } catch (e: Exception) {
            warnings.add(
                ImportWarning(
                    "ZIP_CORRUPT",
                    "ZIP arxivi oxuna bilmədi: ${e.message ?: "naməlum xəta"}",
                    zipFileName
                )
            )
        }

        if (skippedUnsupported > 0) {
            warnings.add(
                ImportWarning(
                    "ZIP_SKIPPED_FILES",
                    "$skippedUnsupported dəstəklənməyən fayl ötürüldü.",
                    zipFileName
                )
            )
        }

        if (messages.isEmpty() && warnings.isEmpty()) {
            warnings.add(ImportWarning("ZIP_EMPTY", "ZIP daxilində söhbət tapılmadı.", zipFileName))
        }

        val reindexed = messages.mapIndexed { idx, msg -> msg.copy(index = idx + 1) }
        return ImportResult(
            messages = reindexed,
            warnings = warnings,
            format = SourceFormat.ZIP,
            availableTitles = titles.toList()
        )
    }

    internal fun sanitizeZipPath(rawName: String): String? {
        if (rawName.isBlank() || '\u0000' in rawName) return null
        val normalized = rawName.replace('\\', '/')
        if (normalized.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(normalized)) return null
        val segments = normalized.split('/')
        if (segments.any { it == ".." }) return null
        val cleaned = segments.filter { it.isNotEmpty() && it != "." }.joinToString("/")
        return cleaned.ifEmpty { null }
    }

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
}
