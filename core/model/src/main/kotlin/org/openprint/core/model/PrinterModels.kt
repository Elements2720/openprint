package org.openprint.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ConnectionType {
    NETWORK_RAW_9100,
    NETWORK_IPP,
    NETWORK_LPR_515,
    USB_OTG
}

@Serializable
enum class PdlFormat {
    AUTO,
    PCL5E_MONO,
    PCL5C_COLOR,
    POSTSCRIPT,
    PDF_DIRECT,
    PWG_RASTER,
    PCLM
}

@Serializable
enum class PaperSize(
    val widthPt: Float,
    val heightPt: Float,
    val widthMm: Int,
    val heightMm: Int,
    val pwgName: String,
    val pclCode: Int,
    val labelEn: String,
    val labelAr: String
) {
    A4(595.28f, 841.89f, 210, 297, "iso_a4_210x297mm", 26, "A4 (210 × 297 mm)", "A4 (عادي)"),
    A5(419.53f, 595.28f, 148, 210, "iso_a5_148x210mm", 25, "A5 (148 × 210 mm)", "A5 (نصف A4)"),
    LETTER(612f, 792f, 216, 279, "na_letter_8.5x11in", 2, "Letter (8.5 × 11 in)", "Letter (أمريكي)"),
    LEGAL(612f, 1008f, 216, 356, "na_legal_8.5x14in", 3, "Legal (8.5 × 14 in)", "Legal (طويل)"),
    B5(498.90f, 708.66f, 176, 250, "iso_b5_176x250mm", 45, "B5 (176 × 250 mm)", "B5"),
    PHOTO_4X6(288f, 432f, 102, 152, "na_index-4x6_4x6in", 71, "4 × 6 in Photo", "صورة 10×15 سم")
}

@Serializable
enum class DuplexMode {
    NONE,
    LONG_EDGE,
    SHORT_EDGE,
    MANUAL_LONG_EDGE,
    MANUAL_SHORT_EDGE;

    val isHardwareDuplex: Boolean
        get() = this == LONG_EDGE || this == SHORT_EDGE

    val isManualDuplex: Boolean
        get() = this == MANUAL_LONG_EDGE || this == MANUAL_SHORT_EDGE
}

@Serializable
enum class ColorMode {
    MONOCHROME,
    COLOR
}

@Serializable
enum class PrintQuality(val dpi: Int, val economode: Boolean) {
    DRAFT_300(300, true),
    NORMAL_300(300, false),
    HIGH_600(600, false)
}

@Serializable
enum class Orientation {
    AUTO,
    PORTRAIT,
    LANDSCAPE
}

@Serializable
enum class PageFilter {
    ALL,
    ODD_ONLY,
    EVEN_ONLY
}

@Serializable
enum class TraySource(val pjlValue: String?, val pclMediaPosition: Int) {
    AUTO(null, -1),
    TRAY1("TRAY1", 1),
    TRAY2("TRAY2", 4),
    BYPASS("BYPASS", 2)
}

@Serializable
data class MarkerSupply(
    val name: String,
    val colorHex: String? = null,
    val levelPercent: Int? = null // 0..100 or null if unknown
)

@Serializable
data class PrinterCapabilities(
    val supportedPdls: Set<PdlFormat> = setOf(PdlFormat.PCL5E_MONO),
    val supportsDuplex: Boolean = false,
    val supportsColor: Boolean = false,
    val maxDpi: Int = 600,
    val supportsPjl: Boolean = true,
    val ramMb: Int? = null,
    val safePdfBatchPages: Int = 10,
    val pclPreset: String = "lj4d",
    val markers: List<MarkerSupply> = emptyList(),
    val statusText: String? = null,
    val requiresGdiDriver: Boolean = false,
    val gdiFamilyHint: String? = null
)

@Serializable
data class SavedPrinter(
    val id: String,
    val displayName: String,
    val make: String = "",
    val model: String = "",
    val host: String? = null,
    val port: Int = 9100,
    val ippUri: String? = null,
    val lprQueue: String = "lp",
    val usbVendorId: Int? = null,
    val usbProductId: Int? = null,
    val usbSerial: String? = null,
    val connectionType: ConnectionType = ConnectionType.NETWORK_RAW_9100,
    val preferredPdl: PdlFormat = PdlFormat.AUTO,
    val capabilities: PrinterCapabilities = PrinterCapabilities(),
    val webAdminUrl: String? = null,
    val deviceIdRaw: String? = null,
    val discoverySource: String = "manual",
    val lastSeenEpochMs: Long = 0L
) {
    fun resolveEffectivePdl(settings: PrintSettings): PdlFormat {
        val explicit = if (settings.overridePdl != PdlFormat.AUTO) settings.overridePdl else preferredPdl
        if (explicit != PdlFormat.AUTO) return explicit

        val supported = capabilities.supportedPdls
        val wantColor = settings.colorMode == ColorMode.COLOR && capabilities.supportsColor

        return when (connectionType) {
            ConnectionType.NETWORK_IPP -> when {
                PdlFormat.PWG_RASTER in supported -> PdlFormat.PWG_RASTER
                PdlFormat.PCLM in supported -> PdlFormat.PCLM
                PdlFormat.PDF_DIRECT in supported -> PdlFormat.PDF_DIRECT
                PdlFormat.PCL5E_MONO in supported -> if (wantColor) PdlFormat.PCL5C_COLOR else PdlFormat.PCL5E_MONO
                PdlFormat.POSTSCRIPT in supported -> PdlFormat.POSTSCRIPT
                else -> PdlFormat.PWG_RASTER
            }
            ConnectionType.NETWORK_RAW_9100,
            ConnectionType.NETWORK_LPR_515,
            ConnectionType.USB_OTG -> when {
                wantColor && PdlFormat.PCL5C_COLOR in supported -> PdlFormat.PCL5C_COLOR
                !wantColor && PdlFormat.PCL5E_MONO in supported -> PdlFormat.PCL5E_MONO
                PdlFormat.POSTSCRIPT in supported -> PdlFormat.POSTSCRIPT
                PdlFormat.PDF_DIRECT in supported -> PdlFormat.PDF_DIRECT
                PdlFormat.PWG_RASTER in supported -> PdlFormat.PWG_RASTER
                else -> PdlFormat.PCL5E_MONO
            }
        }
    }
}

@Serializable
data class PrintSettings(
    val pageRangeSpec: String = "",
    val pageFilter: PageFilter = PageFilter.ALL,
    val reverseOrder: Boolean = false,
    val copies: Int = 1,
    val collate: Boolean = true,
    val paperSize: PaperSize = PaperSize.A4,
    val duplexMode: DuplexMode = DuplexMode.NONE,
    val colorMode: ColorMode = ColorMode.MONOCHROME,
    val quality: PrintQuality = PrintQuality.NORMAL_300,
    val orientation: Orientation = Orientation.AUTO,
    val pagesPerSheet: Int = 1, // 1, 2, or 4
    val fitToPage: Boolean = true,
    val tonerSave: Boolean = false,
    val optimizeScannedDocument: Boolean = false,
    val pdfBatchSizePages: Int = 10,
    val traySource: TraySource = TraySource.AUTO,
    val overridePdl: PdlFormat = PdlFormat.AUTO
)

@Serializable
data class PrintHistoryEntry(
    val id: String,
    val documentName: String,
    val printerName: String,
    val pdlUsed: PdlFormat,
    val totalPages: Int,
    val bytesSent: Long,
    val success: Boolean,
    val message: String,
    val timestampMs: Long
)

sealed interface PrintProgress {
    data object Idle : PrintProgress
    data class Preparing(val message: String) : PrintProgress
    data class Streaming(
        val currentPage: Int,
        val totalPages: Int,
        val bytesSent: Long,
        val pdlFormat: PdlFormat,
        val phaseLabel: String = ""
    ) : PrintProgress
    data class WaitingForManualFlip(
        val frontsPrinted: Int,
        val backsToPrint: Int,
        val shortEdge: Boolean
    ) : PrintProgress
    data class Completed(
        val pagesPrinted: Int,
        val bytesSent: Long,
        val elapsedMs: Long,
        val pdlUsed: PdlFormat
    ) : PrintProgress
    data class Cancelled(val pagesPrinted: Int) : PrintProgress
    data class Failed(
        val title: String,
        val details: String,
        val suggestion: String
    ) : PrintProgress
}
