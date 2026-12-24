package org.openprint.android.usb

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import org.openprint.core.model.ConnectionType
import org.openprint.core.model.PdlFormat
import org.openprint.core.model.PrinterCapabilities
import org.openprint.core.model.PrinterProfileMatcher
import org.openprint.core.model.SavedPrinter
import org.openprint.protocol.pjl.Ieee1284Parser
import org.openprint.protocol.transport.PrinterTransport
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Android USB Host (OTG) printer discovery and USB Printer Class (Class 7) bulk transport.
 * Reads IEEE 1284 Device ID directly from the printer to auto-detect Ricoh, HP, Kyocera, Canon, etc.
 */
object UsbPrinterManager {

    const val ACTION_USB_PERMISSION = "org.openprint.android.USB_PERMISSION"
    private const val USB_CLASS_PRINTER = 7
    private const val USB_SUBCLASS_PRINTER = 1
    private const val USB_REQ_GET_DEVICE_ID = 0x00
    private const val USB_REQ_SOFT_RESET = 0x02

    data class UsbPrinterHandle(
        val device: UsbDevice,
        val printerInterface: UsbInterface,
        val bulkOut: UsbEndpoint,
        val bulkIn: UsbEndpoint?,
        val hasPermission: Boolean,
        val savedPrinter: SavedPrinter
    )

    fun findConnectedPrinters(context: Context): List<UsbPrinterHandle> {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return emptyList()
        val handles = mutableListOf<UsbPrinterHandle>()

        for (device in usbManager.deviceList.values) {
            val iface = findPrinterInterface(device) ?: continue
            val (bulkOut, bulkIn) = findBulkEndpoints(iface)
            if (bulkOut == null) continue

            val hasPerm = usbManager.hasPermission(device)
            val deviceIdStr = if (hasPerm) readIeee1284DeviceId(usbManager, device, iface) else null
            val parsedId = deviceIdStr?.let { Ieee1284Parser.parse(it) }

            val fallbackName = listOfNotNull(device.manufacturerName, device.productName)
                .joinToString(" ")
                .ifBlank { "USB Printer (${device.vendorId.toString(16)}:${device.productId.toString(16)})" }
            val displayName = parsedId?.displayName?.takeIf { it.isNotBlank() } ?: fallbackName

            val matched = PrinterProfileMatcher.match("$displayName ${deviceIdStr.orEmpty()}")
            val baseCaps = matched?.capabilities ?: PrinterCapabilities(
                supportedPdls = setOf(PdlFormat.PCL5E_MONO),
                supportsPjl = true
            )
            val mergedCaps = PrinterProfileMatcher.mergeCapabilities(
                base = baseCaps,
                cmdTokens = parsedId?.commandSets.orEmpty()
            )

            val saved = SavedPrinter(
                id = "usb_${device.vendorId}_${device.productId}_${device.deviceId}",
                displayName = displayName,
                make = matched?.make ?: parsedId?.manufacturer ?: device.manufacturerName.orEmpty(),
                model = parsedId?.model ?: device.productName ?: displayName,
                usbVendorId = device.vendorId,
                usbProductId = device.productId,
                usbSerial = if (hasPerm) runCatching { device.serialNumber }.getOrNull() else null,
                connectionType = ConnectionType.USB_OTG,
                preferredPdl = matched?.recommendedPdl ?: PdlFormat.PCL5E_MONO,
                capabilities = mergedCaps,
                deviceIdRaw = deviceIdStr,
                discoverySource = "usb_otg",
                lastSeenEpochMs = System.currentTimeMillis()
            )

            handles += UsbPrinterHandle(
                device = device,
                printerInterface = iface,
                bulkOut = bulkOut,
                bulkIn = bulkIn,
                hasPermission = hasPerm,
                savedPrinter = saved
            )
        }
        return handles
    }

    fun requestPermission(context: Context, device: UsbDevice) {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val intent = PendingIntent.getBroadcast(
            context,
            device.deviceId,
            Intent(ACTION_USB_PERMISSION).setPackage(context.packageName),
            flags
        )
        usbManager.requestPermission(device, intent)
    }

    fun openTransport(context: Context, printer: SavedPrinter): UsbBulkPrinterTransport {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
            ?: throw IOException("USB service unavailable on this device")

        val handle = findConnectedPrinters(context).firstOrNull {
            it.savedPrinter.usbVendorId == printer.usbVendorId &&
                it.savedPrinter.usbProductId == printer.usbProductId
        } ?: throw IOException("USB printer is not connected. Reconnect the OTG cable and try again.")

        if (!usbManager.hasPermission(handle.device)) {
            requestPermission(context, handle.device)
            throw IOException("USB permission required. Accept the Android USB prompt and tap Print again.")
        }

        val connection = usbManager.openDevice(handle.device)
            ?: throw IOException("Could not open USB connection to ${printer.displayName}")

        if (!connection.claimInterface(handle.printerInterface, true)) {
            connection.close()
            throw IOException("Could not claim USB printer interface")
        }

        return UsbBulkPrinterTransport(
            connection = connection,
            printerInterface = handle.printerInterface,
            bulkOut = handle.bulkOut,
            bulkIn = handle.bulkIn
        )
    }

    private fun findPrinterInterface(device: UsbDevice): UsbInterface? {
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.interfaceClass == USB_CLASS_PRINTER && iface.interfaceSubclass == USB_SUBCLASS_PRINTER) {
                return iface
            }
        }
        return null
    }

    private fun findBulkEndpoints(iface: UsbInterface): Pair<UsbEndpoint?, UsbEndpoint?> {
        var outEp: UsbEndpoint? = null
        var inEp: UsbEndpoint? = null
        for (i in 0 until iface.endpointCount) {
            val ep = iface.getEndpoint(i)
            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                if (ep.direction == UsbConstants.USB_DIR_OUT && outEp == null) outEp = ep
                if (ep.direction == UsbConstants.USB_DIR_IN && inEp == null) inEp = ep
            }
        }
        return outEp to inEp
    }

    private fun readIeee1284DeviceId(
        usbManager: UsbManager,
        device: UsbDevice,
        iface: UsbInterface
    ): String? {
        val conn = usbManager.openDevice(device) ?: return null
        return try {
            if (!conn.claimInterface(iface, true)) return null
            val buffer = ByteArray(1024)
            val wIndex = (iface.id shl 8) or iface.alternateSetting
            // bmRequestType = 0xA1 (Device-to-Host | Class | Interface)
            val len = conn.controlTransfer(0xA1, USB_REQ_GET_DEVICE_ID, 0, wIndex, buffer, buffer.size, 1_500)
            if (len > 2) {
                val reportedLen = ((buffer[0].toInt() and 0xFF) shl 8) or (buffer[1].toInt() and 0xFF)
                val usableLen = minOf(len - 2, maxOf(0, reportedLen - 2))
                String(buffer, 2, usableLen, Charsets.US_ASCII).trim('\u0000', ' ')
            } else null
        } catch (_: Exception) {
            null
        } finally {
            runCatching { conn.releaseInterface(iface) }
            runCatching { conn.close() }
        }
    }
}

/**
 * Streams bytes directly over USB Bulk OUT in bounded chunks (16KB) with soft-reset support.
 */
class UsbBulkPrinterTransport(
    private val connection: UsbDeviceConnection,
    private val printerInterface: UsbInterface,
    private val bulkOut: UsbEndpoint,
    private val bulkIn: UsbEndpoint?,
    private val transferTimeoutMs: Int = 15_000
) : PrinterTransport {

    private val outStream = object : OutputStream() {
        private val chunkSize = 16 * 1024
        private val single = ByteArray(1)

        override fun write(b: Int) {
            single[0] = b.toByte()
            write(single, 0, 1)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            var offset = off
            var remaining = len
            while (remaining > 0) {
                val toSend = minOf(remaining, chunkSize)
                val slice = if (offset == 0 && toSend == b.size) b else b.copyOfRange(offset, offset + toSend)
                val sent = connection.bulkTransfer(bulkOut, slice, toSend, transferTimeoutMs)
                if (sent < 0) {
                    throw IOException("USB bulkTransfer failed (code=$sent) — check cable or printer paper/cover")
                }
                if (sent == 0) {
                    throw IOException("USB printer stopped accepting data (0 bytes transferred)")
                }
                offset += sent
                remaining -= sent
            }
        }
    }

    override fun outputStream(): OutputStream = outStream

    override fun inputStream(): InputStream? = null

    fun softReset() {
        runCatching {
            // bmRequestType = 0x21 (Host-to-Device | Class | Interface), bRequest = 0x02 (SOFT_RESET)
            connection.controlTransfer(0x21, 0x02, 0, printerInterface.id, null, 0, 1_500)
        }
    }

    override fun flushAndFinish() {
        outStream.flush()
    }

    override fun close() {
        runCatching { connection.releaseInterface(printerInterface) }
        runCatching { connection.close() }
    }
}
