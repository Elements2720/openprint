package org.openprint.discovery.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.openprint.core.model.MarkerSupply
import org.snmp4j.CommunityTarget
import org.snmp4j.PDU
import org.snmp4j.Snmp
import org.snmp4j.mp.SnmpConstants
import org.snmp4j.smi.GenericAddress
import org.snmp4j.smi.OID
import org.snmp4j.smi.OctetString
import org.snmp4j.smi.VariableBinding
import org.snmp4j.transport.DefaultUdpTransportMapping

/**
 * Standard Printer-MIB (RFC 3805) + Host-Resources-MIB SNMP prober using SNMP4J.
 * Essential for legacy imported office printers (Ricoh, HP, Kyocera, Konica, Xerox, OKI)
 * that do not advertise mDNS/Bonjour or IPP Everywhere.
 */
object SnmpPrinterProber {

    private val OID_SYS_DESCR = OID("1.3.6.1.2.1.1.1.0")
    private val OID_HR_DEVICE_DESCR = OID("1.3.6.1.2.1.25.3.2.1.3.1")
    private val OID_PRT_GENERAL_NAME = OID("1.3.6.1.2.1.43.5.1.1.16.1")
    private val OID_PPM_DEVICE_ID = OID("1.3.6.1.4.1.2699.1.2.1.2.1.1.3.1")
    private val OID_CONSOLE_DISPLAY = OID("1.3.6.1.2.1.43.16.5.1.2.1.1")
    private val OID_MARKER_DESC_1 = OID("1.3.6.1.2.1.43.11.1.1.6.1.1")
    private val OID_MARKER_MAX_1 = OID("1.3.6.1.2.1.43.11.1.1.8.1.1")
    private val OID_MARKER_LVL_1 = OID("1.3.6.1.2.1.43.11.1.1.9.1.1")

    data class SnmpPrinterInfo(
        val deviceDescription: String? = null,
        val systemDescription: String? = null,
        val generalName: String? = null,
        val ieee1284DeviceId: String? = null,
        val consoleDisplay: String? = null,
        val markers: List<MarkerSupply> = emptyList()
    ) {
        val bestDisplayName: String?
            get() = listOf(generalName, deviceDescription, systemDescription)
                .firstOrNull { !it.isNullOrBlank() }
                ?.trim()
    }

    suspend fun probe(host: String, timeoutMs: Long = 1_200L): SnmpPrinterInfo? =
        withContext(Dispatchers.IO) {
            var transport: DefaultUdpTransportMapping? = null
            var snmp: Snmp? = null
            try {
                transport = DefaultUdpTransportMapping()
                transport.listen()
                snmp = Snmp(transport)

                val target = CommunityTarget().apply {
                    community = OctetString("public")
                    address = GenericAddress.parse("udp:$host/161")
                    retries = 1
                    timeout = timeoutMs
                    version = SnmpConstants.version1
                }

                val pdu = PDU().apply {
                    type = PDU.GET
                    add(VariableBinding(OID_HR_DEVICE_DESCR))
                    add(VariableBinding(OID_SYS_DESCR))
                    add(VariableBinding(OID_PRT_GENERAL_NAME))
                    add(VariableBinding(OID_PPM_DEVICE_ID))
                    add(VariableBinding(OID_CONSOLE_DISPLAY))
                    add(VariableBinding(OID_MARKER_DESC_1))
                    add(VariableBinding(OID_MARKER_MAX_1))
                    add(VariableBinding(OID_MARKER_LVL_1))
                }

                val event = snmp.get(pdu, target)
                val response = event?.response ?: return@withContext null

                // If SNMPv1 returned noSuchName for one optional OID, fallback to individual safe queries
                val values = if (response.errorStatus == PDU.noError) {
                    extractMap(response)
                } else {
                    queryIndividually(snmp, target)
                }

                if (values.isEmpty()) return@withContext null

                val markers = buildList {
                    val mName = values[OID_MARKER_DESC_1]
                    val maxCap = values[OID_MARKER_MAX_1]?.toIntOrNull()
                    val level = values[OID_MARKER_LVL_1]?.toIntOrNull()
                    if (!mName.isNullOrBlank()) {
                        val pct = if (maxCap != null && maxCap > 0 && level != null && level >= 0) {
                            ((level * 100.0) / maxCap).toInt().coerceIn(0, 100)
                        } else null
                        add(MarkerSupply(name = mName, levelPercent = pct))
                    }
                }

                SnmpPrinterInfo(
                    deviceDescription = values[OID_HR_DEVICE_DESCR],
                    systemDescription = values[OID_SYS_DESCR],
                    generalName = values[OID_PRT_GENERAL_NAME],
                    ieee1284DeviceId = values[OID_PPM_DEVICE_ID],
                    consoleDisplay = values[OID_CONSOLE_DISPLAY],
                    markers = markers
                )
            } catch (_: Exception) {
                null
            } finally {
                runCatching { snmp?.close() }
                runCatching { transport?.close() }
            }
        }

    private fun queryIndividually(snmp: Snmp, target: CommunityTarget): Map<OID, String> {
        val result = mutableMapOf<OID, String>()
        val oids = listOf(
            OID_HR_DEVICE_DESCR,
            OID_SYS_DESCR,
            OID_PRT_GENERAL_NAME,
            OID_PPM_DEVICE_ID,
            OID_CONSOLE_DISPLAY,
            OID_MARKER_DESC_1,
            OID_MARKER_MAX_1,
            OID_MARKER_LVL_1
        )
        for (oid in oids) {
            val singlePdu = PDU().apply {
                type = PDU.GET
                add(VariableBinding(oid))
            }
            val resp = runCatching { snmp.get(singlePdu, target)?.response }.getOrNull()
            if (resp != null && resp.errorStatus == PDU.noError) {
                result.putAll(extractMap(resp))
            }
        }
        return result
    }

    private fun extractMap(pdu: PDU): Map<OID, String> {
        val map = mutableMapOf<OID, String>()
        for (vb in pdu.variableBindings) {
            if (vb.isException) continue
            val text = vb.variable?.toString()?.trim()
            if (!text.isNullOrBlank() && text != "noSuchObject" && text != "noSuchInstance" && text != "Null") {
                map[vb.oid] = text
            }
        }
        return map
    }
}
