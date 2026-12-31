package com.projectmemory.app.data

import android.content.Context
import android.net.Uri
import com.projectmemory.core.model.ImportResult
import com.projectmemory.core.model.ImportWarning
import com.projectmemory.core.model.SourceFormat
import com.projectmemory.core.importer.ChatReader
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.InputStream

/**
 * Offline PDF text-layer extractor powered by Apache-2.0 pdfbox-android.
 * OCR is intentionally NOT included; scanned PDFs emit a clear warning.
 */
object PdfBoxAndroidExtractor {
    private const val MAX_PAGES = 300
    private const val MIN_TEXT_CHARS = 20

    @Volatile
    private var initialized = false

    private fun ensureInit(context: Context) {
        if (!initialized) {
            synchronized(this) {
                if (!initialized) {
                    PDFBoxResourceLoader.init(context.applicationContext)
                    initialized = true
                }
            }
        }
    }

    fun extract(context: Context, input: InputStream, fileName: String?): ImportResult {
        return try {
            ensureInit(context)
            PDDocument.load(input).use { doc ->
                val pageCount = doc.numberOfPages
                if (pageCount == 0) {
                    return ImportResult(
                        messages = emptyList(),
                        warnings = listOf(ImportWarning("PDF_EMPTY", "PDF sənədində səhifə yoxdur.", fileName)),
                        format = SourceFormat.PDF
                    )
                }

                val stripper = PDFTextStripper()
                stripper.startPage = 1
                stripper.endPage = minOf(pageCount, MAX_PAGES)
                val extracted = stripper.getText(doc).orEmpty().trim()
                val nonWhitespaceLen = extracted.count { !it.isWhitespace() }

                val warnings = mutableListOf<ImportWarning>()
                if (pageCount > MAX_PAGES) {
                    warnings.add(
                        ImportWarning(
                            "PDF_PAGE_LIMIT",
                            "PDF $MAX_PAGES səhifə ilə məhdudlaşdırıldı (ümumi: $pageCount).",
                            fileName
                        )
                    )
                }

                if (nonWhitespaceLen < MIN_TEXT_CHARS) {
                    warnings.add(
                        ImportWarning(
                            "SCANNED_PDF",
                            "Skan edilmiş PDF ola bilər — mətn qatı boşdur. OCR ilk versiyada yoxdur.",
                            fileName
                        )
                    )
                    return ImportResult(emptyList(), warnings, SourceFormat.PDF)
                }

                val parsed = ChatReader.readDetailed(extracted, fileName = fileName)
                ImportResult(
                    messages = parsed.messages,
                    warnings = warnings + parsed.warnings,
                    format = SourceFormat.PDF,
                    availableTitles = parsed.availableTitles
                )
            }
        } catch (e: Exception) {
            ImportResult(
                messages = emptyList(),
                warnings = listOf(
                    ImportWarning(
                        "PDF_ERROR",
                        "PDF oxuna bilmədi: ${e.message ?: "naməlum xəta"}",
                        fileName
                    )
                ),
                format = SourceFormat.PDF
            )
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun isPdfMimeOrName(context: Context, uri: Uri, fileName: String?): Boolean {
        val lower = fileName?.lowercase().orEmpty()
        if (lower.endsWith(".pdf")) return true
        val mime = context.contentResolver.getType(uri)?.lowercase().orEmpty()
        return mime == "application/pdf"
    }
}
