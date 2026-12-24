package org.openprint.testing.fakeprinter

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openprint.core.model.DuplexMode
import org.openprint.core.model.PaperSize
import org.openprint.core.model.PdlFormat
import org.openprint.core.model.PrintSettings
import org.openprint.core.model.TraySource
import org.openprint.discovery.network.NetworkPrinterDiscovery
import org.openprint.protocol.pjl.PclEscapeInjectorOutputStream
import org.openprint.protocol.pjl.PjlProtocol
import org.openprint.protocol.transport.CountingOutputStream
import org.openprint.protocol.transport.LprClient
import org.openprint.protocol.transport.RawSocketTransport

class EndToEndProtocolTest {

    @Test
    fun `probes simulated Ricoh SP 4510DN over live loopback socket and detects capabilities`() = runBlocking {
        FakeRicohPrinterServer("RICOH SP 4510DN").start().use { server ->
            val pjl = NetworkPrinterDiscovery.probePjl("127.0.0.1", server.port)
            assertNotNull(pjl)
            assertEquals("RICOH SP 4510DN", pjl!!.idString)
            assertEquals(10001, pjl.statusCode)
            assertEquals("Ready", pjl.statusDisplay)
            assertEquals(true, pjl.supportsDuplex)
            assertTrue("PCL" in pjl.languages)
            assertTrue("POSTSCRIPT" in pjl.languages)
            assertTrue("PDF" in pjl.languages)

            val saved = NetworkPrinterDiscovery.probeHost("127.0.0.1", explicitPort = server.port)
            assertNotNull(saved)
            assertEquals("RICOH SP 4510DN", saved!!.displayName)
            assertEquals("Ricoh", saved.make)
            assertTrue(saved.capabilities.supportsDuplex)
            assertEquals(PdlFormat.PCL5E_MONO, saved.resolveEffectivePdl(PrintSettings()))
        }
    }

    @Test
    fun `streams PJL plus PCL5e duplex job over live RawSocketTransport to simulated Ricoh`() {
        FakeRicohPrinterServer("RICOH SP 4510DN").start().use { server ->
            val settings = PrintSettings(duplexMode = DuplexMode.LONG_EDGE, paperSize = PaperSize.A4, copies = 2)
            var reportedBytes = 0L

            RawSocketTransport("127.0.0.1", server.port).connect().use { transport ->
                val counting = CountingOutputStream(transport.outputStream(), reportEveryBytes = 16) {
                    reportedBytes = it
                }
                counting.write(PjlProtocol.buildJobHeader("BigBook.pdf", PdlFormat.PCL5E_MONO, settings))
                val pclStream = PclEscapeInjectorOutputStream(counting, DuplexMode.LONG_EDGE, PaperSize.A4, TraySource.AUTO)
                pclStream.write("\u001BE\u001B*t300R...RASTER_PAGE_1...\u000C...RASTER_PAGE_2...\u001BE".toByteArray(Charsets.ISO_8859_1))
                pclStream.flush()
                counting.write(PjlProtocol.buildJobFooter("BigBook.pdf"))
                counting.flush()
                transport.flushAndFinish()
            }

            // Wait briefly for server reader thread to record payload
            val deadline = System.currentTimeMillis() + 2_000
            while (server.capturedPayloads.isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(25)
            }

            assertEquals(1, server.capturedPayloads.size)
            val wireText = String(server.capturedPayloads.first(), Charsets.ISO_8859_1)
            assertTrue(wireText.contains("@PJL JOB NAME=\"BigBook.pdf\""))
            assertTrue(wireText.contains("@PJL SET DUPLEX=ON"))
            assertTrue(wireText.contains("@PJL ENTER LANGUAGE=PCL"))
            assertTrue(wireText.contains("\u001BE\u001B&l26A\u001B&l1S\u001B*t300R"))
            assertTrue(wireText.contains("@PJL EOJ NAME=\"BigBook.pdf\""))
            assertTrue(reportedBytes > 100)
        }
    }

    @Test
    fun `submits print job over live RFC 1179 LPR loopback server`() = runBlocking {
        FakeLprServer().start().use { lprServer ->
            val samplePayload = "%PDF-1.4\n% Fake Vector PDF Payload\n%%EOF\n".toByteArray()
            LprClient.sendJob(
                host = "127.0.0.1",
                port = lprServer.port,
                queue = "lp",
                jobName = "Invoice.pdf",
                dataFileBytes = samplePayload
            )

            val deadline = System.currentTimeMillis() + 2_000
            while (lprServer.capturedDataFiles.isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(25)
            }

            assertEquals(1, lprServer.capturedControlFiles.size)
            assertTrue(lprServer.capturedControlFiles.first().contains("JInvoice.pdf"))
            assertEquals(1, lprServer.capturedDataFiles.size)
            assertArrayEquals(samplePayload, lprServer.capturedDataFiles.first())
        }
    }
}
