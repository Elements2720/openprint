package org.openprint.android.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.provider.OpenableColumns
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.android.AndroidDrawDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.openprint.core.model.PaperSize
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

data class ImportedDocument(
    val file: File,
    val displayName: String,
    val mimeType: String,
    val pageCount: Int,
    val sizeBytes: Long,
    val isImageSource: Boolean
)

/**
 * Imports PDFs (streamed in 64KB chunks with zero full-file RAM load), images (with optional
 * document-scan whitening/contrast optimization), and plain text into ready-to-print PDFs.
 * Also renders single-page thumbnails using MuPDF AndroidDrawDevice with bounded memory.
 */
object DocumentImporter {

    suspend fun importUri(
        context: Context,
        uri: Uri,
        optimizeScan: Boolean = false
    ): ImportedDocument = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val rawMime = resolver.getType(uri) ?: guessMimeFromName(queryDisplayName(context, uri))
        val name = queryDisplayName(context, uri)
        val cacheDir = File(context.cacheDir, "imported_docs").apply { mkdirs() }
        // Keep cache tidy (delete older temporary imports except most recent 3)
        cleanupOldCache(cacheDir, keepCount = 3)

        val safeFileName = "doc_${System.currentTimeMillis()}"

        when {
            rawMime.contains("pdf", ignoreCase = true) || name.endsWith(".pdf", ignoreCase = true) -> {
                val target = File(cacheDir, "$safeFileName.pdf")
                resolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(target).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                } ?: throw IOException("Cannot read selected PDF file")

                val pageCount = countPdfPages(target)
                ImportedDocument(
                    file = target,
                    displayName = name,
                    mimeType = "application/pdf",
                    pageCount = pageCount,
                    sizeBytes = target.length(),
                    isImageSource = false
                )
            }

            rawMime.startsWith("image/", ignoreCase = true) -> {
                val target = File(cacheDir, "$safeFileName.pdf")
                convertImageUriToPdf(context, uri, target, PaperSize.A4, optimizeScan)
                ImportedDocument(
                    file = target,
                    displayName = name,
                    mimeType = rawMime,
                    pageCount = 1,
                    sizeBytes = target.length(),
                    isImageSource = true
                )
            }

            rawMime.startsWith("text/", ignoreCase = true) -> {
                val text = resolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                    val chars = CharArray(512 * 1024)
                    val read = reader.read(chars)
                    if (read > 0) String(chars, 0, read) else ""
                } ?: throw IOException("Cannot read text file")
                val target = File(cacheDir, "$safeFileName.pdf")
                val pages = convertTextToPdf(text, target, PaperSize.A4)
                ImportedDocument(
                    file = target,
                    displayName = name,
                    mimeType = "text/plain",
                    pageCount = pages,
                    sizeBytes = target.length(),
                    isImageSource = false
                )
            }

            else -> {
                // Attempt to copy and open via MuPDF (handles XPS, CBZ, EPUB, SVG, JPEG/PNG fallback)
                val ext = name.substringAfterLast('.', "pdf").take(8)
                val target = File(cacheDir, "$safeFileName.$ext")
                resolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(target).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                } ?: throw IOException("Cannot open selected file")
                val pageCount = countPdfPages(target)
                ImportedDocument(
                    file = target,
                    displayName = name,
                    mimeType = rawMime,
                    pageCount = pageCount,
                    sizeBytes = target.length(),
                    isImageSource = false
                )
            }
        }
    }

    suspend fun importPlainText(
        context: Context,
        title: String,
        text: String
    ): ImportedDocument = withContext(Dispatchers.IO) {
        val cacheDir = File(context.cacheDir, "imported_docs").apply { mkdirs() }
        val target = File(cacheDir, "shared_text_${System.currentTimeMillis()}.pdf")
        val pages = convertTextToPdf(text, target, PaperSize.A4)
        ImportedDocument(
            file = target,
            displayName = title.ifBlank { "Shared Note.pdf" },
            mimeType = "text/plain",
            pageCount = pages,
            sizeBytes = target.length(),
            isImageSource = false
        )
    }

    fun countPdfPages(file: File): Int {
        val doc = Document.openDocument(file.absolutePath)
        return try {
            if (doc.needsPassword()) {
                throw IOException("PDF is password-protected. Please unlock it first.")
            }
            val count = doc.countPages()
            if (count <= 0) throw IOException("Document contains 0 readable pages")
            count
        } finally {
            doc.destroy()
        }
    }

    /**
     * Renders a single preview page bitmap capped at [maxWidthPx] so previewing a 500-page PDF
     * stays under ~3 MB RAM.
     */
    suspend fun renderPreviewPage(
        file: File,
        pageIndexZeroBased: Int,
        maxWidthPx: Int = 900,
        optimizeScan: Boolean = false
    ): Bitmap? = withContext(Dispatchers.IO) {
        val doc = runCatching { Document.openDocument(file.absolutePath) }.getOrNull() ?: return@withContext null
        try {
            val count = doc.countPages()
            if (pageIndexZeroBased !in 0 until count) return@withContext null
            val page = doc.loadPage(pageIndexZeroBased)
            try {
                val bounds = page.bounds
                val pageW = (bounds.x1 - bounds.x0).coerceAtLeast(1f)
                val pageH = (bounds.y1 - bounds.y0).coerceAtLeast(1f)
                val scale = (maxWidthPx.toFloat() / pageW).coerceIn(0.2f, 3.0f)
                val bmpW = (pageW * scale).toInt().coerceIn(64, maxWidthPx)
                val bmpH = (pageH * scale).toInt().coerceIn(64, 2400)

                val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                val ctm = Matrix(scale, 0f, 0f, scale, -bounds.x0 * scale, -bounds.y0 * scale)
                val dev = AndroidDrawDevice(bitmap, 0, 0)
                try {
                    page.run(dev, ctm, null)
                    dev.close()
                } finally {
                    dev.destroy()
                }

                if (optimizeScan) applyScanWhiteningInPlace(bitmap)
                bitmap
            } finally {
                page.destroy()
            }
        } catch (_: Exception) {
            null
        } finally {
            doc.destroy()
        }
    }

    /**
     * Converts a photo/image into a single-page PDF scaled nicely to A4, with optional
     * document-scan background whitening (great for photographed lecture notes/receipts).
     */
    private fun convertImageUriToPdf(
        context: Context,
        uri: Uri,
        outFile: File,
        paperSize: PaperSize,
        optimizeScan: Boolean
    ) {
        // First read bounds to avoid loading a 50MP camera photo uncompressed into RAM
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, boundsOpts)
        }
        val maxDim = 2480 // A4 at 300 DPI
        var sample = 1
        while (boundsOpts.outWidth / sample > maxDim * 2 || boundsOpts.outHeight / sample > maxDim * 2) {
            sample *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = optimizeScan
        }
        val bitmap = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: throw IOException("Could not decode image")

        try {
            if (optimizeScan) applyScanWhiteningInPlace(bitmap)

            val doc = PdfDocument()
            val landscapeImg = bitmap.width > bitmap.height
            val pageW = if (landscapeImg) paperSize.heightPt.toInt() else paperSize.widthPt.toInt()
            val pageH = if (landscapeImg) paperSize.widthPt.toInt() else paperSize.heightPt.toInt()
            val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create())
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            val margin = 18f
            val availW = pageW - 2 * margin
            val availH = pageH - 2 * margin
            val scale = minOf(availW / bitmap.width, availH / bitmap.height)
            val drawW = bitmap.width * scale
            val drawH = bitmap.height * scale
            val left = (pageW - drawW) / 2f
            val top = (pageH - drawH) / 2f

            canvas.drawBitmap(bitmap, null, RectF(left, top, left + drawW, top + drawH), Paint(Paint.FILTER_BITMAP_FLAG))
            doc.finishPage(page)
            FileOutputStream(outFile).use { doc.writeTo(it) }
            doc.close()
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Enhances photographed documents: boosts contrast, whitens grey/shadowed paper background,
     * and sharpens dark ink for clean monochrome laser printing.
     */
    fun applyScanWhiteningInPlace(bitmap: Bitmap) {
        val mutable = if (bitmap.isMutable) bitmap else return
        val canvas = Canvas(mutable)
        // High-contrast grayscale + bright lift turns dim grey paper white while keeping ink black
        val contrast = 1.65f
        val brightness = 38f
        val matrix = ColorMatrix().apply {
            setSaturation(0f)
            postConcat(
                ColorMatrix(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, brightness,
                        0f, contrast, 0f, 0f, brightness,
                        0f, 0f, contrast, 0f, brightness,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) }
        canvas.drawBitmap(mutable, 0f, 0f, paint)
    }

    private fun convertTextToPdf(text: String, outFile: File, paperSize: PaperSize): Int {
        val doc = PdfDocument()
        val pageW = paperSize.widthPt.toInt()
        val pageH = paperSize.heightPt.toInt()
        val margin = 42f
        val usableWidth = pageW - 2 * margin
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 12f
        }
        val lineHeight = 18f

        val wrappedLines = mutableListOf<String>()
        for (paragraph in text.lines()) {
            if (paragraph.isEmpty()) {
                wrappedLines += ""
                continue
            }
            var start = 0
            while (start < paragraph.length) {
                val count = paint.breakText(paragraph, start, paragraph.length, true, usableWidth, null)
                    .coerceAtLeast(1)
                wrappedLines += paragraph.substring(start, start + count)
                start += count
            }
        }
        if (wrappedLines.isEmpty()) wrappedLines += ""

        val linesPerPage = ((pageH - 2 * margin) / lineHeight).toInt().coerceAtLeast(1)
        val chunks = wrappedLines.chunked(linesPerPage)
        chunks.forEachIndexed { idx, pageLines ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, idx + 1).create())
            val c = page.canvas
            c.drawColor(Color.WHITE)
            var y = margin + lineHeight
            for (line in pageLines) {
                c.drawText(line, margin, y, paint)
                y += lineHeight
            }
            doc.finishPage(page)
        }
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return chunks.size
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        val cursor = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        }.getOrNull()
        cursor?.use {
            if (it.moveToFirst()) {
                val idx = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val found = it.getString(idx)
                    if (!found.isNullOrBlank()) return found
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "Document.pdf"
    }

    private fun guessMimeFromName(name: String): String = when {
        name.endsWith(".pdf", true) -> "application/pdf"
        name.endsWith(".png", true) -> "image/png"
        name.endsWith(".jpg", true) || name.endsWith(".jpeg", true) -> "image/jpeg"
        name.endsWith(".webp", true) -> "image/webp"
        name.endsWith(".txt", true) -> "text/plain"
        else -> "application/pdf"
    }

    private fun cleanupOldCache(dir: File, keepCount: Int) {
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        files.drop(keepCount).forEach { runCatching { it.delete() } }
    }
}
