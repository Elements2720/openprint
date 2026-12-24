package org.openprint.protocol.ipp

import de.gmuth.ipp.attributes.ColorMode as IppColorMode
import de.gmuth.ipp.attributes.DocumentFormat as IppDocumentFormat
import de.gmuth.ipp.attributes.Media as IppMedia
import de.gmuth.ipp.attributes.Sides as IppSides
import de.gmuth.ipp.attributes.TemplateAttributes
import de.gmuth.ipp.client.IppConfig
import de.gmuth.ipp.client.IppPrinter
import de.gmuth.ipp.core.IppAttributeBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.openprint.core.model.ColorMode
import org.openprint.core.model.DuplexMode
import org.openprint.core.model.MarkerSupply
import org.openprint.core.model.PdlFormat
import org.openprint.core.model.PrintSettings
import org.openprint.core.model.PrinterCapabilities
import org.openprint.core.model.PrinterProfileMatcher
import java.io.File
import java.io.InputStream
import java.net.URI
import java.time.Duration

/**
 * Resilient IPP / IPPS adapter built on top of gmuth/ipp-client-kotlin (MIT).
 * Probes real printer attributes (formats, duplex, color, markers) and submits jobs.
 */
object IppPrinterBridge {

    data class IppProbeInfo(
        val uri: String,
        val name: String,
        val makeAndModel: String,
        val stateText: String,
        val capabilities: PrinterCapabilities,
        val rawDocumentFormats: Set<String>
    )

    private fun buildConfig(timeoutSeconds: Long = 8): IppConfig = IppConfig(
        userName = "OpenPrint",
        timeout = Duration.ofSeconds(timeoutSeconds)
    )

    /**
     * Tries common IPP resource paths (/ipp/print, /ipp/printer, /ipp, /) for a given host/port.
     */
    suspend fun probeHost(host: String, port: Int = 631, scheme: String = "ipp"): IppProbeInfo? =
        withContext(Dispatchers.IO) {
            val paths = listOf("/ipp/print", "/ipp/printer", "/ipp", "/")
            for (path in paths) {
                val uriStr = "$scheme://$host:$port$path"
                val info = runCatching { probeUri(uriStr) }.getOrNull()
                if (info != null) return@withContext info
            }
            null
        }

    suspend fun probeUri(uriString: String): IppProbeInfo = withContext(Dispatchers.IO) {
        val printer = IppPrinter(URI.create(uriString), ippConfig = buildConfig(timeoutSeconds = 6))
        val formats = runCatching { printer.documentFormatSupported.toSet() }.getOrDefault(emptySet())
        val makeModel = runCatching { printer.makeAndModel.text }.getOrDefault("")
        val printerName = runCatching { printer.name.text }
            .getOrDefault(makeModel.ifBlank { URI.create(uriString).host ?: "IPP Printer" })
        val stateStr = runCatching { printer.state.name }.getOrDefault("Idle")

        val sidesSupported = runCatching { printer.sidesSupported }.getOrDefault(emptyList())
        val supportsDuplex = sidesSupported.any { it.contains("two-sided", ignoreCase = true) }
        val supportsColor = runCatching { printer.colorSupported }.getOrDefault(false)

        val markers = runCatching {
            printer.markers.map { m ->
                MarkerSupply(
                    name = m.name,
                    colorHex = m.colorCode,
                    levelPercent = m.levelPercent().takeIf { it in 0..100 }
                )
            }
        }.getOrDefault(emptyList())

        val matched = PrinterProfileMatcher.match("$makeModel $printerName")
        val baseCaps = matched?.capabilities ?: PrinterCapabilities()
        val mergedCaps = PrinterProfileMatcher.mergeCapabilities(
            base = baseCaps.copy(markers = markers, statusText = stateStr),
            cmdTokens = emptySet(),
            ippFormats = formats,
            ippDuplex = supportsDuplex,
            ippColor = supportsColor
        )

        IppProbeInfo(
            uri = uriString,
            name = printerName,
            makeAndModel = makeModel,
            stateText = stateStr,
            capabilities = mergedCaps,
            rawDocumentFormats = formats
        )
    }

    data class IppJobSubmissionResult(
        val jobId: Int,
        val stateName: String
    )

    suspend fun printFile(
        ippUri: String,
        file: File,
        jobName: String,
        pdl: PdlFormat,
        settings: PrintSettings
    ): IppJobSubmissionResult = withContext(Dispatchers.IO) {
        val printer = IppPrinter(URI.create(ippUri), ippConfig = buildConfig(timeoutSeconds = 60))
        val attrs = buildJobAttributes(jobName, pdl, settings)
        val job = printer.printJob(file, attrs)
        IppJobSubmissionResult(
            jobId = job.id,
            stateName = runCatching { job.state.name }.getOrDefault("Submitted")
        )
    }

    suspend fun printStream(
        ippUri: String,
        inputStream: InputStream,
        jobName: String,
        pdl: PdlFormat,
        settings: PrintSettings
    ): IppJobSubmissionResult = withContext(Dispatchers.IO) {
        val printer = IppPrinter(URI.create(ippUri), ippConfig = buildConfig(timeoutSeconds = 120))
        val attrs = buildJobAttributes(jobName, pdl, settings)
        val job = printer.printJob(inputStream, attrs)
        IppJobSubmissionResult(
            jobId = job.id,
            stateName = runCatching { job.state.name }.getOrDefault("Submitted")
        )
    }

    private fun buildJobAttributes(
        jobName: String,
        pdl: PdlFormat,
        settings: PrintSettings
    ): List<IppAttributeBuilder> {
        val list = mutableListOf<IppAttributeBuilder>()
        list += TemplateAttributes.jobName(jobName.take(64))
        list += ippDocumentFormatFor(pdl)
        list += TemplateAttributes.copies(settings.copies.coerceIn(1, 99))
        list += IppMedia(settings.paperSize.pwgName)

        when (settings.duplexMode) {
            DuplexMode.LONG_EDGE -> list += IppSides.TwoSidedLongEdge
            DuplexMode.SHORT_EDGE -> list += IppSides.TwoSidedShortEdge
            else -> list += IppSides.OneSided
        }

        list += if (settings.colorMode == ColorMode.COLOR) {
            IppColorMode.Color
        } else {
            IppColorMode.Monochrome
        }

        return list
    }

    private fun ippDocumentFormatFor(pdl: PdlFormat): IppDocumentFormat = when (pdl) {
        PdlFormat.PDF_DIRECT -> IppDocumentFormat.PDF
        PdlFormat.POSTSCRIPT -> IppDocumentFormat.POSTSCRIPT
        PdlFormat.PWG_RASTER -> IppDocumentFormat.PWG_RASTER
        PdlFormat.PCLM -> IppDocumentFormat("application/pclm")
        PdlFormat.PCL5E_MONO, PdlFormat.PCL5C_COLOR -> IppDocumentFormat.HP_PCL
        PdlFormat.AUTO -> IppDocumentFormat.OCTET_STREAM
    }
}
