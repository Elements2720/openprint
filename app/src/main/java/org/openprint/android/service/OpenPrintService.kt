package org.openprint.android.service

import android.print.PrintAttributes
import android.print.PrintJobInfo
import android.print.PrinterCapabilitiesInfo
import android.print.PrinterId
import android.print.PrinterInfo
import android.printservice.PrintJob
import android.printservice.PrintService
import android.printservice.PrinterDiscoverySession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.openprint.android.data.PrinterRepository
import org.openprint.android.print.PrintJobCoordinator
import org.openprint.android.render.DocumentImporter
import org.openprint.android.usb.UsbPrinterManager
import org.openprint.core.model.ColorMode
import org.openprint.core.model.DuplexMode
import org.openprint.core.model.PaperSize
import org.openprint.core.model.PrintProgress
import org.openprint.core.model.PrintQuality
import org.openprint.core.model.PrintSettings
import org.openprint.core.model.SavedPrinter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Android System PrintService integration.
 * Makes every printer saved in OpenPrint (LAN / Wi-Fi / USB OTG) appear directly inside
 * the native "Print" dialog of WhatsApp, Chrome, Google Drive, Gmail, Photos, and any other app!
 */
class OpenPrintService : PrintService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repository: PrinterRepository
    private val activeCoordinators = ConcurrentHashMap<String, PrintJobCoordinator>()
    private val printerLookup = ConcurrentHashMap<String, SavedPrinter>()

    override fun onCreate() {
        super.onCreate()
        repository = PrinterRepository(applicationContext)
    }

    override fun onDestroy() {
        activeCoordinators.values.forEach { it.cancelActiveJob() }
        activeCoordinators.clear()
        scope.cancel()
        super.onDestroy()
    }

    override fun onCreatePrinterDiscoverySession(): PrinterDiscoverySession {
        return OpenPrintDiscoverySession()
    }

    override fun onRequestCancelPrintJob(printJob: PrintJob) {
        val key = printJob.id.toString()
        activeCoordinators[key]?.cancelActiveJob()
        printJob.cancel()
    }

    override fun onPrintJobQueued(printJob: PrintJob) {
        val jobKey = printJob.id.toString()
        val info = printJob.info
        val printerLocalId = info.printerId?.localId
        val savedPrinter = printerLocalId?.let { printerLookup[it] }

        if (savedPrinter == null) {
            printJob.fail("الطابعة غير متاحة — افتح تطبيق OpenPrint وتأكد من حفظ الطابعة.")
            return
        }

        if (!printJob.start()) return

        val docData = printJob.document.data
        if (docData == null) {
            printJob.fail("تعذر قراءة ملف الطباعة من النظام.")
            return
        }

        val coordinator = PrintJobCoordinator(applicationContext)
        activeCoordinators[jobKey] = coordinator

        scope.launch {
            val tempPdf = File(cacheDir, "sys_print_${System.currentTimeMillis()}.pdf")
            try {
                FileInputStream(docData.fileDescriptor).use { input ->
                    FileOutputStream(tempPdf).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                }
                runCatching { docData.close() }

                val totalPages = DocumentImporter.countPdfPages(tempPdf)
                val settings = mapAndroidAttributes(info, savedPrinter)

                val result = coordinator.executePrintJob(
                    printer = savedPrinter,
                    documentFile = tempPdf,
                    documentName = info.label ?: "Android Print Job",
                    totalSourcePages = totalPages,
                    settings = settings
                ) { progress ->
                    if (progress is PrintProgress.Streaming && progress.totalPages > 0) {
                        val fraction = progress.currentPage.toFloat() / progress.totalPages.toFloat()
                        runCatching { printJob.setProgress(fraction.coerceIn(0f, 1f)) }
                    }
                }

                when (result) {
                    is PrintProgress.Completed -> printJob.complete()
                    is PrintProgress.Cancelled -> printJob.cancel()
                    is PrintProgress.Failed -> printJob.fail("${result.title}: ${result.details}")
                    else -> printJob.complete()
                }
            } catch (ex: Exception) {
                printJob.fail(ex.message ?: "Print failed")
            } finally {
                activeCoordinators.remove(jobKey)
                runCatching { tempPdf.delete() }
            }
        }
    }

    private fun mapAndroidAttributes(info: PrintJobInfo, printer: SavedPrinter): PrintSettings {
        val attrs = info.attributes
        val paper = when (attrs.mediaSize?.id) {
            PrintAttributes.MediaSize.ISO_A5.id -> PaperSize.A5
            PrintAttributes.MediaSize.NA_LETTER.id -> PaperSize.LETTER
            PrintAttributes.MediaSize.NA_LEGAL.id -> PaperSize.LEGAL
            PrintAttributes.MediaSize.ISO_B5.id -> PaperSize.B5
            else -> PaperSize.A4
        }
        val duplex = when (attrs.duplexMode) {
            PrintAttributes.DUPLEX_MODE_LONG_EDGE ->
                if (printer.capabilities.supportsDuplex) DuplexMode.LONG_EDGE else DuplexMode.NONE
            PrintAttributes.DUPLEX_MODE_SHORT_EDGE ->
                if (printer.capabilities.supportsDuplex) DuplexMode.SHORT_EDGE else DuplexMode.NONE
            else -> DuplexMode.NONE
        }
        val color = if (attrs.colorMode == PrintAttributes.COLOR_MODE_COLOR && printer.capabilities.supportsColor) {
            ColorMode.COLOR
        } else {
            ColorMode.MONOCHROME
        }
        val dpi = attrs.resolution?.horizontalDpi ?: 300
        val quality = if (dpi >= 600) PrintQuality.HIGH_600 else PrintQuality.NORMAL_300

        return PrintSettings(
            copies = info.copies.coerceIn(1, 99),
            paperSize = paper,
            duplexMode = duplex,
            colorMode = color,
            quality = quality
        )
    }

    private inner class OpenPrintDiscoverySession : PrinterDiscoverySession() {
        override fun onStartPrinterDiscovery(priorityList: MutableList<PrinterId>) {
            scope.launch {
                val saved = repository.getSavedPrintersNow()
                val usbPrinters = UsbPrinterManager.findConnectedPrinters(applicationContext).map { it.savedPrinter }
                val combined = (saved + usbPrinters).distinctBy { it.id }

                val infos = combined.map { sp ->
                    printerLookup[sp.id] = sp
                    buildPrinterInfo(sp, withCapabilities = true)
                }
                addPrinters(infos)
            }
        }

        override fun onStopPrinterDiscovery() = Unit

        override fun onValidatePrinters(printerIds: MutableList<PrinterId>) {
            val valid = printerIds.mapNotNull { id ->
                printerLookup[id.localId]?.let { buildPrinterInfo(it, withCapabilities = true) }
            }
            if (valid.isNotEmpty()) addPrinters(valid)
        }

        override fun onStartPrinterStateTracking(printerId: PrinterId) {
            val sp = printerLookup[printerId.localId] ?: return
            addPrinters(listOf(buildPrinterInfo(sp, withCapabilities = true)))
        }

        override fun onStopPrinterStateTracking(printerId: PrinterId) = Unit

        override fun onDestroy() = Unit

        private fun buildPrinterInfo(sp: SavedPrinter, withCapabilities: Boolean): PrinterInfo {
            val pid = generatePrinterId(sp.id)
            val builder = PrinterInfo.Builder(pid, sp.displayName, PrinterInfo.STATUS_IDLE)
                .setDescription(sp.host?.let { "$it:${sp.port}" } ?: "USB OTG")

            if (withCapabilities) {
                val capsBuilder = PrinterCapabilitiesInfo.Builder(pid)
                    .addMediaSize(PrintAttributes.MediaSize.ISO_A4, true)
                    .addMediaSize(PrintAttributes.MediaSize.ISO_A5, false)
                    .addMediaSize(PrintAttributes.MediaSize.NA_LETTER, false)
                    .addMediaSize(PrintAttributes.MediaSize.NA_LEGAL, false)
                    .addResolution(PrintAttributes.Resolution("300dpi", "300 DPI (سريع)", 300, 300), true)
                    .addResolution(PrintAttributes.Resolution("600dpi", "600 DPI (عالي)", 600, 600), false)
                    .setMinMargins(PrintAttributes.Margins(150, 150, 150, 150))

                val colorMask = if (sp.capabilities.supportsColor) {
                    PrintAttributes.COLOR_MODE_MONOCHROME or PrintAttributes.COLOR_MODE_COLOR
                } else {
                    PrintAttributes.COLOR_MODE_MONOCHROME
                }
                capsBuilder.setColorModes(colorMask, PrintAttributes.COLOR_MODE_MONOCHROME)

                val duplexMask = if (sp.capabilities.supportsDuplex) {
                    PrintAttributes.DUPLEX_MODE_NONE or
                        PrintAttributes.DUPLEX_MODE_LONG_EDGE or
                        PrintAttributes.DUPLEX_MODE_SHORT_EDGE
                } else {
                    PrintAttributes.DUPLEX_MODE_NONE
                }
                capsBuilder.setDuplexModes(duplexMask, PrintAttributes.DUPLEX_MODE_NONE)

                builder.setCapabilities(capsBuilder.build())
            }
            return builder.build()
        }
    }
}
