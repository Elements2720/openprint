package org.openprint.core.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PrinterProfileMatcherTest {

    @Test
    fun `matches Ricoh SP 4510DN with PCL5e PostScript PDF and hardware duplex`() {
        val match = PrinterProfileMatcher.match("MFG:RICOH;MDL:SP 4510DN;CMD:POSTSCRIPT,PDF;")
        assertNotNull(match)
        assertEquals("Ricoh", match!!.make)
        assertEquals(PdlFormat.PCL5E_MONO, match.recommendedPdl)
        assertTrue(match.capabilities.supportsDuplex)
        assertFalse(match.capabilities.supportsColor)
        assertTrue(match.capabilities.supportsPjl)
        assertTrue(PdlFormat.PCL5E_MONO in match.capabilities.supportedPdls)
        assertTrue(PdlFormat.POSTSCRIPT in match.capabilities.supportedPdls)
        assertTrue(PdlFormat.PDF_DIRECT in match.capabilities.supportedPdls)
        assertEquals(10, match.capabilities.safePdfBatchPages)
    }

    @Test
    fun `matches popular Egypt imported office lasers`() {
        val kyocera = PrinterProfileMatcher.match("KYOCERA ECOSYS P2040dn")
        assertNotNull(kyocera)
        assertEquals("Kyocera", kyocera!!.make)
        assertEquals("fs600", kyocera.capabilities.pclPreset)
        assertTrue(kyocera.capabilities.supportsDuplex)

        val hpColor = PrinterProfileMatcher.match("HP Color LaserJet CP1525n")
        assertNotNull(hpColor)
        assertTrue(hpColor!!.capabilities.supportsColor)
        assertEquals(PdlFormat.PCL5C_COLOR, hpColor.recommendedPdl)

        val konica = PrinterProfileMatcher.match("KONICA MINOLTA bizhub C3110")
        assertNotNull(konica)
        assertTrue(konica!!.capabilities.supportsColor)
        assertTrue(konica.capabilities.supportsDuplex)
    }

    @Test
    fun `flags legacy GDI printers honestly for Phase 2 native drivers`() {
        val hp1020 = PrinterProfileMatcher.match("Hewlett-Packard HP LaserJet 1020")
        assertNotNull(hp1020)
        assertTrue(hp1020!!.capabilities.requiresGdiDriver)
        assertTrue(hp1020.capabilities.gdiFamilyHint!!.contains("foo2zjs"))

        val canon2900 = PrinterProfileMatcher.match("Canon LBP2900")
        assertNotNull(canon2900)
        assertTrue(canon2900!!.capabilities.requiresGdiDriver)
        assertTrue(canon2900.capabilities.gdiFamilyHint!!.contains("captdriver"))

        val samsung2160 = PrinterProfileMatcher.match("Samsung ML-2160 Series")
        assertNotNull(samsung2160)
        assertTrue(samsung2160!!.capabilities.requiresGdiDriver)
        assertTrue(samsung2160.capabilities.gdiFamilyHint!!.contains("SpliX"))
    }

    @Test
    fun `resolveEffectivePdl prefers PCL5e on Ricoh Raw 9100 and respects user override`() {
        val ricoh = SavedPrinter(
            id = "ricoh_1",
            displayName = "RICOH SP 4510DN",
            host = "192.168.1.50",
            port = 9100,
            connectionType = ConnectionType.NETWORK_RAW_9100,
            preferredPdl = PdlFormat.AUTO,
            capabilities = PrinterProfileMatcher.match("RICOH SP 4510DN")!!.capabilities
        )
        assertEquals(PdlFormat.PCL5E_MONO, ricoh.resolveEffectivePdl(PrintSettings()))
        assertEquals(
            PdlFormat.POSTSCRIPT,
            ricoh.resolveEffectivePdl(PrintSettings(overridePdl = PdlFormat.POSTSCRIPT))
        )
    }
}
