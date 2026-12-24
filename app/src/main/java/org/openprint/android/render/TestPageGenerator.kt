package org.openprint.android.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import org.openprint.core.model.PaperSize
import org.openprint.core.model.PdlFormat
import org.openprint.core.model.SavedPrinter
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Generates a crisp 1-page bilingual (Arabic + English) diagnostic test PDF
 * with margin calibration frame, grayscale ramp, font test, and printer protocol info.
 */
object TestPageGenerator {

    fun generateDiagnosticTestPdf(
        context: Context,
        printer: SavedPrinter,
        pdl: PdlFormat,
        paperSize: PaperSize = PaperSize.A4
    ): File {
        val outFile = File(context.cacheDir, "openprint_test_page.pdf")
        val doc = PdfDocument()
        val pageWidth = paperSize.widthPt.toInt()
        val pageHeight = paperSize.heightPt.toInt()
        val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
        val page = doc.startPage(pageInfo)
        val c: Canvas = page.canvas

        c.drawColor(Color.WHITE)

        // Outer calibration frame (10 mm margin ~= 28 pt)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        c.drawRect(28f, 28f, pageWidth - 28f, pageHeight - 28f, borderPaint)

        // Header banner
        val headerBg = Paint().apply { color = Color.rgb(30, 41, 59) }
        c.drawRect(44f, 44f, pageWidth - 44f, 118f, headerBg)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 24f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        c.drawText("OpenPrint — Test Page / صفحة اختبار", 60f, 80f, titlePaint)

        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            textSize = 11f
        }
        c.drawText("Open-Source Streaming Print Engine (AGPL-3.0) • MuPDF + PJL + IPP", 60f, 102f, subtitlePaint)

        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 13f
        }
        val boldPaint = Paint(bodyPaint).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val rows = listOf(
            "Printer / الطابعة:" to printer.displayName,
            "Address / العنوان:" to (printer.host?.let { "$it:${printer.port}" } ?: "USB OTG"),
            "Protocol / البروتوكول:" to "${printer.connectionType.name}  •  PDL: ${pdl.name}",
            "Paper / المقاس:" to "${paperSize.labelEn} (${paperSize.widthMm}x${paperSize.heightMm} mm)",
            "Capabilities:" to "Duplex=${printer.capabilities.supportsDuplex}  Color=${printer.capabilities.supportsColor}  PJL=${printer.capabilities.supportsPjl}",
            "Timestamp:" to timestamp
        )

        var y = 152f
        for ((label, value) in rows) {
            c.drawText(label, 52f, y, boldPaint)
            c.drawText(value, 200f, y, bodyPaint)
            y += 22f
        }

        // Arabic & English clarity verification
        y += 14f
        c.drawLine(48f, y, pageWidth - 48f, y, borderPaint)
        y += 28f
        c.drawText("Arabic Typography Check / اختبار وضوح الخط العربي:", 52f, y, boldPaint)
        y += 24f
        val arabicPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 16f
        }
        c.drawText("بسم الله الرحمن الرحيم — تجربة طباعة واضحة بدون تقطيع من تطبيق OpenPrint.", 52f, y, arabicPaint)
        y += 24f
        c.drawText("The quick brown fox jumps over the lazy dog — 0123456789 !@#%&*()", 52f, y, bodyPaint)

        // Grayscale & dithering calibration strip
        y += 34f
        c.drawText("Halftone / Grayscale Calibration Strip (0% → 100%):", 52f, y, boldPaint)
        y += 14f
        val steps = 10
        val stripWidth = (pageWidth - 104f) / steps
        for (i in 0 until steps) {
            val shade = 255 - (i * 255 / (steps - 1))
            val fill = Paint().apply { color = Color.rgb(shade, shade, shade) }
            val rect = RectF(52f + i * stripWidth, y, 52f + (i + 1) * stripWidth, y + 36f)
            c.drawRect(rect, fill)
            c.drawRect(rect, borderPaint)
        }

        // Fine line & resolution check
        y += 66f
        c.drawText("Resolution & Line Weight Check:", 52f, y, boldPaint)
        y += 18f
        for (w in listOf(0.5f, 1.0f, 1.5f, 2.5f, 4.0f)) {
            val lp = Paint().apply { color = Color.BLACK; strokeWidth = w }
            c.drawLine(52f, y, pageWidth - 52f, y, lp)
            y += 14f
        }

        // Footer
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 10f
        }
        c.drawText(
            "If this frame is centered and readable, your printer is 100% ready for large multi-page PDFs.",
            52f,
            pageHeight - 46f,
            footerPaint
        )

        doc.finishPage(page)
        FileOutputStream(outFile).use { fos -> doc.writeTo(fos) }
        doc.close()
        return outFile
    }
}
