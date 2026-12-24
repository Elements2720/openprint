package org.openprint.android.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.openprint.android.ui.OpenPrintViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryDiagnosticsScreen(
    vm: OpenPrintViewModel,
    isArabic: Boolean
) {
    val context = LocalContext.current
    val activePrinter by vm.activePrinter.collectAsState()
    val history by vm.printHistory.collectAsState()
    val report = vm.buildDiagnosticsReport(activePrinter)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1) App Language & Android System PrintService Shortcut
        ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Translate, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isArabic) "لغة الواجهة" else "App Language",
                            fontWeight = FontWeight.Bold
                        )
                    }
                    OutlinedButton(onClick = { vm.toggleLanguage() }) {
                        Text(if (isArabic) "Switch to English" else "التبديل للعربية")
                    }
                }

                HorizontalDivider()

                Text(
                    text = if (isArabic) {
                        "تفعيل خدمة الطباعة في نظام Android (للطباعة المباشرة من واتساب وكروم وأي تطبيق):"
                    } else {
                        "Enable OpenPrint in Android Print Settings (to print from WhatsApp, Chrome, Drive, etc.):"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = {
                        runCatching { context.startActivity(Intent(Settings.ACTION_PRINT_SETTINGS)) }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isArabic) "فتح إعدادات الطباعة في Android" else "Open Android Print Settings")
                }
            }
        }

        // 2) Diagnostics & 1-Page Test Print Card
        ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.BugReport, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isArabic) "تشخيص الطابعة واختبارها" else "Printer Diagnostics & Test",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    text = report,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("OpenPrint Diagnostics", report))
                            Toast.makeText(
                                context,
                                if (isArabic) "تم نسخ تقرير التشخيص" else "Diagnostics copied",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(if (isArabic) "نسخ التقرير" else "Copy Report")
                    }

                    Button(
                        onClick = { activePrinter?.let { vm.printDiagnosticTestPage(it) } },
                        enabled = activePrinter != null,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Print, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(if (isArabic) "صفحة اختبار" else "Test Page")
                    }
                }
            }
        }

        // 3) Print History
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (isArabic) "سجل الطباعة (${history.size})" else "Print History (${history.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            if (history.isNotEmpty()) {
                TextButton(onClick = { vm.clearHistory() }) {
                    Text(if (isArabic) "مسح السجل" else "Clear")
                }
            }
        }

        if (history.isEmpty()) {
            Text(
                text = if (isArabic) "لا توجد عمليات طباعة مسجلة حتى الآن." else "No print jobs yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val fmt = SimpleDateFormat("dd/MM HH:mm", Locale.US)
            history.forEach { item ->
                ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (item.success) Icons.Default.CheckCircle else Icons.Default.Error,
                            contentDescription = null,
                            tint = if (item.success) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.documentName, fontWeight = FontWeight.Bold)
                            Text(
                                "${item.printerName} • ${item.pdlUsed.name} • ${item.totalPages}p • ${item.bytesSent / 1024} KB",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                "${fmt.format(Date(item.timestampMs))} — ${item.message}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // 4) Open Source Notice
        Text(
            text = "OpenPrint v0.1.0-alpha • GNU AGPL-3.0\nNo ads • No cloud • No tracking\nPowered by MuPDF, ipp-client-kotlin, JmDNS & SNMP4J",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp)
        )

        Spacer(Modifier.height(16.dp))
    }
}
