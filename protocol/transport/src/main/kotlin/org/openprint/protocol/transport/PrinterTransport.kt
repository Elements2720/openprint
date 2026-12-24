package org.openprint.protocol.transport

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Minimal byte-pipe abstraction shared across Raw TCP 9100, LPR 515, and Android USB OTG.
 */
interface PrinterTransport : Closeable {
    fun outputStream(): OutputStream
    fun inputStream(): InputStream?
    fun flushAndFinish()
}

/**
 * Counts bytes written and invokes [onProgress] periodically without per-byte overhead.
 */
class CountingOutputStream(
    out: OutputStream,
    private val reportEveryBytes: Long = 16_384L,
    private val onProgress: (Long) -> Unit
) : FilterOutputStream(out) {

    var totalBytesWritten: Long = 0L
        private set
    private var lastReported: Long = 0L

    override fun write(b: Int) {
        out.write(b)
        totalBytesWritten++
        maybeReport()
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        out.write(b, off, len)
        totalBytesWritten += len
        maybeReport()
    }

    override fun flush() {
        out.flush()
        if (totalBytesWritten != lastReported) {
            lastReported = totalBytesWritten
            onProgress(totalBytesWritten)
        }
    }

    private fun maybeReport() {
        if (totalBytesWritten - lastReported >= reportEveryBytes) {
            lastReported = totalBytesWritten
            onProgress(totalBytesWritten)
        }
    }
}

/**
 * Standard HP JetDirect / Raw AppSocket transport (TCP port 9100 by default).
 * Supported by Ricoh SP 4510DN and virtually every office laser printer on LAN.
 */
class RawSocketTransport(
    private val host: String,
    private val port: Int = 9100,
    private val connectTimeoutMs: Int = 5_000,
    private val readTimeoutMs: Int = 3_000
) : PrinterTransport {

    private val socket = Socket()
    private lateinit var bufferedOut: BufferedOutputStream
    private lateinit var bufferedIn: BufferedInputStream

    fun connect(): RawSocketTransport {
        socket.tcpNoDelay = true
        socket.soTimeout = readTimeoutMs
        socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
        bufferedOut = BufferedOutputStream(socket.getOutputStream(), 32 * 1024)
        bufferedIn = BufferedInputStream(socket.getInputStream())
        return this
    }

    override fun outputStream(): OutputStream = bufferedOut

    override fun inputStream(): InputStream = bufferedIn

    override fun flushAndFinish() {
        bufferedOut.flush()
        runCatching { socket.shutdownOutput() }
    }

    /**
     * Reads any available status/PJL response bytes until timeout or EOF.
     */
    fun readResponseBestEffort(maxBytes: Int = 16_384, timeoutMs: Int = 1_500): String {
        val oldTimeout = socket.soTimeout
        socket.soTimeout = timeoutMs
        val buffer = ByteArray(1024)
        val result = StringBuilder()
        var total = 0
        try {
            while (total < maxBytes) {
                val read = bufferedIn.read(buffer)
                if (read <= 0) break
                result.append(String(buffer, 0, read, Charsets.US_ASCII))
                total += read
                // Stop early once we see form-feed (end of PJL response)
                if (result.contains('\u000C')) break
            }
        } catch (_: IOException) {
            // Expected on read timeout from silent/write-only printers
        } finally {
            runCatching { socket.soTimeout = oldTimeout }
        }
        return result.toString()
    }

    override fun close() {
        runCatching { bufferedOut.close() }
        runCatching { bufferedIn.close() }
        runCatching { socket.close() }
    }
}

/**
 * RFC 1179 Line Printer Daemon (LPR/LPD) transport on TCP port 515.
 * Useful fallback for older print servers and routers with USB LPR sharing.
 */
object LprClient {

    suspend fun sendJob(
        host: String,
        port: Int = 515,
        queue: String = "lp",
        jobName: String = "OpenPrint",
        dataFileBytes: ByteArray,
        connectTimeoutMs: Int = 5_000,
        onProgress: (Long) -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        val safeQueue = queue.ifBlank { "lp" }
        val safeHost = "openprint"
        val jobNumber = (System.currentTimeMillis() % 999).toString().padStart(3, '0')
        val controlName = "cfA$jobNumber$safeHost"
        val dataName = "dfA$jobNumber$safeHost"
        val safeJob = jobName.replace("\n", " ").replace("\r", " ").take(48)

        val controlFile = buildString {
            append("H").append(safeHost).append("\n")
            append("P").append("openprint").append("\n")
            append("J").append(safeJob).append("\n")
            append("l").append(dataName).append("\n")
            append("U").append(dataName).append("\n")
            append("N").append(safeJob).append("\n")
        }.toByteArray(Charsets.US_ASCII)

        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
            socket.soTimeout = 10_000
            val out = BufferedOutputStream(socket.getOutputStream(), 32 * 1024)
            val inp = socket.getInputStream()

            fun expectAck(step: String) {
                val b = inp.read()
                if (b != 0) throw IOException("LPR rejected step '$step' (code=$b)")
            }

            // 1. Receive a printer job: 0x02 <queue>\n
            out.write(0x02)
            out.write("$safeQueue\n".toByteArray(Charsets.US_ASCII))
            out.flush()
            expectAck("receive-job")

            // 2. Send control file: 0x02 <size> <name>\n <bytes> 0x00
            out.write(0x02)
            out.write("${controlFile.size} $controlName\n".toByteArray(Charsets.US_ASCII))
            out.flush()
            expectAck("control-header")

            out.write(controlFile)
            out.write(0x00)
            out.flush()
            expectAck("control-body")

            // 3. Send data file: 0x03 <size> <name>\n <bytes> 0x00
            out.write(0x03)
            out.write("${dataFileBytes.size} $dataName\n".toByteArray(Charsets.US_ASCII))
            out.flush()
            expectAck("data-header")

            val counting = CountingOutputStream(out, onProgress = onProgress)
            counting.write(dataFileBytes)
            counting.flush()
            out.write(0x00)
            out.flush()
            expectAck("data-body")
        }
    }
}
