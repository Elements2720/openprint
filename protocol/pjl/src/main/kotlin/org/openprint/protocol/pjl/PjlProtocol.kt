package org.openprint.protocol.pjl

import org.openprint.core.model.DuplexMode
import org.openprint.core.model.PaperSize
import org.openprint.core.model.PdlFormat
import org.openprint.core.model.PrintSettings
import org.openprint.core.model.TraySource
import java.io.FilterOutputStream
import java.io.OutputStream

/**
 * Printer Job Language (PJL) & IEEE 1284 Device ID helpers.
 * Tested against standard HP/Ricoh/Kyocera/Xerox/Canon/Brother/OKI PJL specifications.
 */
object PjlProtocol {
    const val UEL = "\u001B%-12345X"
    private const val CRLF = "\r\n"

    fun buildInfoIdQuery(): ByteArray =
        "${UEL}@PJL INFO ID${CRLF}${UEL}".toByteArray(Charsets.US_ASCII)

    fun buildInfoVariablesQuery(): ByteArray =
        "${UEL}@PJL INFO VARIABLES${CRLF}${UEL}".toByteArray(Charsets.US_ASCII)

    fun buildInfoStatusQuery(): ByteArray =
        "${UEL}@PJL INFO STATUS${CRLF}${UEL}".toByteArray(Charsets.US_ASCII)

    fun buildCancelResetSequence(): ByteArray =
        "${UEL}@PJL EOJ${CRLF}${UEL}\u001BE${UEL}".toByteArray(Charsets.US_ASCII)

    /**
     * Wraps a PCL5e/PCL5c, PostScript, or PDF Direct payload with standards-compliant PJL job commands.
     * Note: Ricoh SP 4510DN and most office lasers honor @PJL SET DUPLEX / BINDING / ECONOMODE / COPIES
     * when placed before @PJL ENTER LANGUAGE.
     */
    fun buildJobHeader(
        jobName: String,
        pdl: PdlFormat,
        settings: PrintSettings,
        copiesOverride: Int = settings.copies,
        includeHardwareDuplex: Boolean = settings.duplexMode.isHardwareDuplex
    ): ByteArray {
        val safeName = jobName.replace("\"", "'").replace("\r", " ").replace("\n", " ").take(64)
        val sb = StringBuilder()
        sb.append(UEL).append("@PJL").append(CRLF)
        sb.append("@PJL JOB NAME=\"").append(safeName).append("\"").append(CRLF)
        sb.append("@PJL SET RESOLUTION=").append(settings.quality.dpi).append(CRLF)

        if (settings.tonerSave || settings.quality.economode) {
            sb.append("@PJL SET ECONOMODE=ON").append(CRLF)
        } else {
            sb.append("@PJL SET ECONOMODE=OFF").append(CRLF)
        }

        if (includeHardwareDuplex) {
            sb.append("@PJL SET DUPLEX=ON").append(CRLF)
            val binding = if (settings.duplexMode == DuplexMode.SHORT_EDGE) "SHORTEDGE" else "LONGEDGE"
            sb.append("@PJL SET BINDING=").append(binding).append(CRLF)
        } else {
            sb.append("@PJL SET DUPLEX=OFF").append(CRLF)
        }

        val safeCopies = copiesOverride.coerceIn(1, 99)
        if (safeCopies > 1) {
            if (settings.collate) {
                sb.append("@PJL SET QTY=").append(safeCopies).append(CRLF)
            } else {
                sb.append("@PJL SET COPIES=").append(safeCopies).append(CRLF)
            }
        }

        sb.append("@PJL SET PAPER=").append(pjlPaperName(settings.paperSize)).append(CRLF)

        val tray = settings.traySource.pjlValue
        if (tray != null) {
            sb.append("@PJL SET MEDIASOURCE=").append(tray).append(CRLF)
        }

        val enterLang = when (pdl) {
            PdlFormat.PCL5E_MONO, PdlFormat.PCL5C_COLOR -> "PCL"
            PdlFormat.POSTSCRIPT -> "POSTSCRIPT"
            PdlFormat.PDF_DIRECT -> "PDF"
            else -> null
        }
        if (enterLang != null) {
            sb.append("@PJL ENTER LANGUAGE=").append(enterLang).append(CRLF)
        }

        return sb.toString().toByteArray(Charsets.US_ASCII)
    }

    fun buildJobFooter(jobName: String): ByteArray {
        val safeName = jobName.replace("\"", "'").replace("\r", " ").replace("\n", " ").take(64)
        return "${UEL}@PJL EOJ NAME=\"${safeName}\"${CRLF}${UEL}".toByteArray(Charsets.US_ASCII)
    }

    fun pjlPaperName(size: PaperSize): String = when (size) {
        PaperSize.A4 -> "A4"
        PaperSize.A5 -> "A5"
        PaperSize.LETTER -> "LETTER"
        PaperSize.LEGAL -> "LEGAL"
        PaperSize.B5 -> "JISB5"
        PaperSize.PHOTO_4X6 -> "CUSTOM"
    }

    data class PjlProbeResult(
        val idString: String? = null,
        val languages: Set<String> = emptySet(),
        val supportsDuplex: Boolean? = null,
        val statusCode: Int? = null,
        val statusDisplay: String? = null,
        val rawResponse: String = ""
    )

    fun parseInfoId(response: String): String? {
        val lines = response.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val idx = lines.indexOfFirst { it.startsWith("@PJL INFO ID", ignoreCase = true) }
        val candidate = if (idx >= 0 && idx + 1 < lines.size) lines[idx + 1] else lines.firstOrNull { !it.startsWith("@PJL") }
        return candidate?.trim('"', ' ', '\u000C')?.takeIf { it.isNotBlank() }
    }

    fun parseInfoVariables(response: String): PjlProbeResult {
        val languages = mutableSetOf<String>()
        var supportsDuplex: Boolean? = null
        val lines = response.lines().map { it.trim() }
        var inLangBlock = false
        var inDuplexBlock = false

        for (line in lines) {
            when {
                line.startsWith("LPARM:", ignoreCase = true) || line.contains("ENTER LANGUAGE", ignoreCase = true) -> {
                    inLangBlock = true; inDuplexBlock = false
                }
                line.startsWith("PERSONALITY=", ignoreCase = true) || line.startsWith("LANGUAGE=", ignoreCase = true) -> {
                    inLangBlock = true; inDuplexBlock = false
                    line.substringAfter("=").split(" ", ",").map { it.trim() }.filter { it.isNotEmpty() }
                        .forEach { if (isKnownLanguageToken(it)) languages += it.uppercase() }
                }
                line.startsWith("DUPLEX=", ignoreCase = true) -> {
                    inDuplexBlock = true; inLangBlock = false
                    if (line.contains("ON", ignoreCase = true)) supportsDuplex = true
                }
                line.contains("=") && !line.startsWith(" ") -> {
                    inLangBlock = false
                    inDuplexBlock = false
                }
                inLangBlock -> {
                    line.split(" ", "\t", ",").map { it.trim() }.forEach {
                        if (isKnownLanguageToken(it)) languages += it.uppercase()
                    }
                }
                inDuplexBlock -> {
                    if (line.equals("ON", ignoreCase = true)) supportsDuplex = true
                }
            }
        }
        return PjlProbeResult(
            languages = languages,
            supportsDuplex = supportsDuplex,
            rawResponse = response
        )
    }

    fun parseInfoStatus(response: String): Pair<Int?, String?> {
        var code: Int? = null
        var display: String? = null
        for (line in response.lines()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("CODE=", ignoreCase = true)) {
                code = trimmed.substringAfter("=").trim().toIntOrNull()
            } else if (trimmed.startsWith("DISPLAY=", ignoreCase = true)) {
                display = trimmed.substringAfter("=").trim().trim('"')
            }
        }
        return code to display
    }

    private fun isKnownLanguageToken(token: String): Boolean {
        val u = token.uppercase()
        return u in setOf("PCL", "PCL5", "PCL5E", "PCL5C", "PCL6", "PCLXL", "POSTSCRIPT", "PS", "PS3", "PDF", "AUTO")
    }
}

/**
 * Parses IEEE 1284 Device ID strings returned by USB GET_DEVICE_ID or SNMP hrDeviceDescr/ppmPrinterIEEE1284DeviceId.
 * Example (Ricoh SP 4510DN): "MFG:RICOH;MDL:SP 4510DN;CMD:POSTSCRIPT,PDF,PCL5E,PCL6;"
 */
object Ieee1284Parser {
    data class DeviceId(
        val manufacturer: String? = null,
        val model: String? = null,
        val commandSets: Set<String> = emptySet(),
        val description: String? = null,
        val raw: String
    ) {
        val displayName: String
            get() = listOfNotNull(manufacturer, model)
                .joinToString(" ")
                .ifBlank { description ?: raw.take(48) }
    }

    fun parse(raw: String): DeviceId {
        val clean = raw.trim('\u0000', ' ', '\r', '\n')
        val map = mutableMapOf<String, String>()
        for (entry in clean.split(";")) {
            val colon = entry.indexOf(':')
            if (colon > 0) {
                val key = entry.substring(0, colon).trim().uppercase()
                val value = entry.substring(colon + 1).trim()
                if (key.isNotEmpty() && value.isNotEmpty()) {
                    map[key] = value
                }
            }
        }
        val mfg = map["MFG"] ?: map["MANUFACTURER"]
        val mdl = map["MDL"] ?: map["MODEL"]
        val des = map["DES"] ?: map["DESCRIPTION"]
        val cmdRaw = map["CMD"] ?: map["COMMAND SET"] ?: ""
        val cmds = cmdRaw.split(",", " ").map { it.trim().uppercase() }.filter { it.isNotEmpty() }.toSet()
        return DeviceId(
            manufacturer = mfg,
            model = mdl,
            commandSets = cmds,
            description = des,
            raw = clean
        )
    }
}

/**
 * Streaming filter that injects PCL5 duplex/tray/paper-size escape commands right after
 * MuPDF's initial `<ESC>E` reset sequence, so printers that prefer in-band PCL escapes
 * (in addition to PJL headers) honor duplex and paper size reliably.
 */
class PclEscapeInjectorOutputStream(
    out: OutputStream,
    private val duplexMode: DuplexMode,
    private val paperSize: PaperSize,
    private val traySource: TraySource
) : FilterOutputStream(out) {

    private var injected = false
    private var prevWasEsc = false

    private val injectionBytes: ByteArray by lazy {
        val sb = StringBuilder()
        // Paper size: <ESC>&l<codeA>
        sb.append("\u001B&l").append(paperSize.pclCode).append("A")
        // Duplex: <ESC>&l1S (Long edge) or <ESC>&l2S (Short edge) or <ESC>&l0S (Simplex)
        when (duplexMode) {
            DuplexMode.LONG_EDGE -> sb.append("\u001B&l1S")
            DuplexMode.SHORT_EDGE -> sb.append("\u001B&l2S")
            else -> sb.append("\u001B&l0S")
        }
        if (traySource.pclMediaPosition >= 0) {
            sb.append("\u001B&l").append(traySource.pclMediaPosition).append("H")
        }
        sb.toString().toByteArray(Charsets.US_ASCII)
    }

    override fun write(b: Int) {
        out.write(b)
        if (!injected) {
            val byteVal = b and 0xFF
            if (prevWasEsc && byteVal == 'E'.code) {
                out.write(injectionBytes)
                injected = true
            }
            prevWasEsc = (byteVal == 0x1B)
        }
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (injected) {
            out.write(b, off, len)
            return
        }
        for (i in off until off + len) {
            write(b[i].toInt())
        }
    }
}
