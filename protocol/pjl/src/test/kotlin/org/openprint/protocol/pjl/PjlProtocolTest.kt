package org.openprint.protocol.pjl

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openprint.core.model.DuplexMode
import org.openprint.core.model.PaperSize
import org.openprint.core.model.PdlFormat
import org.openprint.core.model.PrintQuality
import org.openprint.core.model.PrintSettings
import org.openprint.core.model.TraySource
import java.io.ByteArrayOutputStream

class PjlProtocolTest {

    @Test
    fun `parses Ricoh SP 4510DN IEEE 1284 Device ID`() {
        val parsed = Ieee1284Parser.parse("MFG:RICOH;MDL:SP 4510DN;CMD:POSTSCRIPT,PDF,PCL5E,PCL6;")
        assertEquals("RICOH", parsed.manufacturer)
        assertEquals("SP 4510DN", parsed.model)
        assertEquals("RICOH SP 4510DN", parsed.displayName)
        assertTrue(setOf("POSTSCRIPT", "PDF", "PCL5E", "PCL6").all { it in parsed.commandSets })
    }

    @Test
    fun `builds standards-compliant PJL header for Ricoh duplex PCL job`() {
        val header = String(
            PjlProtocol.buildJobHeader(
                jobName = "Lecture Notes.pdf",
                pdl = PdlFormat.PCL5E_MONO,
                settings = PrintSettings(
                    copies = 2,
                    duplexMode = DuplexMode.LONG_EDGE,
                    quality = PrintQuality.HIGH_600,
                    tonerSave = true,
                    paperSize = PaperSize.A4
                )
            ),
            Charsets.US_ASCII
        )
        assertTrue(header.startsWith("\u001B%-12345X@PJL\r\n"))
        assertTrue(header.contains("@PJL SET RESOLUTION=600\r\n"))
        assertTrue(header.contains("@PJL SET ECONOMODE=ON\r\n"))
        assertTrue(header.contains("@PJL SET DUPLEX=ON\r\n"))
        assertTrue(header.contains("@PJL SET BINDING=LONGEDGE\r\n"))
        assertTrue(header.contains("@PJL SET QTY=2\r\n"))
        assertTrue(header.contains("@PJL SET PAPER=A4\r\n"))
        assertTrue(header.endsWith("@PJL ENTER LANGUAGE=PCL\r\n"))
    }

    @Test
    fun `PclEscapeInjectorOutputStream injects duplex and A4 escapes right after ESC E`() {
        val out = ByteArrayOutputStream()
        val injector = PclEscapeInjectorOutputStream(
            out = out,
            duplexMode = DuplexMode.LONG_EDGE,
            paperSize = PaperSize.A4,
            traySource = TraySource.AUTO
        )
        // Simulate MuPDF PCL5e header starting with <ESC>E followed by raster payload
        val fakePcl = "\u001BE\u001B*t300R\u001B*r1A\u0000\u00FF\u001B*rB".toByteArray(Charsets.ISO_8859_1)
        injector.write(fakePcl)
        injector.flush()

        val result = String(out.toByteArray(), Charsets.ISO_8859_1)
        assertTrue(result.startsWith("\u001BE\u001B&l26A\u001B&l1S\u001B*t300R"))
    }
}
