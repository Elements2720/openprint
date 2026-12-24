package org.openprint.android.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.openprint.android.ui.OpenPrintViewModel
import org.openprint.core.model.ConnectionType
import org.openprint.core.model.SavedPrinter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrintersScreen(
    vm: OpenPrintViewModel,
    isArabic: Boolean,
    onPrinterSelectedAndBack: () -> Unit,
    onOpenWifiSetup: () -> Unit
) {
    val context = LocalContext.current
    val savedPrinters by vm.savedPrinters.collectAsState()
    val selectedId by vm.selectedPrinterId.collectAsState()
    val discovery by vm.discoveryState.collectAsState()

    var manualIp by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf("9100") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1) Auto Network Scan Card (mDNS + LAN Port 9100/631 + SNMP)
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isArabic) "البحث التلقائي على الشبكة" else "Auto Network Discovery",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    TextButton(onClick = onOpenWifiSetup) {
                        Text(if (isArabic) "إعداد Wi-Fi" else "Wi-Fi Setup")
                    }
                }

                Text(
                    text = if (isArabic) {
                        "يبحث تلقائياً عبر mDNS + SNMP + Port 9100/631 لاكتشاف طابعات Ricoh وHP وKyocera الاستيراد حتى بدون Bonjour."
                    } else {
                        "Scans mDNS + SNMP Printer-MIB + TCP 9100/631 to auto-detect legacy Ricoh, HP, Kyocera, and modern IPP printers."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                discovery.localIp?.let { ip ->
                    Text(
                        text = if (isArabic) "شبكتك الحالية: $ip" else "Current Wi-Fi IP: $ip",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                Button(
                    onClick = { vm.startNetworkScan() },
                    enabled = !discovery.isScanning,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (discovery.isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (isArabic) {
                                "جاري الفحص (${discovery.scannedHosts}/${discovery.totalHosts})..."
                            } else {
                                "Scanning (${discovery.scannedHosts}/${discovery.totalHosts})..."
                            }
                        )
                    } else {
                        Icon(Icons.Default.Search, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (isArabic) "مسح الشبكة التلقائي الآن" else "Scan Wi-Fi / LAN Now")
                    }
                }

                if (discovery.isScanning) {
                    LinearProgressIndicator(
                        progress = { (discovery.scannedHosts.toFloat() / discovery.totalHosts.coerceAtLeast(1)).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                discovery.statusMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                // Discovered network printers results
                discovery.discoveredNetworkPrinters.forEach { found ->
                    DiscoveredPrinterRow(
                        printer = found,
                        isArabic = isArabic,
                        onAdd = {
                            vm.saveAndSelectPrinter(found)
                            onPrinterSelectedAndBack()
                        }
                    )
                }
            }
        }

        // 2) USB OTG Direct Detection Card
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Usb, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isArabic) "طابعات كابل USB OTG" else "USB OTG Printers",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = { vm.refreshUsbAndLocalIp() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh USB")
                    }
                }

                if (discovery.connectedUsbPrinters.isEmpty()) {
                    Text(
                        text = if (isArabic) {
                            "لا توجد طابعة موصلة بكابل USB OTG حالياً. وصّل الطابعة بوصلة OTG ثم اضغط تحديث."
                        } else {
                            "No USB OTG printer detected. Plug in via OTG adapter and tap refresh."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    discovery.connectedUsbPrinters.forEach { handle ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(handle.savedPrinter.displayName, fontWeight = FontWeight.Bold)
                                    Text(
                                        if (handle.hasPermission) {
                                            "USB Ready • ${handle.savedPrinter.preferredPdl.name}"
                                        } else {
                                            if (isArabic) "يحتاج إذن Android للـ USB" else "Needs USB permission"
                                        },
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                if (!handle.hasPermission) {
                                    OutlinedButton(onClick = { vm.requestUsbPermission(handle) }) {
                                        Text(if (isArabic) "منح الإذن" else "Grant")
                                    }
                                } else {
                                    Button(onClick = {
                                        vm.saveAndSelectPrinter(handle.savedPrinter)
                                        onPrinterSelectedAndBack()
                                    }) {
                                        Text(if (isArabic) "استخدام" else "Use")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3) Manual IP / Port Addition with Auto-Capability Probe
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (isArabic) "إضافة طابعة بالـ IP يدوياً (مع فحص تلقائي)" else "Add Printer by IP (Auto-Probe)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = manualIp,
                        onValueChange = { manualIp = it },
                        label = { Text(if (isArabic) "عنوان IP (مثل 192.168.1.50)" else "Printer IP (e.g. 192.168.1.50)") },
                        singleLine = true,
                        modifier = Modifier.weight(2f)
                    )
                    OutlinedTextField(
                        value = manualPort,
                        onValueChange = { manualPort = it },
                        label = { Text(if (isArabic) "البورت" else "Port") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SuggestionChip(onClick = { manualPort = "9100" }, label = { Text("9100 (Raw/Ricoh/HP)") })
                    SuggestionChip(onClick = { manualPort = "631" }, label = { Text("631 (IPP)") })
                    SuggestionChip(onClick = { manualPort = "515" }, label = { Text("515 (LPR)") })
                }
                Button(
                    onClick = { vm.probeAndAddManualIp(manualIp, manualPort) },
                    enabled = manualIp.isNotBlank() && !discovery.isProbingManualIp,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (discovery.isProbingManualIp) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    } else {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (isArabic) "فحص وإضافة الطابعة" else "Probe & Add Printer")
                }
            }
        }

        // 4) Saved Printers List
        Text(
            text = if (isArabic) "الطابعات المحفوظة (${savedPrinters.size})" else "Saved Printers (${savedPrinters.size})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        if (savedPrinters.isEmpty()) {
            Text(
                text = if (isArabic) "لم يتم حفظ أي طابعة بعد." else "No saved printers yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            savedPrinters.forEach { printer ->
                val isSelected = printer.id == selectedId || (selectedId == null && savedPrinters.firstOrNull()?.id == printer.id)
                SavedPrinterCard(
                    printer = printer,
                    isSelected = isSelected,
                    isArabic = isArabic,
                    onSelect = {
                        vm.selectPrinter(printer.id)
                        onPrinterSelectedAndBack()
                    },
                    onTestPage = { vm.printDiagnosticTestPage(printer) },
                    onOpenWebAdmin = { url ->
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                    },
                    onDelete = { vm.deletePrinter(printer.id) }
                )
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun DiscoveredPrinterRow(
    printer: SavedPrinter,
    isArabic: Boolean,
    onAdd: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(printer.displayName, fontWeight = FontWeight.Bold)
                Text(
                    "${printer.host}:${printer.port} • ${printer.capabilities.supportedPdls.joinToString("/") { it.name }}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Button(onClick = onAdd) {
                Text(if (isArabic) "إضافة" else "Add")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedPrinterCard(
    printer: SavedPrinter,
    isSelected: Boolean,
    isArabic: Boolean,
    onSelect: () -> Unit,
    onTestPage: () -> Unit,
    onOpenWebAdmin: (String) -> Unit,
    onDelete: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
        )
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = if (isSelected) Icons.Default.CheckCircle else if (printer.connectionType == ConnectionType.USB_OTG) Icons.Default.Usb else Icons.Default.Print,
                        contentDescription = null,
                        tint = if (isSelected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(printer.displayName, fontWeight = FontWeight.Bold)
                        Text(
                            text = buildString {
                                append(printer.host?.let { "$it:${printer.port}" } ?: "USB OTG")
                                append(" • ${printer.connectionType.name}")
                                if (printer.capabilities.supportsDuplex) append(" • Duplex")
                                printer.capabilities.statusText?.let { append(" • $it") }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                }
            }

            if (printer.capabilities.markers.isNotEmpty()) {
                val levels = printer.capabilities.markers.joinToString("  •  ") { m ->
                    val pct = m.levelPercent?.let { "$it%" } ?: "?"
                    "${m.name}: $pct"
                }
                Text(levels, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isSelected) {
                    Button(onClick = onSelect) {
                        Text(if (isArabic) "اختيار للطباعة" else "Select")
                    }
                }
                OutlinedButton(onClick = onTestPage) {
                    Text(if (isArabic) "صفحة اختبار (1 ورقة)" else "Test Page")
                }
                printer.webAdminUrl?.let { url ->
                    OutlinedButton(onClick = { onOpenWebAdmin(url) }) {
                        Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isArabic) "صفحة الإعدادات" else "Web Admin")
                    }
                }
            }
        }
    }
}
