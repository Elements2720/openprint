package org.openprint.discovery.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.openprint.core.model.ConnectionType
import org.openprint.core.model.PdlFormat
import org.openprint.core.model.PrinterCapabilities
import org.openprint.core.model.PrinterProfileMatcher
import org.openprint.core.model.SavedPrinter
import org.openprint.protocol.ipp.IppPrinterBridge
import org.openprint.protocol.pjl.Ieee1284Parser
import org.openprint.protocol.pjl.PjlProtocol
import org.openprint.protocol.transport.RawSocketTransport
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceListener

/**
 * Multi-layer network printer discovery & capability probe:
 * 1) mDNS / Bonjour (JmDNS) for modern IPP & JetDirect printers
 * 2) Fast parallel LAN subnet port scan (9100, 631, 515) for routers that block multicast
 * 3) SNMP Printer-MIB + PJL INFO ID/VARIABLES + IPP Get-Printer-Attributes enrichment
 */
object NetworkPrinterDiscovery {

    data class PortScanResult(
        val port9100: Boolean,
        val port631: Boolean,
        val port515: Boolean,
        val port80: Boolean
    ) {
        val hasAnyPrintPort: Boolean get() = port9100 || port631 || port515
    }

    suspend fun checkPorts(host: String, timeoutMs: Int = 400): PortScanResult = coroutineScope {
        val p9100 = async(Dispatchers.IO) { isTcpPortOpen(host, 9100, timeoutMs) }
        val p631 = async(Dispatchers.IO) { isTcpPortOpen(host, 631, timeoutMs) }
        val p515 = async(Dispatchers.IO) { isTcpPortOpen(host, 515, timeoutMs) }
        val p80 = async(Dispatchers.IO) { isTcpPortOpen(host, 80, timeoutMs) }
        PortScanResult(p9100.await(), p631.await(), p515.await(), p80.await())
    }

    fun isTcpPortOpen(host: String, port: Int, timeoutMs: Int = 350): Boolean {
        return try {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Probes a single IP/hostname across TCP ports, SNMP, PJL, and IPP, returning a fully populated
     * SavedPrinter (or null if unreachable on all print ports).
     */
    suspend fun probeHost(
        host: String,
        explicitPort: Int? = null,
        discoverySource: String = "manual"
    ): SavedPrinter? = coroutineScope {
        val trimmedHost = host.trim()
        if (trimmedHost.isEmpty()) return@coroutineScope null

        val ports = checkPorts(trimmedHost, timeoutMs = 800)
        val customPortOpen = explicitPort != null && explicitPort !in setOf(9100, 631, 515) &&
            isTcpPortOpen(trimmedHost, explicitPort, 800)

        if (!ports.hasAnyPrintPort && !customPortOpen) {
            return@coroutineScope null
        }

        val rawPort = when {
            explicitPort != null && explicitPort != 631 && explicitPort != 515 && (customPortOpen || ports.port9100) -> explicitPort
            ports.port9100 -> 9100
            else -> null
        }

        val snmpDeferred = async { SnmpPrinterProber.probe(trimmedHost) }
        val pjlDeferred = async {
            if (rawPort != null) probePjl(trimmedHost, rawPort) else null
        }
        val ippDeferred = async {
            if (ports.port631 || explicitPort == 631) {
                IppPrinterBridge.probeHost(trimmedHost, port = 631)
            } else null
        }

        val snmp = snmpDeferred.await()
        val pjl = pjlDeferred.await()
        val ipp = ippDeferred.await()

        val ieee1284 = snmp?.ieee1284DeviceId?.let { Ieee1284Parser.parse(it) }

        val candidateNames = listOfNotNull(
            pjl?.idString,
            ieee1284?.displayName,
            ipp?.makeAndModel?.takeIf { it.isNotBlank() },
            ipp?.name?.takeIf { it.isNotBlank() },
            snmp?.bestDisplayName
        )

        val primaryName = candidateNames.firstOrNull()?.take(60) ?: "Network Printer ($trimmedHost)"
        val combinedIdentifier = (candidateNames + listOfNotNull(snmp?.systemDescription)).joinToString(" ")
        val matchedProfile = PrinterProfileMatcher.match(combinedIdentifier)

        val cmdTokens = buildSet {
            addAll(ieee1284?.commandSets.orEmpty())
            addAll(pjl?.languages.orEmpty())
        }

        val baseCaps = matchedProfile?.capabilities ?: ipp?.capabilities ?: PrinterCapabilities()
        var mergedCaps = PrinterProfileMatcher.mergeCapabilities(
            base = baseCaps,
            cmdTokens = cmdTokens,
            ippFormats = ipp?.rawDocumentFormats.orEmpty(),
            ippDuplex = pjl?.supportsDuplex ?: ipp?.capabilities?.supportsDuplex,
            ippColor = ipp?.capabilities?.supportsColor
        )

        val combinedMarkers = (ipp?.capabilities?.markers.orEmpty() + snmp?.markers.orEmpty())
            .distinctBy { it.name.lowercase() }
        val statusText = snmp?.consoleDisplay ?: pjl?.statusDisplay ?: ipp?.stateText

        mergedCaps = mergedCaps.copy(
            markers = combinedMarkers,
            statusText = statusText,
            supportsPjl = rawPort != null && (pjl != null || mergedCaps.supportsPjl)
        )

        // Choose the most reliable default connection:
        // For office PCL/PS lasers (like Ricoh SP 4510DN), Raw Port 9100 + PJL is rock-solid and fastest.
        // For modern driverless/inkjet printers without port 9100 or PWG-only, prefer IPP.
        val connectionType = when {
            explicitPort == 631 && ipp != null -> ConnectionType.NETWORK_IPP
            explicitPort == 515 && ports.port515 -> ConnectionType.NETWORK_LPR_515
            rawPort != null && (PdlFormat.PCL5E_MONO in mergedCaps.supportedPdls || PdlFormat.POSTSCRIPT in mergedCaps.supportedPdls) ->
                ConnectionType.NETWORK_RAW_9100
            ipp != null -> ConnectionType.NETWORK_IPP
            rawPort != null -> ConnectionType.NETWORK_RAW_9100
            ports.port515 -> ConnectionType.NETWORK_LPR_515
            else -> ConnectionType.NETWORK_RAW_9100
        }

        val preferredPdl = when {
            connectionType == ConnectionType.NETWORK_RAW_9100 && PdlFormat.PCL5E_MONO in mergedCaps.supportedPdls ->
                if (mergedCaps.supportsColor && PdlFormat.PCL5C_COLOR in mergedCaps.supportedPdls) {
                    PdlFormat.PCL5C_COLOR
                } else {
                    PdlFormat.PCL5E_MONO
                }
            matchedProfile != null && connectionType == ConnectionType.NETWORK_RAW_9100 -> matchedProfile.recommendedPdl
            else -> PdlFormat.AUTO
        }

        SavedPrinter(
            id = "net_${trimmedHost.replace(".", "_")}_${rawPort ?: if (ports.port631) 631 else 515}",
            displayName = primaryName,
            make = matchedProfile?.make ?: ieee1284?.manufacturer.orEmpty(),
            model = ieee1284?.model ?: primaryName,
            host = trimmedHost,
            port = when (connectionType) {
                ConnectionType.NETWORK_IPP -> 631
                ConnectionType.NETWORK_LPR_515 -> 515
                else -> rawPort ?: 9100
            },
            ippUri = ipp?.uri,
            connectionType = connectionType,
            preferredPdl = preferredPdl,
            capabilities = mergedCaps,
            webAdminUrl = if (ports.port80) "http://$trimmedHost/" else null,
            deviceIdRaw = snmp?.ieee1284DeviceId ?: pjl?.rawResponse?.take(512),
            discoverySource = discoverySource,
            lastSeenEpochMs = System.currentTimeMillis()
        )
    }

    /**
     * Queries a raw 9100 printer using PJL INFO ID + INFO VARIABLES + INFO STATUS.
     * Gracefully returns null if the printer is write-only / silent.
     */
    suspend fun probePjl(host: String, port: Int = 9100): PjlProtocol.PjlProbeResult? =
        withContext(Dispatchers.IO) {
            try {
                RawSocketTransport(host, port, connectTimeoutMs = 1_500, readTimeoutMs = 1_200).use { transport ->
                    transport.connect()
                    val out = transport.outputStream()
                    out.write(PjlProtocol.buildInfoIdQuery())
                    out.write(PjlProtocol.buildInfoStatusQuery())
                    out.flush()
                    val idAndStatus = transport.readResponseBestEffort(timeoutMs = 1_000)

                    val id = PjlProtocol.parseInfoId(idAndStatus)
                    val (code, display) = PjlProtocol.parseInfoStatus(idAndStatus)

                    out.write(PjlProtocol.buildInfoVariablesQuery())
                    out.flush()
                    val varsRaw = transport.readResponseBestEffort(timeoutMs = 1_200)
                    val parsedVars = PjlProtocol.parseInfoVariables(varsRaw)

                    if (id == null && parsedVars.languages.isEmpty() && code == null) {
                        return@withContext null
                    }
                    parsedVars.copy(
                        idString = id,
                        statusCode = code,
                        statusDisplay = display,
                        rawResponse = (idAndStatus + "\n" + varsRaw).trim()
                    )
                }
            } catch (_: Exception) {
                null
            }
        }

    /**
     * Fast parallel scan of all 254 hosts on the local /24 subnet for ports 9100 & 631,
     * followed by full SNMP/PJL/IPP probing of responsive devices.
     */
    suspend fun scanSubnet(
        localIpv4: String,
        onProgress: (scanned: Int, total: Int) -> Unit = { _, _ -> },
        onPrinterFound: (SavedPrinter) -> Unit = {}
    ): List<SavedPrinter> = coroutineScope {
        val parts = localIpv4.split(".")
        if (parts.size != 4) return@coroutineScope emptyList()
        val prefix = "${parts[0]}.${parts[1]}.${parts[2]}"
        val semaphore = Semaphore(48)
        val found = ConcurrentHashMap<String, SavedPrinter>()
        var scannedCount = 0

        val jobs = (1..254).map { hostOctet ->
            val ip = "$prefix.$hostOctet"
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    if (ip != localIpv4) {
                        val open9100 = isTcpPortOpen(ip, 9100, timeoutMs = 280)
                        val open631 = if (!open9100) isTcpPortOpen(ip, 631, timeoutMs = 280) else false
                        if (open9100 || open631) {
                            val probed = probeHost(ip, discoverySource = "lan_scan")
                            if (probed != null) {
                                found[ip] = probed
                                onPrinterFound(probed)
                            }
                        }
                    }
                    synchronized(found) {
                        scannedCount++
                        onProgress(scannedCount, 254)
                    }
                }
            }
        }
        jobs.awaitAll()
        found.values.sortedBy { it.displayName }
    }

    /**
     * Discovers Bonjour/mDNS printers via JmDNS across IPP, IPPS, JetDirect, and LPR services.
     */
    suspend fun discoverMdns(
        localAddress: InetAddress,
        durationMs: Long = 3_500L,
        onPrinterFound: (SavedPrinter) -> Unit = {}
    ): List<SavedPrinter> = withContext(Dispatchers.IO) {
        val discoveredHosts = ConcurrentHashMap.newKeySet<String>()
        val results = ConcurrentHashMap<String, SavedPrinter>()
        var jmdns: JmDNS? = null
        try {
            jmdns = JmDNS.create(localAddress, "openprint-android")
            val serviceTypes = listOf(
                "_ipp._tcp.local.",
                "_ipps._tcp.local.",
                "_pdl-datastream._tcp.local.",
                "_printer._tcp.local."
            )
            val listener = object : ServiceListener {
                override fun serviceAdded(event: ServiceEvent) {
                    jmdns.requestServiceInfo(event.type, event.name, true, 1500)
                }

                override fun serviceRemoved(event: ServiceEvent) = Unit

                override fun serviceResolved(event: ServiceEvent) {
                    val info = event.info ?: return
                    val ip = info.inet4Addresses.firstOrNull()?.hostAddress ?: return
                    discoveredHosts.add(ip)
                }
            }
            serviceTypes.forEach { jmdns.addServiceListener(it, listener) }
            delay(durationMs)
        } catch (_: Exception) {
            // Multicast may be restricted on some Wi-Fi networks; LAN scan acts as fallback
        } finally {
            runCatching { jmdns?.close() }
        }

        coroutineScope {
            discoveredHosts.map { ip ->
                async {
                    val probed = probeHost(ip, discoverySource = "mdns")
                    if (probed != null) {
                        results[ip] = probed
                        onPrinterFound(probed)
                    }
                }
            }.awaitAll()
        }
        results.values.sortedBy { it.displayName }
    }
}
