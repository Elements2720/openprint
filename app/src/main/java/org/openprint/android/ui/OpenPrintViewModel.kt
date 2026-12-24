package org.openprint.android.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.openprint.android.data.NetworkUtils
import org.openprint.android.data.PrinterRepository
import org.openprint.android.print.PrintJobCoordinator
import org.openprint.android.render.DocumentImporter
import org.openprint.android.render.ImportedDocument
import org.openprint.android.render.TestPageGenerator
import org.openprint.android.service.PrintForegroundService
import org.openprint.android.usb.UsbPrinterManager
import org.openprint.core.layout.LayoutPlanner
import org.openprint.core.model.ColorMode
import org.openprint.core.model.DuplexMode
import org.openprint.core.model.PdlFormat
import org.openprint.core.model.PrintHistoryEntry
import org.openprint.core.model.PrintProgress
import org.openprint.core.model.PrintSettings
import org.openprint.core.model.SavedPrinter
import org.openprint.discovery.network.NetworkPrinterDiscovery
import java.util.UUID

data class DiscoveryUiState(
    val isScanning: Boolean = false,
    val scannedHosts: Int = 0,
    val totalHosts: Int = 254,
    val localIp: String? = null,
    val discoveredNetworkPrinters: List<SavedPrinter> = emptyList(),
    val connectedUsbPrinters: List<UsbPrinterManager.UsbPrinterHandle> = emptyList(),
    val isProbingManualIp: Boolean = false,
    val statusMessage: String? = null
)

class OpenPrintViewModel(application: Application) : AndroidViewModel(application) {

    private val ctx = application.applicationContext
    private val repository = PrinterRepository(ctx)
    private val coordinator = PrintJobCoordinator(ctx)

    val savedPrinters: StateFlow<List<SavedPrinter>> = repository.savedPrinters
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val selectedPrinterId: StateFlow<String?> = repository.selectedPrinterId
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val activePrinter: StateFlow<SavedPrinter?> = combine(savedPrinters, selectedPrinterId) { list, id ->
        list.firstOrNull { it.id == id } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val printHistory: StateFlow<List<PrintHistoryEntry>> = repository.printHistory
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val isArabic: StateFlow<Boolean> = combine(repository.appLanguage) { arr -> arr[0] != "en" }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    private val _importedDoc = MutableStateFlow<ImportedDocument?>(null)
    val importedDoc: StateFlow<ImportedDocument?> = _importedDoc.asStateFlow()

    private val _isImportingDoc = MutableStateFlow(false)
    val isImportingDoc: StateFlow<Boolean> = _isImportingDoc.asStateFlow()

    private val _importError = MutableStateFlow<String?>(null)
    val importError: StateFlow<String?> = _importError.asStateFlow()

    private val _previewPageIdx = MutableStateFlow(0)
    val previewPageIdx: StateFlow<Int> = _previewPageIdx.asStateFlow()

    private val _previewBitmap = MutableStateFlow<Bitmap?>(null)
    val previewBitmap: StateFlow<Bitmap?> = _previewBitmap.asStateFlow()

    private val _printSettings = MutableStateFlow(PrintSettings())
    val printSettings: StateFlow<PrintSettings> = _printSettings.asStateFlow()

    private val _printProgress = MutableStateFlow<PrintProgress>(PrintProgress.Idle)
    val printProgress: StateFlow<PrintProgress> = _printProgress.asStateFlow()

    private val _discoveryState = MutableStateFlow(DiscoveryUiState())
    val discoveryState: StateFlow<DiscoveryUiState> = _discoveryState.asStateFlow()

    private var scanJob: Job? = null
    private var printJob: Job? = null
    private var previewJob: Job? = null

    init {
        refreshUsbAndLocalIp()
    }

    fun toggleLanguage() {
        viewModelScope.launch {
            repository.setLanguage(if (isArabic.value) "en" else "ar")
        }
    }

    fun refreshUsbAndLocalIp() {
        val localIp = NetworkUtils.getLocalWifiIpv4(ctx)
        val usbList = UsbPrinterManager.findConnectedPrinters(ctx)
        _discoveryState.value = _discoveryState.value.copy(
            localIp = localIp,
            connectedUsbPrinters = usbList
        )
    }

    fun startNetworkScan() {
        if (_discoveryState.value.isScanning) return
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            val localIp = NetworkUtils.getLocalWifiIpv4(ctx)
            val localAddr = NetworkUtils.getLocalInetAddress(ctx)
            val usbList = UsbPrinterManager.findConnectedPrinters(ctx)

            if (localIp == null || localAddr == null) {
                _discoveryState.value = _discoveryState.value.copy(
                    isScanning = false,
                    localIp = null,
                    connectedUsbPrinters = usbList,
                    statusMessage = if (isArabic.value) {
                        "الموبايل غير متصل بشبكة Wi-Fi حالياً — اتصل بنفس راوتر الطابعة ثم أعد المسح."
                    } else {
                        "Phone is not connected to Wi-Fi — join your printer's router network first."
                    }
                )
                return@launch
            }

            _discoveryState.value = _discoveryState.value.copy(
                isScanning = true,
                scannedHosts = 0,
                totalHosts = 254,
                localIp = localIp,
                connectedUsbPrinters = usbList,
                discoveredNetworkPrinters = emptyList(),
                statusMessage = if (isArabic.value) {
                    "جاري مسح الشبكة ($localIp) عبر mDNS وSNMP وPort 9100..."
                } else {
                    "Scanning subnet ($localIp) via mDNS, SNMP, and Port 9100..."
                }
            )

            val foundMap = linkedMapOf<String, SavedPrinter>()
            val lock = NetworkUtils.acquireMulticastLock(ctx)
            try {
                val mdnsDeferred = async(Dispatchers.IO) {
                    NetworkPrinterDiscovery.discoverMdns(localAddr, durationMs = 3_500L) { printer ->
                        synchronized(foundMap) {
                            foundMap[printer.host ?: printer.id] = printer
                            _discoveryState.value = _discoveryState.value.copy(
                                discoveredNetworkPrinters = foundMap.values.toList()
                            )
                        }
                    }
                }
                val lanDeferred = async(Dispatchers.IO) {
                    NetworkPrinterDiscovery.scanSubnet(
                        localIpv4 = localIp,
                        onProgress = { scanned, total ->
                            _discoveryState.value = _discoveryState.value.copy(
                                scannedHosts = scanned,
                                totalHosts = total
                            )
                        },
                        onPrinterFound = { printer ->
                            synchronized(foundMap) {
                                foundMap[printer.host ?: printer.id] = printer
                                _discoveryState.value = _discoveryState.value.copy(
                                    discoveredNetworkPrinters = foundMap.values.toList()
                                )
                            }
                        }
                    )
                }

                mdnsDeferred.await()
                lanDeferred.await()

                val count = foundMap.size
                _discoveryState.value = _discoveryState.value.copy(
                    isScanning = false,
                    discoveredNetworkPrinters = foundMap.values.toList(),
                    statusMessage = if (count > 0) {
                        if (isArabic.value) "تم العثور على $count طابعة على الشبكة!" else "Found $count printer(s) on your network!"
                    } else {
                        if (isArabic.value) {
                            "لم يتم العثور على طابعة تلقائياً. تأكد من تشغيل الطابعة وتوصيلها بالراوتر أو أضف الـ IP يدوياً."
                        } else {
                            "No printers found automatically. Ensure the printer is on the router or add its IP manually."
                        }
                    }
                )
            } finally {
                NetworkUtils.releaseMulticastLock(lock)
            }
        }
    }

    fun probeAndAddManualIp(host: String, portText: String) {
        val trimmed = host.trim()
        if (trimmed.isEmpty()) return
        val port = portText.trim().toIntOrNull()

        viewModelScope.launch {
            _discoveryState.value = _discoveryState.value.copy(
                isProbingManualIp = true,
                statusMessage = if (isArabic.value) "جاري فحص الطابعة $trimmed..." else "Probing $trimmed..."
            )
            val probed = NetworkPrinterDiscovery.probeHost(trimmed, explicitPort = port, discoverySource = "manual")
            if (probed != null) {
                repository.upsertPrinter(probed, selectImmediately = true)
                _discoveryState.value = _discoveryState.value.copy(
                    isProbingManualIp = false,
                    statusMessage = if (isArabic.value) {
                        "تمت إضافة الطابعة: ${probed.displayName} (${probed.connectionType.name})"
                    } else {
                        "Added printer: ${probed.displayName} (${probed.connectionType.name})"
                    }
                )
            } else {
                _discoveryState.value = _discoveryState.value.copy(
                    isProbingManualIp = false,
                    statusMessage = if (isArabic.value) {
                        "تعذر الوصول للعنوان $trimmed على بورت 9100/631/515. راجع الـ IP وتأكد إن الموبايل على نفس شبكة الواي فاي."
                    } else {
                        "Could not reach $trimmed on ports 9100/631/515. Verify the IP and Wi-Fi network."
                    }
                )
            }
        }
    }

    fun saveAndSelectPrinter(printer: SavedPrinter) {
        viewModelScope.launch {
            repository.upsertPrinter(printer, selectImmediately = true)
            // Adapt default color/duplex settings nicely to printer capabilities
            val cur = _printSettings.value
            _printSettings.value = cur.copy(
                colorMode = if (!printer.capabilities.supportsColor) ColorMode.MONOCHROME else cur.colorMode,
                duplexMode = if (cur.duplexMode.isHardwareDuplex && !printer.capabilities.supportsDuplex) {
                    DuplexMode.NONE
                } else cur.duplexMode
            )
        }
    }

    fun selectPrinter(printerId: String) {
        viewModelScope.launch { repository.selectPrinter(printerId) }
    }

    fun deletePrinter(printerId: String) {
        viewModelScope.launch { repository.deletePrinter(printerId) }
    }

    fun updatePrinterPreferredPdl(printer: SavedPrinter, pdl: PdlFormat) {
        viewModelScope.launch {
            repository.upsertPrinter(printer.copy(preferredPdl = pdl), selectImmediately = false)
        }
    }

    fun requestUsbPermission(handle: UsbPrinterManager.UsbPrinterHandle) {
        UsbPrinterManager.requestPermission(ctx, handle.device)
    }

    fun importUri(uri: Uri) {
        viewModelScope.launch {
            _isImportingDoc.value = true
            _importError.value = null
            try {
                val doc = DocumentImporter.importUri(
                    context = ctx,
                    uri = uri,
                    optimizeScan = _printSettings.value.optimizeScannedDocument
                )
                _importedDoc.value = doc
                _previewPageIdx.value = 0
                _printSettings.value = _printSettings.value.copy(pageRangeSpec = "")
                loadPreviewPage(0)
            } catch (ex: Exception) {
                _importError.value = ex.message ?: "Failed to open file"
            } finally {
                _isImportingDoc.value = false
            }
        }
    }

    fun importSharedText(title: String, text: String) {
        viewModelScope.launch {
            _isImportingDoc.value = true
            _importError.value = null
            try {
                val doc = DocumentImporter.importPlainText(ctx, title, text)
                _importedDoc.value = doc
                _previewPageIdx.value = 0
                loadPreviewPage(0)
            } catch (ex: Exception) {
                _importError.value = ex.message ?: "Failed to prepare text"
            } finally {
                _isImportingDoc.value = false
            }
        }
    }

    fun setPreviewPage(index: Int) {
        val doc = _importedDoc.value ?: return
        val clamped = index.coerceIn(0, (doc.pageCount - 1).coerceAtLeast(0))
        _previewPageIdx.value = clamped
        loadPreviewPage(clamped)
    }

    private fun loadPreviewPage(pageIndex: Int) {
        val doc = _importedDoc.value ?: return
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            val bmp = DocumentImporter.renderPreviewPage(
                file = doc.file,
                pageIndexZeroBased = pageIndex,
                maxWidthPx = 900,
                optimizeScan = _printSettings.value.optimizeScannedDocument
            )
            _previewBitmap.value = bmp
        }
    }

    fun updateSettings(transform: (PrintSettings) -> PrintSettings) {
        val oldOpt = _printSettings.value.optimizeScannedDocument
        val updated = transform(_printSettings.value)
        _printSettings.value = updated
        if (updated.optimizeScannedDocument != oldOpt && _importedDoc.value != null) {
            loadPreviewPage(_previewPageIdx.value)
        }
    }

    fun validatePageRange(): String? {
        val doc = _importedDoc.value ?: return null
        val res = LayoutPlanner.parsePageRange(_printSettings.value.pageRangeSpec, doc.pageCount)
        return res.errorMessage
    }

    fun startPrint() {
        val printer = activePrinter.value ?: return
        val doc = _importedDoc.value ?: return
        val settings = _printSettings.value

        launchPrintJob(
            printer = printer,
            file = doc.file,
            docName = doc.displayName,
            totalPages = doc.pageCount,
            settings = settings
        )
    }

    fun printDiagnosticTestPage(printer: SavedPrinter, pdlOverride: PdlFormat = PdlFormat.AUTO) {
        viewModelScope.launch {
            val testSettings = PrintSettings(
                paperSize = _printSettings.value.paperSize,
                overridePdl = pdlOverride,
                colorMode = ColorMode.MONOCHROME,
                duplexMode = DuplexMode.NONE
            )
            val effectivePdl = printer.resolveEffectivePdl(testSettings)
            val testFile = TestPageGenerator.generateDiagnosticTestPdf(
                context = ctx,
                printer = printer,
                pdl = effectivePdl,
                paperSize = testSettings.paperSize
            )
            launchPrintJob(
                printer = printer,
                file = testFile,
                docName = "OpenPrint Test Page",
                totalPages = 1,
                settings = testSettings
            )
        }
    }

    private fun launchPrintJob(
        printer: SavedPrinter,
        file: java.io.File,
        docName: String,
        totalPages: Int,
        settings: PrintSettings
    ) {
        printJob?.cancel()
        printJob = viewModelScope.launch {
            PrintForegroundService.updateNotification(ctx, "OpenPrint — ${printer.displayName}", "جاري تجهيز $docName...")
            val result = coordinator.executePrintJob(
                printer = printer,
                documentFile = file,
                documentName = docName,
                totalSourcePages = totalPages,
                settings = settings
            ) { progress ->
                _printProgress.value = progress
                if (progress is PrintProgress.Streaming) {
                    val kb = progress.bytesSent / 1024
                    PrintForegroundService.updateNotification(
                        context = ctx,
                        title = "OpenPrint — ${printer.displayName}",
                        body = "صفحة ${progress.currentPage}/${progress.totalPages} (${kb} KB)",
                        progress = progress.currentPage,
                        max = progress.totalPages
                    )
                }
            }
            PrintForegroundService.stop(ctx)

            val entry = when (result) {
                is PrintProgress.Completed -> PrintHistoryEntry(
                    id = UUID.randomUUID().toString(),
                    documentName = docName,
                    printerName = printer.displayName,
                    pdlUsed = result.pdlUsed,
                    totalPages = result.pagesPrinted,
                    bytesSent = result.bytesSent,
                    success = true,
                    message = "تمت الطباعة (${result.elapsedMs / 1000.0}s)",
                    timestampMs = System.currentTimeMillis()
                )
                is PrintProgress.Failed -> PrintHistoryEntry(
                    id = UUID.randomUUID().toString(),
                    documentName = docName,
                    printerName = printer.displayName,
                    pdlUsed = printer.resolveEffectivePdl(settings),
                    totalPages = totalPages,
                    bytesSent = 0L,
                    success = false,
                    message = "${result.title}: ${result.details}",
                    timestampMs = System.currentTimeMillis()
                )
                is PrintProgress.Cancelled -> PrintHistoryEntry(
                    id = UUID.randomUUID().toString(),
                    documentName = docName,
                    printerName = printer.displayName,
                    pdlUsed = printer.resolveEffectivePdl(settings),
                    totalPages = result.pagesPrinted,
                    bytesSent = 0L,
                    success = false,
                    message = "تم إلغاء الطباعة",
                    timestampMs = System.currentTimeMillis()
                )
                else -> null
            }
            if (entry != null) {
                repository.recordHistory(entry)
            }
        }
    }

    fun cancelPrintJob() {
        coordinator.cancelActiveJob()
    }

    fun confirmManualDuplexFlip() {
        coordinator.confirmManualFlipContinue()
    }

    fun dismissPrintDialog() {
        if (_printProgress.value !is PrintProgress.Streaming &&
            _printProgress.value !is PrintProgress.Preparing
        ) {
            _printProgress.value = PrintProgress.Idle
        }
    }

    fun clearHistory() {
        viewModelScope.launch { repository.clearHistory() }
    }

    fun buildDiagnosticsReport(printer: SavedPrinter?): String = buildString {
        appendLine("=== OpenPrint Diagnostics Report ===")
        appendLine("Local Wi-Fi IP: ${NetworkUtils.getLocalWifiIpv4(ctx) ?: "Not connected"}")
        if (printer == null) {
            appendLine("Selected Printer: None")
        } else {
            appendLine("Printer: ${printer.displayName}")
            appendLine("Make/Model: ${printer.make} / ${printer.model}")
            appendLine("Connection: ${printer.connectionType} (${printer.host ?: "USB"}:${printer.port})")
            appendLine("IPP URI: ${printer.ippUri ?: "N/A"}")
            appendLine("Preferred PDL: ${printer.preferredPdl}")
            appendLine("Supported PDLs: ${printer.capabilities.supportedPdls.joinToString()}")
            appendLine("Duplex: ${printer.capabilities.supportsDuplex} | Color: ${printer.capabilities.supportsColor} | PJL: ${printer.capabilities.supportsPjl}")
            appendLine("PCL Preset: ${printer.capabilities.pclPreset} | Safe PDF Batch: ${printer.capabilities.safePdfBatchPages} pages")
            appendLine("Status: ${printer.capabilities.statusText ?: "Unknown"}")
            appendLine("Device ID Raw: ${printer.deviceIdRaw ?: "None"}")
        }
    }
}
