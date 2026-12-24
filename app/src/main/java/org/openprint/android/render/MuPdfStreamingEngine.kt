package org.openprint.android.render

import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.DocumentWriter
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.Rect
import com.artifex.mupdf.fitz.SeekableOutputStream
import com.artifex.mupdf.fitz.SeekableStream
import org.openprint.core.layout.LayoutPlanner
import org.openprint.core.model.ColorMode
import org.openprint.core.model.Orientation
import org.openprint.core.model.PaperSize
import org.openprint.core.model.PdlFormat
import org.openprint.core.model.PrintSettings
import org.openprint.core.model.SavedPrinter
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import kotlin.math.min

/**
 * Forward-only SeekableOutputStream adapter over any Java OutputStream (TCP socket, USB bulk pipe, etc.).
 * Used with MuPDF's streaming formats ("pcl", "ps", "pwg") so 500-page PDFs stream straight to
 * the printer one page at a time with constant RAM usage (~15-35 MB).
 */
class ForwardStreamingSeekableOutput(
    private val target: OutputStream
) : SeekableOutputStream {
    private var bytesWritten = 0L

    override fun write(b: ByteArray, off: Int, len: Int) {
        target.write(b, off, len)
        bytesWritten += len
    }

    override fun truncate() = Unit

    override fun seek(offset: Long, whence: Int): Long {
        if (whence == SeekableStream.SEEK_CUR && offset == 0L) return bytesWritten
        if (whence == SeekableStream.SEEK_SET && offset == bytesWritten) return bytesWritten
        throw IOException("Backward seek ($offset, whence=$whence) unsupported on live print stream")
    }

    override fun position(): Long = bytesWritten
}

/**
 * Random-access file-backed SeekableOutputStream for formats that rewrite headers/xrefs (PCLm, PDF).
 */
class FileSeekableOutput(file: File) : SeekableOutputStream, AutoCloseable {
    private val raf = RandomAccessFile(file, "rw").apply { setLength(0) }

    override fun write(b: ByteArray, off: Int, len: Int) {
        raf.write(b, off, len)
    }

    override fun truncate() {
        raf.setLength(raf.filePointer)
    }

    override fun seek(offset: Long, whence: Int): Long {
        val newPos = when (whence) {
            SeekableStream.SEEK_SET -> offset
            SeekableStream.SEEK_CUR -> raf.filePointer + offset
            SeekableStream.SEEK_END -> raf.length() + offset
            else -> throw IOException("Unknown seek whence: $whence")
        }
        raf.seek(newPos.coerceAtLeast(0L))
        return raf.filePointer
    }

    override fun position(): Long = raf.filePointer

    override fun close() {
        raf.close()
    }
}

/**
 * Core MuPDF streaming PDL engine.
 * Converts planned faces (supporting 1-up, 2-up, 4-up, orientation, scaling, blank padding)
 * directly into PCL 5e/5c, PostScript, PWG-Raster, PCLm, or lossless Auto-Batched PDF chunks.
 */
object MuPdfStreamingEngine {

    /**
     * Streams rendered faces directly to [outputStream] in PCL 5e/5c, PostScript, or PWG-Raster.
     * Drops each MuPDF page & pixmap immediately after streaming so huge PDFs never cause OOM.
     */
    fun streamFacesToPdl(
        sourceFile: File,
        faces: List<LayoutPlanner.PlannedSheetFace>,
        pdl: PdlFormat,
        printer: SavedPrinter,
        settings: PrintSettings,
        outputStream: OutputStream,
        isCancelled: () -> Boolean,
        onPageCompleted: (faceIndex: Int, totalFaces: Int) -> Unit
    ) {
        val formatKey = muPdfFormatKey(pdl)
        val options = buildMuPdfOptions(pdl, printer, settings)

        val doc = Document.openDocument(sourceFile.absolutePath)
        val seekable = ForwardStreamingSeekableOutput(outputStream)
        val writer = DocumentWriter(seekable, formatKey, options)

        try {
            renderFacesIntoWriter(
                doc = doc,
                faces = faces,
                writer = writer,
                paperSize = settings.paperSize,
                orientation = settings.orientation,
                pagesPerSheet = settings.pagesPerSheet,
                fitToPage = settings.fitToPage,
                isCancelled = isCancelled,
                onPageCompleted = { idx, total ->
                    outputStream.flush()
                    onPageCompleted(idx, total)
                }
            )
            writer.close()
            outputStream.flush()
        } finally {
            runCatching { writer.destroy() }
            runCatching { doc.destroy() }
        }
    }

    /**
     * Renders faces to a temporary file (required for seekable formats like PCLm or when IPP needs
     * Content-Length / repeatable submission).
     */
    fun renderFacesToTempFile(
        sourceFile: File,
        faces: List<LayoutPlanner.PlannedSheetFace>,
        pdl: PdlFormat,
        printer: SavedPrinter,
        settings: PrintSettings,
        outputFile: File,
        isCancelled: () -> Boolean,
        onPageCompleted: (faceIndex: Int, totalFaces: Int) -> Unit
    ) {
        val formatKey = muPdfFormatKey(pdl)
        val options = buildMuPdfOptions(pdl, printer, settings)

        val doc = Document.openDocument(sourceFile.absolutePath)
        FileSeekableOutput(outputFile).use { seekable ->
            val writer = DocumentWriter(seekable, formatKey, options)
            try {
                renderFacesIntoWriter(
                    doc = doc,
                    faces = faces,
                    writer = writer,
                    paperSize = settings.paperSize,
                    orientation = settings.orientation,
                    pagesPerSheet = settings.pagesPerSheet,
                    fitToPage = settings.fitToPage,
                    isCancelled = isCancelled,
                    onPageCompleted = onPageCompleted
                )
                writer.close()
            } finally {
                runCatching { writer.destroy() }
                runCatching { doc.destroy() }
            }
        }
    }

    /**
     * Lossless PDF subsetting using MuPDF's PDFDocument.graftPage():
     * extracts a safe batch of pages into a small PDF file so printers with limited RAM Disk
     * (like Ricoh SP 4510DN 512MB without HDD) print huge vector PDFs smoothly without failing.
     */
    fun extractPdfBatch(
        sourcePdf: File,
        pagesZeroBased: List<Int>,
        outputBatchFile: File
    ) {
        val srcDoc = Document.openDocument(sourcePdf.absolutePath)
        val srcPdf = srcDoc.asPDF()
            ?: throw IOException("PDF Direct batching requires a PDF source document")
        val dstPdf = PDFDocument()
        try {
            for (pageIdx in pagesZeroBased) {
                dstPdf.graftPage(-1, srcPdf, pageIdx)
            }
            dstPdf.save(outputBatchFile.absolutePath, "garbage=compact,compress")
        } finally {
            runCatching { dstPdf.destroy() }
            runCatching { srcDoc.destroy() }
        }
    }

    private fun renderFacesIntoWriter(
        doc: Document,
        faces: List<LayoutPlanner.PlannedSheetFace>,
        writer: DocumentWriter,
        paperSize: PaperSize,
        orientation: Orientation,
        pagesPerSheet: Int,
        fitToPage: Boolean,
        isCancelled: () -> Boolean,
        onPageCompleted: (Int, Int) -> Unit
    ) {
        val total = faces.size
        val nUp = pagesPerSheet.coerceIn(1, 4).let { if (it == 3) 2 else it }

        for ((faceIdx, face) in faces.withIndex()) {
            if (isCancelled()) throw InterruptedException("Print job cancelled by user")

            // Determine sheet media box (points at 72 DPI)
            val firstPageIdx = face.sourcePageIndices.firstOrNull { it != null }
            val sheetLandscape = when {
                nUp == 2 -> true // 2-up places two portrait pages side by side on landscape sheet
                orientation == Orientation.LANDSCAPE -> true
                orientation == Orientation.PORTRAIT -> false
                firstPageIdx != null -> {
                    val p = doc.loadPage(firstPageIdx)
                    val b = p.bounds
                    val isLand = (b.x1 - b.x0) > (b.y1 - b.y0)
                    p.destroy()
                    isLand
                }
                else -> false
            }

            val mediaW = if (sheetLandscape) paperSize.heightPt else paperSize.widthPt
            val mediaH = if (sheetLandscape) paperSize.widthPt else paperSize.heightPt
            val mediaBox = Rect(0f, 0f, mediaW, mediaH)

            val device = writer.beginPage(mediaBox)
            try {
                val (cols, rows) = when (nUp) {
                    2 -> 2 to 1
                    4 -> 2 to 2
                    else -> 1 to 1
                }
                val marginPt = if (nUp > 1) 14f else 0f
                val cellW = (mediaW - marginPt * (cols + 1)) / cols
                val cellH = (mediaH - marginPt * (rows + 1)) / rows

                face.sourcePageIndices.forEachIndexed { slotIdx, srcPageIdx ->
                    if (srcPageIdx == null) return@forEachIndexed
                    val page = doc.loadPage(srcPageIdx)
                    try {
                        val b = page.bounds
                        val srcW = (b.x1 - b.x0).coerceAtLeast(1f)
                        val srcH = (b.y1 - b.y0).coerceAtLeast(1f)

                        val col = slotIdx % cols
                        val row = slotIdx / cols
                        val cellLeft = marginPt + col * (cellW + marginPt)
                        val cellTop = marginPt + row * (cellH + marginPt)

                        val scale = if (fitToPage || nUp > 1) {
                            min(cellW / srcW, cellH / srcH)
                        } else {
                            1.0f
                        }

                        val drawnW = srcW * scale
                        val drawnH = srcH * scale
                        val offsetX = cellLeft + (cellW - drawnW) / 2f - b.x0 * scale
                        val offsetY = cellTop + (cellH - drawnH) / 2f - b.y0 * scale

                        val ctm = Matrix(scale, 0f, 0f, scale, offsetX, offsetY)
                        page.run(device, ctm, null)
                    } finally {
                        page.destroy()
                    }
                }
            } finally {
                writer.endPage()
            }
            onPageCompleted(faceIdx + 1, total)
        }
    }

    internal fun muPdfFormatKey(pdl: PdlFormat): String = when (pdl) {
        PdlFormat.PCL5E_MONO, PdlFormat.PCL5C_COLOR -> "pcl"
        PdlFormat.POSTSCRIPT -> "ps"
        PdlFormat.PWG_RASTER -> "pwg"
        PdlFormat.PCLM -> "pclm"
        PdlFormat.PDF_DIRECT, PdlFormat.AUTO -> "pcl"
    }

    /**
     * Exact option strings verified directly against ArtifexSoftware/mupdf
     * source/fitz/output-pcl.c, output-pwg.c, output-pclm.c, output-ps.c, draw-device.c.
     */
    internal fun buildMuPdfOptions(
        pdl: PdlFormat,
        printer: SavedPrinter,
        settings: PrintSettings
    ): String {
        val dpi = settings.quality.dpi.coerceIn(150, 600)
        val wantColor = settings.colorMode == ColorMode.COLOR && printer.capabilities.supportsColor

        return when (pdl) {
            PdlFormat.PCL5E_MONO -> {
                val preset = printer.capabilities.pclPreset.ifBlank { "lj4d" }
                "preset=$preset,colorspace=mono,resolution=$dpi"
            }
            PdlFormat.PCL5C_COLOR -> {
                val preset = printer.capabilities.pclPreset.ifBlank { "lj4d" }
                "preset=$preset,colorspace=rgb,resolution=$dpi"
            }
            PdlFormat.POSTSCRIPT -> {
                val cs = if (wantColor) "rgb" else "gray"
                "colorspace=$cs,resolution=$dpi"
            }
            PdlFormat.PWG_RASTER -> {
                val cs = if (wantColor) "rgb" else "mono"
                val duplexFlag = if (settings.duplexMode.isHardwareDuplex) 1 else 0
                "colorspace=$cs,resolution=$dpi,duplex=$duplexFlag"
            }
            PdlFormat.PCLM -> {
                val cs = if (wantColor) "rgb" else "gray"
                "colorspace=$cs,resolution=$dpi,compression=flate,strip-height=16"
            }
            PdlFormat.PDF_DIRECT, PdlFormat.AUTO -> {
                "preset=lj4d,colorspace=mono,resolution=$dpi"
            }
        }
    }
}
