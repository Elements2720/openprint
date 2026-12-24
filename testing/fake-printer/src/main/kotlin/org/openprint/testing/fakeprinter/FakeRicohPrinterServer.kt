package org.openprint.testing.fakeprinter

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * In-process TCP loopback printer simulator modeling a Ricoh SP 4510DN on Raw Port 9100 (+ PJL).
 * Responds realistically to @PJL INFO ID / STATUS / VARIABLES and captures every print payload
 * byte-for-byte for automated end-to-end verification.
 */
class FakeRicohPrinterServer(
    private val modelId: String = "RICOH SP 4510DN"
) : Closeable {

    private val serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val running = AtomicBoolean(true)
    private val executor = Executors.newCachedThreadPool()
    val capturedPayloads: MutableList<ByteArray> = CopyOnWriteArrayList()

    val port: Int get() = serverSocket.localPort

    fun start(): FakeRicohPrinterServer {
        executor.submit {
            while (running.get() && !serverSocket.isClosed) {
                val client = runCatching { serverSocket.accept() }.getOrNull() ?: break
                executor.submit { handleClient(client) }
            }
        }
        return this
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 1_500
            val inp = s.getInputStream()
            val out = s.getOutputStream()
            val captured = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var handledQuery = false

            try {
                while (true) {
                    val read = inp.read(buf)
                    if (read <= 0) break
                    captured.write(buf, 0, read)
                    val textSoFar = captured.toString(Charsets.ISO_8859_1)

                    if (textSoFar.contains("@PJL INFO ID") && !handledQuery) {
                        val reply = "@PJL INFO ID\r\n\"$modelId\"\r\n\u000C" +
                            if (textSoFar.contains("@PJL INFO STATUS")) {
                                "@PJL INFO STATUS\r\nCODE=10001\r\nDISPLAY=\"Ready\"\r\nONLINE=TRUE\r\n\u000C"
                            } else ""
                        out.write(reply.toByteArray(Charsets.US_ASCII))
                        out.flush()
                        handledQuery = true
                        captured.reset()
                    } else if (textSoFar.contains("@PJL INFO VARIABLES")) {
                        val reply = buildString {
                            append("@PJL INFO VARIABLES\r\n")
                            append("DUPLEX=OFF [2 ENUMERATED]\r\n")
                            append("\tOFF\r\n")
                            append("\tON\r\n")
                            append("PERSONALITY=AUTO [4 ENUMERATED]\r\n")
                            append("\tPCL\r\n")
                            append("\tPOSTSCRIPT\r\n")
                            append("\tPDF\r\n")
                            append("\u000C")
                        }
                        out.write(reply.toByteArray(Charsets.US_ASCII))
                        out.flush()
                        captured.reset()
                    }
                }
            } catch (_: Exception) {
                // Socket timeout or EOF ends the session cleanly
            }

            val bytes = captured.toByteArray()
            if (bytes.isNotEmpty() && !handledQuery) {
                capturedPayloads += bytes
            }
        }
    }

    override fun close() {
        running.set(false)
        runCatching { serverSocket.close() }
        executor.shutdownNow()
    }
}

/**
 * In-process RFC 1179 LPR loopback server for verifying LprClient ACKs and byte delivery.
 */
class FakeLprServer : Closeable {
    private val serverSocket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    private val running = AtomicBoolean(true)
    private val executor = Executors.newCachedThreadPool()
    val capturedDataFiles: MutableList<ByteArray> = CopyOnWriteArrayList()
    val capturedControlFiles: MutableList<String> = CopyOnWriteArrayList()

    val port: Int get() = serverSocket.localPort

    fun start(): FakeLprServer {
        executor.submit {
            while (running.get() && !serverSocket.isClosed) {
                val client = runCatching { serverSocket.accept() }.getOrNull() ?: break
                executor.submit { handleLprClient(client) }
            }
        }
        return this
    }

    private fun handleLprClient(socket: Socket) {
        socket.use { s ->
            val inp = s.getInputStream()
            val out = s.getOutputStream()

            fun readLine(): String? {
                val baos = ByteArrayOutputStream()
                while (true) {
                    val b = inp.read()
                    if (b < 0) return null
                    if (b == '\n'.code) break
                    baos.write(b)
                }
                return baos.toString(Charsets.US_ASCII)
            }

            fun readExact(len: Int): ByteArray {
                val data = ByteArray(len)
                var pos = 0
                while (pos < len) {
                    val r = inp.read(data, pos, len - pos)
                    if (r < 0) break
                    pos += r
                }
                return data
            }

            val cmd = inp.read()
            if (cmd != 0x02) return
            readLine() // queue
            out.write(0x00); out.flush()

            while (true) {
                val sub = inp.read()
                if (sub < 0) break
                val meta = readLine() ?: break
                val size = meta.substringBefore(' ').toIntOrNull() ?: break
                out.write(0x00); out.flush()

                val payload = readExact(size)
                val trailer = inp.read()
                if (trailer == 0x00) {
                    out.write(0x00); out.flush()
                    if (sub == 0x02) capturedControlFiles += String(payload, Charsets.US_ASCII)
                    if (sub == 0x03) capturedDataFiles += payload
                }
            }
        }
    }

    override fun close() {
        running.set(false)
        runCatching { serverSocket.close() }
        executor.shutdownNow()
    }
}
