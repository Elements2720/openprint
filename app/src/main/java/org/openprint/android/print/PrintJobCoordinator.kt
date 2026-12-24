package org.openprint.android.print

import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.openprint.android.render.MuPdfStreamingEngine
import org.openprint.android.usb.UsbBulkPrinterTransport
import org.openprint.android.usb.UsbPrinterManager
import org.openprint.core.layout.LayoutPlanner
import org.openprint.core.model.ConnectionType
import org.openprint.core.model.DuplexMode
import org.openprint.core.model.PdlFormat
import org.openprint.core.model.PrintProgress
import org.openprint.core.model.PrintSettings
import org.openprint.core.model.SavedPrinter
import org.openprint.protocol.ipp.IppPrinterBridge
import org.openprint.protocol.pjl.PclEscapeInjectorOutputStream
import org.openprint.protocol.pjl.PjlProtocol
import org.openprint.protocol.transport.CountingOutputStream
import org.openprint.protocol.transport.LprClient
import org.openprint.protocol.transport.PrinterTransport
import org.openprint.protocol.transport.RawSocketTransport
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * End-to-end print job executor orchestrating:
 * - Page planning & manual duplex pause/resume
 * - Low-memory MuPDF streaming into PCL5e/5c, PostScript, PWG-Raster, PCLm, or Auto-Batched PDF Direct
 * - Reliable delivery over Raw TCP 9100 (+ PJL), IPP/IPPS, LPR 515, or USB OTG
 * - Safe cancellation with printer reset
 */
class PrintJobCoordinator(private val context: Context) {

    private val cancelFlag = AtomicBoolean(false)
    @Volatile
    private var manualFlipSignal: CompletableDeferred<Boolean>? = null

    fun cancelActiveJob() {
        cancelFlag.set(true)
        manualFlipSignal?.complete(false)
    }

    fun confirmManualFlipContinue() {
        manualFlipSignal?.complete(true)
    }

    suspend fun executePrintJob(
        printer: SavedPrinter,
        documentFile: File,
        documentName: String,
        totalSourcePages: Int,
        settings: PrintSettings,
        onProgress: (PrintProgress) -> Unit
    ): PrintProgress = withContext(Dispatchers.IO) {
        cancelFlag.set(false)
        val startMs = System.currentTimeMillis()
        val effectivePdl = printer.resolveEffectivePdl(settings)

        if (printer.capabilities.requiresGdiDriver && settings.overridePdl == PdlFormat.AUTO) {
            val failed = PrintProgress.Failed(
                title = "طابعة GDI تحتاج درايفر خاص (المرحلة 2)",
                details = "${printer.displayName} — ${printer.capabilities.gdiFamilyHint ?: "Host-based GDI"}",
                suggestion = "هذه الطابعة الاقتصادية لا تدعم PCL/PostScript القياسي بعد. يمكنك اختبار PCL 5e يدوياً من إعدادات الطابعة أو انتظار تحديث درايفرات NDK."
            )
            onProgress(failed)
            return@withContext failed
        }

        try {
            onProgress(PrintProgress.Preparing("جاري تجهيز الصفحات (${effectivePdl.name})..."))

            val plan = LayoutPlanner.plan(totalSourcePages, settings)
            if (plan.frontPassFaces.isEmpty()) {
                val failed = PrintProgress.Failed(
                    title = "لا توجد صفحات مطابقة للنطاق المختار",
                    details = "نطاق الصفحات: '${settings.pageRangeSpec}' (${settings.pageFilter.name})",
                    suggestion = "تأكد من أرقام الصفحات أو اختر «كل الصفحات»."
                )
                onProgress(failed)
                return@withContext failed
            }

            var totalBytesSent = 0L
            var totalFacesPrinted = 0

            // Special path: Lossless Auto-Batched PDF Direct (ideal for small/vector PDFs on Ricoh SP 4510DN
            // when no N-up or manual duplex imposition is needed)
            val canUseBatchedPdfDirect =
                effectivePdl == PdlFormat.PDF_DIRECT &&
                    settings.pagesPerSheet == 1 &&
                    !settings.duplexMode.isManualDuplex &&
                    !settings.optimizeScannedDocument &&
                    documentFile.name.endsWith(".pdf", ignoreCase = true)

            if (canUseBatchedPdfDirect) {
                val pagesZeroBased = plan.frontPassFaces.mapNotNull { it.sourcePageIndices.firstOrNull() }
                val safeBatchSize = minOf(
                    settings.pdfBatchSizePages.coerceIn(2, 50),
                    printer.capabilities.safePdfBatchPages.coerceAtLeast(2)
                )
                val batches = LayoutPlanner.planPdfBatches(
                    pagesZeroBased = pagesZeroBased,
                    maxPagesPerBatch = safeBatchSize,
                    isDuplex = settings.duplexMode.isHardwareDuplex
                )

                batches.forEachIndexed { batchIdx, batchPages ->
                    if (cancelFlag.get()) throw InterruptedException("Cancelled")
                    val batchFile = File(context.cacheDir, "pdf_batch_$batchIdx.pdf")
                    try {
                        onProgress(
                            PrintProgress.Streaming(
                                currentPage = totalFacesPrinted + 1,
                                totalPages = pagesZeroBased.size,
                                bytesSent = totalBytesSent,
                                pdlFormat = effectivePdl,
                                phaseLabel = "دفعة ${batchIdx + 1}/${batches.size}"
                            )
                        )
                        MuPdfStreamingEngine.extractPdfBatch(documentFile, batchPages, batchFile)
                        val sent = sendPrebuiltFile(
                            printer = printer,
                            file = batchFile,
                            jobName = "$documentName (${batchIdx + 1}/${batches.size})",
                            pdl = PdlFormat.PDF_DIRECT,
                            settings = settings,
                            copiesOverride = settings.copies,
                            hardwareDuplex = settings.duplexMode.isHardwareDuplex
                        ) { bytes ->
                            onProgress(
                                PrintProgress.Streaming(
                                    currentPage = (totalFacesPrinted + batchPages.size).coerceAtMost(pagesZeroBased.size),
                                    totalPages = pagesZeroBased.size,
                                    bytesSent = totalBytesSent + bytes,
                                    pdlFormat = effectivePdl,
                                    phaseLabel = "دفعة ${batchIdx + 1}/${batches.size}"
                                )
                            )
                        }
                        totalBytesSent += sent
                        totalFacesPrinted += batchPages.size
                    } finally {
                        runCatching { batchFile.delete() }
                    }
                }
            } else {
                // Streaming pass 1 (Fronts or full job)
                val frontBytes = runStreamingPass(
                    printer = printer,
                    sourceFile = documentFile,
                    faces = plan.frontPassFaces,
                    jobName = if (plan.requiresManualFlip) "$documentName (Fronts)" else documentName,
                    pdl = effectivePdl,
                    settings = settings,
                    copiesOverride = if (plan.requiresManualFlip) 1 else settings.copies,
                    hardwareDuplex = settings.duplexMode.isHardwareDuplex,
                    phaseLabel = if (plan.requiresManualFlip) "الوجه الأمامي" else ""
                ) { pageIdx, total, bytes ->
                    onProgress(
                        PrintProgress.Streaming(
                            currentPage = pageIdx,
                            totalPages = total,
                            bytesSent = totalBytesSent + bytes,
                            pdlFormat = effectivePdl,
                            phaseLabel = if (plan.requiresManualFlip) "الوجه الأمامي" else ""
                        )
                    )
                }
                totalBytesSent += frontBytes
                totalFacesPrinted += plan.frontPassFaces.size

                // Optional Pass 2 for Manual Duplex
                if (plan.requiresManualFlip && plan.backPassFaces.isNotEmpty()) {
                    val flipDeferred = CompletableDeferred<Boolean>()
                    manualFlipSignal = flipDeferred
                    onProgress(
                        PrintProgress.WaitingForManualFlip(
                            frontsPrinted = plan.frontPassFaces.size,
                            backsToPrint = plan.backPassFaces.size,
                            shortEdge = settings.duplexMode == DuplexMode.MANUAL_SHORT_EDGE
                        )
                    )
                    val proceed = flipDeferred.await()
                    manualFlipSignal = null
                    if (!proceed || cancelFlag.get()) {
                        val cancelled = PrintProgress.Cancelled(totalFacesPrinted)
                        onProgress(cancelled)
                        return@withContext cancelled
                    }

                    val backBytes = runStreamingPass(
                        printer = printer,
                        sourceFile = documentFile,
                        faces = plan.backPassFaces,
                        jobName = "$documentName (Backs)",
                        pdl = effectivePdl,
                        settings = settings,
                        copiesOverride = 1,
                        hardwareDuplex = false,
                        phaseLabel = "الوجه الخلفي"
                    ) { pageIdx, total, bytes ->
                        onProgress(
                            PrintProgress.Streaming(
                                currentPage = pageIdx,
                                totalPages = total,
                                bytesSent = totalBytesSent + bytes,
                                pdlFormat = effectivePdl,
                                phaseLabel = "الوجه الخلفي"
                            )
                        )
                    }
                    totalBytesSent += backBytes
                    totalFacesPrinted += plan.backPassFaces.size
                }
            }

            val completed = PrintProgress.Completed(
                pagesPrinted = totalFacesPrinted,
                bytesSent = totalBytesSent,
                elapsedMs = System.currentTimeMillis() - startMs,
                pdlUsed = effectivePdl
            )
            onProgress(completed)
            completed
        } catch (_: InterruptedException) {
            val cancelled = PrintProgress.Cancelled(0)
            onProgress(cancelled)
            cancelled
        } catch (ex: Exception) {
            val failed = mapFriendlyFailure(ex, printer, effectivePdl)
            onProgress(failed)
            failed
        }
    }

    private suspend fun runStreamingPass(
        printer: SavedPrinter,
        sourceFile: File,
        faces: List<LayoutPlanner.PlannedSheetFace>,
        jobName: String,
        pdl: PdlFormat,
        settings: PrintSettings,
        copiesOverride: Int,
        hardwareDuplex: Boolean,
        phaseLabel: String,
        onPageProgress: (pageIdx: Int, total: Int, bytesSoFar: Long) -> Unit
    ): Long {
        val requiresTempFile =
            pdl == PdlFormat.PCLM ||
                printer.connectionType == ConnectionType.NETWORK_IPP ||
                printer.connectionType == ConnectionType.NETWORK_LPR_515

        if (requiresTempFile) {
            val tempOut = File(context.cacheDir, "openprint_job_${System.currentTimeMillis()}.bin")
            try {
                MuPdfStreamingEngine.renderFacesToTempFile(
                    sourceFile = sourceFile,
                    faces = faces,
                    pdl = pdl,
                    printer = printer,
                    settings = settings,
                    outputFile = tempOut,
                    isCancelled = { cancelFlag.get() },
                    onPageCompleted = { idx, total -> onPageProgress(idx, total, tempOut.length()) }
                )
                return sendPrebuiltFile(
                    printer = printer,
                    file = tempOut,
                    jobName = jobName,
                    pdl = pdl,
                    settings = settings,
                    copiesOverride = copiesOverride,
                    hardwareDuplex = hardwareDuplex
                ) { bytes -> onPageProgress(faces.size, faces.size, bytes) }
            } finally {
                runCatching { tempOut.delete() }
            }
        }

        // True zero-buffer direct streaming over Raw TCP 9100 or USB OTG!
        val transport = openByteTransport(printer)
        var currentBytes = 0L
        try {
            val countingOut = CountingOutputStream(transport.outputStream()) { bytes ->
                currentBytes = bytes
            }

            val usePjl = printer.capabilities.supportsPjl &&
                pdl in setOf(PdlFormat.PCL5E_MONO, PdlFormat.PCL5C_COLOR, PdlFormat.POSTSCRIPT, PdlFormat.PDF_DIRECT)

            if (usePjl) {
                countingOut.write(
                    PjlProtocol.buildJobHeader(
                        jobName = jobName,
                        pdl = pdl,
                        settings = settings,
                        copiesOverride = copiesOverride,
                        includeHardwareDuplex = hardwareDuplex
                    )
                )
                countingOut.flush()
            }

            val pdlStream = if (pdl == PdlFormat.PCL5E_MONO || pdl == PdlFormat.PCL5C_COLOR) {
                PclEscapeInjectorOutputStream(
                    out = countingOut,
                    duplexMode = if (hardwareDuplex) settings.duplexMode else DuplexMode.NONE,
                    paperSize = settings.paperSize,
                    traySource = settings.traySource
                )
            } else {
                countingOut
            }

            MuPdfStreamingEngine.streamFacesToPdl(
                sourceFile = sourceFile,
                faces = faces,
                pdl = pdl,
                printer = printer,
                settings = settings,
                outputStream = pdlStream,
                isCancelled = { cancelFlag.get() },
                onPageCompleted = { idx, total ->
                    countingOut.flush()
                    onPageProgress(idx, total, countingOut.totalBytesWritten)
                }
            )

            if (usePjl) {
                countingOut.write(PjlProtocol.buildJobFooter(jobName))
            }
            countingOut.flush()
            transport.flushAndFinish()
            return countingOut.totalBytesWritten
        } catch (ex: InterruptedException) {
            // Send clean PJL / USB reset on cancellation so printer does not stay stuck waiting for data
            runCatching {
                transport.outputStream().write(PjlProtocol.buildCancelResetSequence())
                transport.outputStream().flush()
            }
            if (transport is UsbBulkPrinterTransport) {
                transport.softReset()
            }
            throw ex
        } finally {
            runCatching { transport.close() }
        }
    }

    private suspend fun sendPrebuiltFile(
        printer: SavedPrinter,
        file: File,
        jobName: String,
        pdl: PdlFormat,
        settings: PrintSettings,
        copiesOverride: Int,
        hardwareDuplex: Boolean,
        onBytesSent: (Long) -> Unit
    ): Long {
        return when (printer.connectionType) {
            ConnectionType.NETWORK_IPP -> {
                val uri = printer.ippUri
                    ?: "ipp://${printer.host}:${printer.port}/ipp/print"
                IppPrinterBridge.printFile(uri, file, jobName, pdl, settings)
                val size = file.length()
                onBytesSent(size)
                size
            }
            ConnectionType.NETWORK_LPR_515 -> {
                val host = printer.host ?: throw IOException("Missing printer host address")
                val payload = wrapBytesWithPjlIfNeeded(printer, file.readBytes(), jobName, pdl, settings, copiesOverride, hardwareDuplex)
                LprClient.sendJob(
                    host = host,
                    port = printer.port,
                    queue = printer.lprQueue,
                    jobName = jobName,
                    dataFileBytes = payload,
                    onProgress = onBytesSent
                )
                payload.size.toLong()
            }
            ConnectionType.NETWORK_RAW_9100, ConnectionType.USB_OTG -> {
                val transport = openByteTransport(printer)
                try {
                    val countingOut = CountingOutputStream(transport.outputStream(), onProgress = onBytesSent)
                    val usePjl = printer.capabilities.supportsPjl &&
                        pdl in setOf(PdlFormat.PCL5E_MONO, PdlFormat.PCL5C_COLOR, PdlFormat.POSTSCRIPT, PdlFormat.PDF_DIRECT)
                    if (usePjl) {
                        countingOut.write(
                            PjlProtocol.buildJobHeader(jobName, pdl, settings, copiesOverride, hardwareDuplex)
                        )
                    }
                    file.inputStream().use { input ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            if (cancelFlag.get()) throw InterruptedException("Cancelled")
                            val r = input.read(buf)
                            if (r <= 0) break
                            countingOut.write(buf, 0, r)
                        }
                    }
                    if (usePjl) {
                        countingOut.write(PjlProtocol.buildJobFooter(jobName))
                    }
                    countingOut.flush()
                    transport.flushAndFinish()
                    countingOut.totalBytesWritten
                } finally {
                    runCatching { transport.close() }
                }
            }
        }
    }

    private fun wrapBytesWithPjlIfNeeded(
        printer: SavedPrinter,
        raw: ByteArray,
        jobName: String,
        pdl: PdlFormat,
        settings: PrintSettings,
        copiesOverride: Int,
        hardwareDuplex: Boolean
    ): ByteArray {
        val usePjl = printer.capabilities.supportsPjl &&
            pdl in setOf(PdlFormat.PCL5E_MONO, PdlFormat.PCL5C_COLOR, PdlFormat.POSTSCRIPT, PdlFormat.PDF_DIRECT)
        if (!usePjl) return raw
        val header = PjlProtocol.buildJobHeader(jobName, pdl, settings, copiesOverride, hardwareDuplex)
        val footer = PjlProtocol.buildJobFooter(jobName)
        return header + raw + footer
    }

    private fun openByteTransport(printer: SavedPrinter): PrinterTransport {
        return when (printer.connectionType) {
            ConnectionType.USB_OTG -> UsbPrinterManager.openTransport(context, printer)
            else -> {
                val host = printer.host ?: throw IOException("Missing printer IP address")
                RawSocketTransport(host, printer.port).connect()
            }
        }
    }

    private fun mapFriendlyFailure(
        ex: Exception,
        printer: SavedPrinter,
        pdl: PdlFormat
    ): PrintProgress.Failed {
        val msg = ex.message ?: ex.javaClass.simpleName
        val suggestion = when {
            msg.contains("ECONNREFUSED", true) || msg.contains("refused", true) ->
                "تأكد إن الطابعة شغالة (مش في وضع إيقاف) وإن البورت ${printer.port} مفتوح على نفس الشبكة."
            msg.contains("timed out", true) || msg.contains("EHOSTUNREACH", true) ->
                "تأكد إن الموبايل متصل بنفس شبكة الواي فاي بتاعة الراوتر اللي متوصلة عليه الطابعة (وليس بيانات الهاتف أو شبكة ضيوف)."
            msg.contains("USB", true) ->
                "تأكد من كابل OTG واقبل صلاحية USB عند ظهورها، ثم أعد المحاولة."
            pdl == PdlFormat.PDF_DIRECT ->
                "جرب تحويل لغة الطباعة من PDF Direct إلى PCL 5e (أفضل وأخف لملفات الـ PDF الكبيرة على رامات الطابعة)."
            else ->
                "جرب طباعة «صفحة اختبار» من شاشة التشخيص أو غيّر لغة الطباعة إلى PCL 5e أو PostScript."
        }
        return PrintProgress.Failed(
            title = "تعذر إكمال الطباعة",
            details = msg,
            suggestion = suggestion
        )
    }
}
