package org.openprint.core.model

/**
 * Curated capability profiles sourced from OpenPrinting foomatic-db and manufacturer specs,
 * prioritizing legacy and refurbished office printers widely used in Egypt and MENA.
 */
object PrinterProfileMatcher {

    data class MatchedProfile(
        val make: String,
        val familyName: String,
        val capabilities: PrinterCapabilities,
        val recommendedPdl: PdlFormat
    )

    private data class Rule(
        val make: String,
        val familyName: String,
        val pattern: Regex,
        val capabilities: PrinterCapabilities,
        val recommendedPdl: PdlFormat
    )

    private val rules: List<Rule> = listOf(
        // Ricoh SP 4510DN / 4520DN / 4310N / 3510DN / Aficio SP / MP (Verified against OpenPrinting Ricoh-SP_4510DN.xml)
        Rule(
            make = "Ricoh",
            familyName = "Ricoh SP 4510DN / 4520DN Series",
            pattern = Regex("""(ricoh|aficio|lanier|savin|nrg).*(sp\s*45[12]0|sp\s*4500)""", RegexOption.IGNORE_CASE),
            capabilities = PrinterCapabilities(
                supportedPdls = setOf(PdlFormat.PCL5E_MONO, PdlFormat.POSTSCRIPT, PdlFormat.PDF_DIRECT),
                supportsDuplex = true,
                supportsColor = false,
                maxDpi = 1200,
                supportsPjl = true,
                ramMb = 512,
                safePdfBatchPages = 10,
                pclPreset = "lj4d"
            ),
            recommendedPdl = PdlFormat.PCL5E_MONO
        ),
        Rule(
            make = "Ricoh",
            familyName = "Ricoh SP 100 / 111 / 200 / 210 (GDI/DDST)",
            pattern = Regex("""ricoh.*sp\s*(100|111|112|200|201|204|210|211|212|213)""", RegexOption.IGNORE_CASE),
            capabilities = PrinterCapabilities(
                supportedPdls = emptySet(),
                supportsDuplex = false,
                supportsColor = false,
                maxDpi = 600,
                supportsPjl = false,
                requiresGdiDriver = true,
                gdiFamilyHint = "Ricoh DDST (Phase 2: ricoh-sp100 driver)"
            ),
            recommendedPdl = PdlFormat.PCL5E_MONO
        ),
        Rule(
            make = "Ricoh",
            familyName = "Ricoh SP / Aficio MP Laser Series",
            pattern = Regex("""(ricoh|aficio|gestetner|lanier|savin|nrg)""", RegexOption.IGNORE_CASE),
            capabilities = PrinterCapabilities(
                supportedPdls = setOf(PdlFormat.PCL5E_MONO, PdlFormat.POSTSCRIPT, PdlFormat.PDF_DIRECT),
                supportsDuplex = true,
                supportsColor = false,
                maxDpi = 1200,
                supportsPjl = true,
                ramMb = 256,
                safePdfBatchPages = 10,
                pclPreset = "lj4d"
            ),
            recommendedPdl = PdlFormat.PCL5E_MONO
        ),
        // HP GDI ZjStream lasers (very common in Egypt)
        Rule(
            make = "HP",
            familyName = "HP LaserJet 1018 / 1020 / P1005 / P1102 (ZjStream GDI)",
            pattern = Regex("""(hp|hewlett).*(1018|1020|1022|p100[5678]|p110[268]|m1132|m1212)""", RegexOption.IGNORE_CASE),
            capabilities = PrinterCapabilities(
                supportedPdls = emptySet(),
                supportsDuplex = false,
                supportsColor = false,
                maxDpi = 600,
                supportsPjl = false,
                requiresGdiDriver = true,
                gdiFamilyHint = "HP ZjStream (Phase 2: foo2zjs driver)"
            ),
            recommendedPdl = PdlFormat.PCL5E_MONO
        ),
        // HP Color LaserJet (CP1525, M452, M551, M577, 3525, etc.)
        Rule(
            make = "HP",
            familyName = "HP Color LaserJet Series",
            pattern = Regex("""(hp|hewlett).*(color\s*laser|cp\s*15[12]5|cp\s*2025|3525|m45[124]|m55[123]|m57[57])""", RegexOption.IGNORE_CASE),
            capabilities = PrinterCapabilities(
                supportedPdls = setOf(PdlFormat.PCL5C_COLOR, PdlFormat.PCL5E_MONO, PdlFormat.POSTSCRIPT, PdlFormat.PDF_DIRECT, PdlFormat.PWG_RASTER),
                supportsDuplex = true,
                supportsColor = true,
                maxDpi = 600,
                supportsPjl = true,
                pclPreset = "lj4d"
            ),
            recommendedPdl = PdlFormat.PCL5C_COLOR
        ),
        // HP Office Mono LaserJet (P2055dn, M401, M402, 4250, P3015, 408dn, M601...)
        Rule(
            make = "HP",
            familyName = "HP LaserJet Office Series",
            pattern = Regex("""(hp|hewlett).*laser""", RegexOption.IGNORE_CASE),
            capabilities = PrinterCapabilities(
                supportedPdls = setOf(PdlFormat.PCL5E_MONO, PdlFormat.POSTSCRIPT, PdlFormat.PDF_DIRECT, PdlFormat.PWG_RASTER),
                supportsDuplex = true,
                supportsColor = false,
                maxDpi = 1200,
                supportsPjl = true,
                pclPreset = "lj4d"
            ),
            recommendedPdl = PdlFormat.PCL5E_MONO
        ),
        // HP DeskJet / OfficeJet / Smart Tank (IPP driverless)
        Rule(
            make = "HP",
            familyName = "HP Inkjet / Smart Tank Series",
            pattern = Regex("""(hp|hewlett).*(deskjet|officejet|envy|smart\s*tank|ink\s*tank)""", RegexOption.IGNORE_CASE),
            capabilities = PrinterCapabilities(
                supportedPdls = setOf(PdlFormat.PWG_RASTER, PdlFormat.PCLM, PdlFormat.PDF_DIRECT),
                supportsDuplex = false,
                supportsColor = true,
                maxDpi = 600,
                supportsPjl = false,
                pclPreset = "generic"
            ),
            recommendedPdl = PdlFormat.PWG_RASTER
        ),
        // Kyocera / Triumph-Adler / Utax (Huge in Egypt)
        Rule(
            make = "Kyocera",
            familyName = "Kyocera ECOSYS / FS / TASKalfa Series",
            pattern = Regex("""(kyocera|ecosys|taskalfa|triumph.?adler|utax|fs-\d+)""", RegexOption.IGNORE_CASE),
            capabilities = PrinterCapabilities(
                supportedPdls = setOf(PdlFormat.PCL5E_MONO, PdlFormat.POSTSCRIPT, PdlFormat.PDF_DIRECT, PdlFormat.PWG_RASTER),
                supportsDuplex = true,
                supportsColor = false,
                maxDpi = 1200,
                supportsPjl = true,
                pclPreset = "fs600"
            ),
            recommendedPdl = PdlFormat.PCL5E_MONO
        ),
        // Canon CAPT (LBP2900 / LBP3000 / LBP6000)
        Rule(
            make = "Canon",
            familyName = "Canon LBP 2900 / 3000 / 6000 (CAPT GDI)",
            pattern = Regex("""canon.*lbp\s*(2900|3000|3010|3050|3100|6000|6018|6020|6030)""", RegexOption.IGNORE_CASE),
            capabilities = PrinterCapabilities(
                supportedPdls = emptySet(),
                supportsDuplex = false,
                supportsColor = false,
                maxDpi = 600,
                supportsPjl = false,
                requiresGdiDriver = true,
                gdiFamilyHint = "Canon CAPT (Phase 2: captdriver)"
            ),
            recommendedPdl = PdlFormat.PCL5E_MONO
        ),
        // Canon i-SENSYS / imageRUNNER (LBP214dw, MF, iR)
        Rule(
            make = "Canon",
            familyName = "Canon i-SENSYS / imageRUNNER Series",
            pattern = Regex("""canon.*(i-?sensys|imagerunner|lbp\s*2\d\d|lbp\s*3\d\d|mf\d+|ir\s*\d+)""", RegexOption.IGNORE_CASE),
            capabilities = PrinterCapabilities(
                supportedPdls = setOf(PdlFormat.PCL5E_MONO, PdlFormat.POSTSCRIPT, PdlFormat.PDF_DIRECT, PdlFormat.PWG_RASTER),
                supportsDuplex = true,
                supportsColor = false,
                maxDpi = 1200,
                supportsPjl = true,
                pclPreset = "lj4d"
            ),
            recommendedPdl = PdlFormat.PCL5E_MONO
        ),
        // Konica Minolta bizhub
        Rule(
            make = "Konica Minolta",
            familyName = "Konica Minolta bizhub Series",
            pattern = Regex("""(konica|minolta|bizhub)""", RegexOption.IGNORE_CASE),
            capabilities = PrinterCapabilities(
                supportedPdls = setOf(PdlFormat.PCL5E_MONO, PdlFormat.POSTSCRIPT, PdlFormat.PDF_DIRECT, PdlFormat.PWG_RASTER),
                supportsDuplex = true,
                supportsColor = false,
                maxDpi = 1200,
                supportsPjl = true,
                pclPreset = "lj4d"
            ),
            recommendedPdl = PdlFormat.PCL5E_MONO
        ),
        // Xerox WorkCentre / Phaser / VersaLink
        Rule(
            make = "Xerox",
            familyName = "Xerox WorkCentre / Phaser Series",
            pattern = Regex("""xerox""", RegexOption.IGNORE_CASE),
            capabilities = PrinterCapabilities(
                supportedPdls = setOf(PdlFormat.PCL5E_MONO, PdlFormat.POSTSCRIPT, PdlFormat.PDF_DIRECT, PdlFormat.PWG_RASTER),
                supportsDuplex = true,
                supportsColor = false,
                maxDpi = 1200,
                supportsPjl = true,
                pclPreset = "lj4d"
            ),
            recommendedPdl = PdlFormat.PCL5E_MONO
        ),
        // OKI B431 / B432 / MB492
        Rule(
            make = "OKI",
            familyName = "OKI B431 / B432 / MB Series",
            pattern = Regex("""oki.*(b4\d\d|mb4\d\d|es4\d\d|c\d\d\d)""", RegexOption.IGNORE_CASE),
            capabilities = PrinterCapabilities(
                supportedPdls = setOf(PdlFormat.PCL5E_MONO, PdlFormat.POSTSCRIPT, PdlFormat.PDF_DIRECT),
                supportsDuplex = true,
                supportsColor = false,
                maxDpi = 1200,
                supportsPjl = true,
                pclPreset = "lj4d"
            ),
            recommendedPdl = PdlFormat.PCL5E_MONO
        ),
        // Brother HL / MFC / DCP
        Rule(
            make = "Brother",
            familyName = "Brother HL / MFC / DCP Series",
            pattern = Regex("""brother""", RegexOption.IGNORE_CASE),
            capabilities = PrinterCapabilities(
                supportedPdls = setOf(PdlFormat.PCL5E_MONO, PdlFormat.POSTSCRIPT, PdlFormat.PWG_RASTER),
                supportsDuplex = true,
                supportsColor = false,
                maxDpi = 1200,
                supportsPjl = true,
                pclPreset = "lj4d"
            ),
            recommendedPdl = PdlFormat.PCL5E_MONO
        ),
        // Samsung SPL legacy vs PCL/PS models
        Rule(
            make = "Samsung",
            familyName = "Samsung ML / SCX Series (SPL)",
            pattern = Regex("""samsung.*(ml-?16\d\d|ml-?18\d\d|ml-?21\d\d|scx-?3\d\d\d|scx-?4[123]\d\d)""", RegexOption.IGNORE_CASE),
            capabilities = PrinterCapabilities(
                supportedPdls = emptySet(),
                supportsDuplex = false,
                supportsColor = false,
                maxDpi = 600,
                supportsPjl = false,
                requiresGdiDriver = true,
                gdiFamilyHint = "Samsung SPL (Phase 2: SpliX driver)"
            ),
            recommendedPdl = PdlFormat.PCL5E_MONO
        ),
        // Epson EcoTank / WorkForce
        Rule(
            make = "Epson",
            familyName = "Epson EcoTank / WorkForce Series",
            pattern = Regex("""epson""", RegexOption.IGNORE_CASE),
            capabilities = PrinterCapabilities(
                supportedPdls = setOf(PdlFormat.PWG_RASTER, PdlFormat.PCLM, PdlFormat.PDF_DIRECT),
                supportsDuplex = false,
                supportsColor = true,
                maxDpi = 600,
                supportsPjl = false,
                pclPreset = "generic"
            ),
            recommendedPdl = PdlFormat.PWG_RASTER
        )
    )

    fun match(identifierText: String): MatchedProfile? {
        if (identifierText.isBlank()) return null
        val matched = rules.firstOrNull { it.pattern.containsMatchIn(identifierText) } ?: return null
        val looksColor = Regex("""(color|colour|c\d{3,4}|ci\b|cidn|cp\d{4}|bizhub\s*c)""", RegexOption.IGNORE_CASE)
            .containsMatchIn(identifierText)
        val looksDuplex = Regex("""(dn\b|dw\b|duplex|mfp|bizhub|taskalfa)""", RegexOption.IGNORE_CASE)
            .containsMatchIn(identifierText)

        val adjustedCaps = matched.capabilities.copy(
            supportsColor = matched.capabilities.supportsColor || looksColor,
            supportsDuplex = matched.capabilities.supportsDuplex || looksDuplex,
            supportedPdls = if (looksColor && PdlFormat.PCL5E_MONO in matched.capabilities.supportedPdls) {
                matched.capabilities.supportedPdls + PdlFormat.PCL5C_COLOR
            } else {
                matched.capabilities.supportedPdls
            }
        )
        return MatchedProfile(
            make = matched.make,
            familyName = matched.familyName,
            capabilities = adjustedCaps,
            recommendedPdl = matched.recommendedPdl
        )
    }

    /**
     * Merges capability hints parsed from IEEE 1284 CMD / SNMP / IPP with our curated profile.
     */
    fun mergeCapabilities(
        base: PrinterCapabilities,
        cmdTokens: Set<String>,
        ippFormats: Set<String> = emptySet(),
        ippDuplex: Boolean? = null,
        ippColor: Boolean? = null
    ): PrinterCapabilities {
        val pdls = base.supportedPdls.toMutableSet()
        val upperCmds = cmdTokens.map { it.uppercase() }
        if (upperCmds.any { it.contains("PCL") }) pdls += PdlFormat.PCL5E_MONO
        if (upperCmds.any { it.contains("POSTSCRIPT") || it == "PS" || it == "PS3" }) pdls += PdlFormat.POSTSCRIPT
        if (upperCmds.any { it.contains("PDF") }) pdls += PdlFormat.PDF_DIRECT

        val lowerIpp = ippFormats.map { it.lowercase() }
        if (lowerIpp.any { it == "image/pwg-raster" }) pdls += PdlFormat.PWG_RASTER
        if (lowerIpp.any { it == "application/pclm" }) pdls += PdlFormat.PCLM
        if (lowerIpp.any { it == "application/pdf" }) pdls += PdlFormat.PDF_DIRECT
        if (lowerIpp.any { it == "application/postscript" }) pdls += PdlFormat.POSTSCRIPT
        if (lowerIpp.any { it.contains("pcl") && !it.contains("pclm") }) pdls += PdlFormat.PCL5E_MONO

        return base.copy(
            supportedPdls = if (pdls.isEmpty() && !base.requiresGdiDriver) setOf(PdlFormat.PCL5E_MONO) else pdls,
            supportsDuplex = ippDuplex ?: base.supportsDuplex,
            supportsColor = ippColor ?: base.supportsColor,
            requiresGdiDriver = if (pdls.isNotEmpty()) false else base.requiresGdiDriver
        )
    }
}
