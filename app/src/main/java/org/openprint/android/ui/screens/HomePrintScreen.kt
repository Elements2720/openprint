package org.openprint.android.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.openprint.android.ui.OpenPrintViewModel
import org.openprint.core.model.ColorMode
import org.openprint.core.model.ConnectionType
import org.openprint.core.model.DuplexMode
import org.openprint.core.model.PageFilter
import org.openprint.core.model.PaperSize
import org.openprint.core.model.PdlFormat
import org.openprint.core.model.PrintProgress
import org.openprint.core.model.PrintQuality
import org.openprint.core.model.SavedPrinter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomePrintScreen(
    vm: OpenPrintViewModel,
    isArabic: Boolean,
    onPickFile: () -> Unit,
    onGoToPrinters: () -> Unit,
    onGoToWifiSetup: () -> Unit
) {
    val activePrinter by vm.activePrinter.collectAsState()
    val importedDoc by vm.importedDoc.collectAsState()
    val isImporting by vm.isImportingDoc.collectAsState()
    val importError by vm.importError.collectAsState()
    val previewBitmap by vm.previewBitmap.collectAsState()
    val previewIdx by vm.previewPageIdx.collectAsState()
    val settings by vm.printSettings.collectAsState()
    val progress by vm.printProgress.collectAsState()

    var showAdvancedPdl by remember { mutableStateOf(false) }

    val rangeError = remember(settings.pageRangeSpec, importedDoc) { vm.validatePageRange() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1) Active Printer Summary Card
        ActivePrinterBanner(
            printer = activePrinter,
            isArabic = isArabic,
            onChangePrinter = onGoToPrinters,
            onOpenWifiGuide = onGoToWifiSetup
        )

        // 2) File Picker & Live Single-Page Preview
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isArabic) "المستند والملفات" else "Document",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    OutlinedButton(onClick = onPickFile) {
                        Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (importedDoc == null) {
                                if (isArabic) "اختر PDF / صورة" else "Pick PDF / Image"
                            } else {
                                if (isArabic) "تغيير الملف" else "Change File"
                            }
                        )
                    }
                }

                if (isImporting) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(if (isArabic) "جاري فتح الملف بدون استهلاك رامات..." else "Opening document...")
                    }
                }

                importError?.let { err ->
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                val doc = importedDoc
                if (doc == null && !isImporting) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = if (isArabic) {
                                    "اختر ملف PDF (حتى لو 500 صفحة!) أو صورة أو شارك مباشرة من واتساب"
                                } else {
                                    "Pick a PDF (even 500+ pages), photo, or share directly from WhatsApp/Files"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else if (doc != null) {
                    // Document metadata pill
                    val sizeMb = String.format("%.2f MB", doc.sizeBytes / (1024.0 * 1024.0))
                    Text(
                        text = "${doc.displayName}  •  ${doc.pageCount} ${if (isArabic) "صفحة" else "pages"}  •  $sizeMb",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    // Single-page low-RAM MuPDF preview
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(250.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFE2E8F0))
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = previewBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Page preview",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(8.dp),
                                contentScale = ContentScale.Fit
                            )
                        } else {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        }
                    }

                    // Page pager & Scan whitening toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { vm.setPreviewPage(previewIdx - 1) },
                                enabled = previewIdx > 0
                            ) {
                                Icon(Icons.Default.ChevronRight, contentDescription = "Prev")
                            }
                            Text(
                                text = "${previewIdx + 1} / ${doc.pageCount}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(
                                onClick = { vm.setPreviewPage(previewIdx + 1) },
                                enabled = previewIdx < doc.pageCount - 1
                            ) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "Next")
                            }
                        }

                        FilterChip(
                            selected = settings.optimizeScannedDocument,
                            onClick = {
                                vm.updateSettings { it.copy(optimizeScannedDocument = !it.optimizeScannedDocument) }
                            },
                            label = {
                                Text(if (isArabic) "تبييض السكانر" else "Whiten Scan")
                            },
                            leadingIcon = {
                                Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        )
                    }
                }
            }
        }

        // 3) PC-Class Print Settings Card
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (isArabic) "إعدادات الطباعة" else "Print Settings",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                // Copies stepper
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (isArabic) "عدد النسخ" else "Copies",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { vm.updateSettings { it.copy(copies = (it.copies - 1).coerceAtLeast(1)) } },
                            enabled = settings.copies > 1
                        ) {
                            Icon(Icons.Default.Remove, contentDescription = "Decrease")
                        }
                        Text(
                            text = "${settings.copies}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                        IconButton(
                            onClick = { vm.updateSettings { it.copy(copies = (it.copies + 1).coerceAtMost(99)) } }
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Increase")
                        }
                    }
                }

                // Duplex mode
                Text(
                    text = if (isArabic) "الطباعة على الوجهين (وش وضهر)" else "Two-Sided (Duplex)",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val supportsHwDuplex = activePrinter?.capabilities?.supportsDuplex != false
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = settings.duplexMode == DuplexMode.NONE,
                        onClick = { vm.updateSettings { it.copy(duplexMode = DuplexMode.NONE) } },
                        label = { Text(if (isArabic) "وجه واحد" else "1-Sided") }
                    )
                    if (supportsHwDuplex) {
                        FilterChip(
                            selected = settings.duplexMode == DuplexMode.LONG_EDGE,
                            onClick = { vm.updateSettings { it.copy(duplexMode = DuplexMode.LONG_EDGE) } },
                            label = { Text(if (isArabic) "وش وضهر تلقائي (كتاب)" else "Auto Long-Edge") }
                        )
                        FilterChip(
                            selected = settings.duplexMode == DuplexMode.SHORT_EDGE,
                            onClick = { vm.updateSettings { it.copy(duplexMode = DuplexMode.SHORT_EDGE) } },
                            label = { Text(if (isArabic) "وش وضهر (مفكرة)" else "Auto Short-Edge") }
                        )
                    }
                    FilterChip(
                        selected = settings.duplexMode == DuplexMode.MANUAL_LONG_EDGE,
                        onClick = { vm.updateSettings { it.copy(duplexMode = DuplexMode.MANUAL_LONG_EDGE) } },
                        label = { Text(if (isArabic) "وش وضهر يدوي" else "Manual Duplex") }
                    )
                }

                // Quality / DPI
                Text(
                    text = if (isArabic) "الجودة والدقة" else "Quality & Resolution",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = settings.quality == PrintQuality.DRAFT_300,
                        onClick = { vm.updateSettings { it.copy(quality = PrintQuality.DRAFT_300, tonerSave = true) } },
                        label = { Text(if (isArabic) "توفير حبر 300 DPI" else "Toner Save 300") }
                    )
                    FilterChip(
                        selected = settings.quality == PrintQuality.NORMAL_300,
                        onClick = { vm.updateSettings { it.copy(quality = PrintQuality.NORMAL_300, tonerSave = false) } },
                        label = { Text(if (isArabic) "عادي 300 DPI (أسرع)" else "Normal 300 DPI") }
                    )
                    FilterChip(
                        selected = settings.quality == PrintQuality.HIGH_600,
                        onClick = { vm.updateSettings { it.copy(quality = PrintQuality.HIGH_600, tonerSave = false) } },
                        label = { Text(if (isArabic) "دقة عالية 600 DPI" else "High 600 DPI") }
                    )
                }

                // Color & Pages per sheet
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isArabic) "اللون" else "Color",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = settings.colorMode == ColorMode.MONOCHROME,
                                onClick = { vm.updateSettings { it.copy(colorMode = ColorMode.MONOCHROME) } },
                                label = { Text(if (isArabic) "أسود" else "B&W") }
                            )
                            FilterChip(
                                selected = settings.colorMode == ColorMode.COLOR,
                                onClick = { vm.updateSettings { it.copy(colorMode = ColorMode.COLOR) } },
                                enabled = activePrinter?.capabilities?.supportsColor != false,
                                label = { Text(if (isArabic) "ألوان" else "Color") }
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isArabic) "صفحات بالورقة" else "Pages / Sheet",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(1, 2, 4).forEach { n ->
                                FilterChip(
                                    selected = settings.pagesPerSheet == n,
                                    onClick = { vm.updateSettings { it.copy(pagesPerSheet = n) } },
                                    label = { Text("$n") }
                                )
                            }
                        }
                    }
                }

                // Page range + odd/even
                OutlinedTextField(
                    value = settings.pageRangeSpec,
                    onValueChange = { v -> vm.updateSettings { it.copy(pageRangeSpec = v) } },
                    label = {
                        Text(if (isArabic) "نطاق الصفحات (اتركه فارغاً للكل، مثل: 1-10, 15)" else "Page Range (blank = all, e.g. 1-10, 15)")
                    },
                    isError = rangeError != null,
                    supportingText = rangeError?.let { { Text(it) } },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = settings.pageFilter == PageFilter.ALL,
                        onClick = { vm.updateSettings { it.copy(pageFilter = PageFilter.ALL) } },
                        label = { Text(if (isArabic) "الكل" else "All") }
                    )
                    FilterChip(
                        selected = settings.pageFilter == PageFilter.ODD_ONLY,
                        onClick = { vm.updateSettings { it.copy(pageFilter = PageFilter.ODD_ONLY) } },
                        label = { Text(if (isArabic) "فردي فقط" else "Odd") }
                    )
                    FilterChip(
                        selected = settings.pageFilter == PageFilter.EVEN_ONLY,
                        onClick = { vm.updateSettings { it.copy(pageFilter = PageFilter.EVEN_ONLY) } },
                        label = { Text(if (isArabic) "زوجي فقط" else "Even") }
                    )
                    FilterChip(
                        selected = settings.reverseOrder,
                        onClick = { vm.updateSettings { it.copy(reverseOrder = !it.reverseOrder) } },
                        label = { Text(if (isArabic) "عكس الترتيب" else "Reverse") }
                    )
                }

                // Paper Size
                Text(
                    text = if (isArabic) "مقاس الورق" else "Paper Size",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(PaperSize.A4, PaperSize.A5, PaperSize.LETTER, PaperSize.LEGAL).forEach { sz ->
                        FilterChip(
                            selected = settings.paperSize == sz,
                            onClick = { vm.updateSettings { it.copy(paperSize = sz) } },
                            label = { Text(if (isArabic) sz.labelAr else sz.name) }
                        )
                    }
                }

                // Expandable Advanced Engine / PDL selector
                HorizontalDivider()
                TextButton(onClick = { showAdvancedPdl = !showAdvancedPdl }) {
                    Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (isArabic) {
                            if (showAdvancedPdl) "إخفاء لغة الطباعة المتقدمة (PDL)" else "إعدادات متقدمة (لغة الطباعة PCL / PS / PDF / PWG)"
                        } else {
                            if (showAdvancedPdl) "Hide Advanced PDL" else "Advanced PDL Engine (PCL5e / PS / PDF / PWG)"
                        }
                    )
                }

                if (showAdvancedPdl) {
                    val effective = activePrinter?.resolveEffectivePdl(settings) ?: PdlFormat.PCL5E_MONO
                    Text(
                        text = if (isArabic) {
                            "اللغة الفعّالة حالياً: ${effective.name} (PCL 5e هو الأفضل والأخف للملفات الكبيرة على Ricoh SP 4510DN)"
                        } else {
                            "Active PDL: ${effective.name} (PCL5e Streaming is recommended for huge PDFs on Ricoh SP 4510DN)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            PdlFormat.AUTO to (if (isArabic) "تلقائي" else "Auto"),
                            PdlFormat.PCL5E_MONO to "PCL 5e",
                            PdlFormat.POSTSCRIPT to "PostScript",
                            PdlFormat.PDF_DIRECT to (if (isArabic) "PDF مقسّم" else "Batched PDF"),
                            PdlFormat.PWG_RASTER to "PWG-Raster",
                            PdlFormat.PCLM to "PCLm"
                        ).forEach { (fmt, label) ->
                            FilterChip(
                                selected = settings.overridePdl == fmt,
                                onClick = { vm.updateSettings { it.copy(overridePdl = fmt) } },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }
        }

        // 4) Primary Print Action Button
        val canPrint = activePrinter != null && importedDoc != null && rangeError == null &&
            progress !is PrintProgress.Streaming && progress !is PrintProgress.Preparing

        Button(
            onClick = { vm.startPrint() },
            enabled = canPrint,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(Icons.Default.Print, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Text(
                text = when {
                    activePrinter == null -> if (isArabic) "أضف طابعة أولاً للطباعة" else "Add a printer first"
                    importedDoc == null -> if (isArabic) "اختر ملف للطباعة" else "Select a document first"
                    else -> if (isArabic) "اطبع الآن على ${activePrinter!!.displayName}" else "Print to ${activePrinter!!.displayName}"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.height(12.dp))
    }

    // Active Print Progress / Manual Duplex / Result Dialog
    if (progress !is PrintProgress.Idle) {
        PrintProgressDialog(
            progress = progress,
            isArabic = isArabic,
            onCancel = { vm.cancelPrintJob() },
            onContinueManualFlip = { vm.confirmManualDuplexFlip() },
            onDismiss = { vm.dismissPrintDialog() }
        )
    }
}

@Composable
private fun ActivePrinterBanner(
    printer: SavedPrinter?,
    isArabic: Boolean,
    onChangePrinter: () -> Unit,
    onOpenWifiGuide: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (printer != null) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
        )
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = if (printer?.connectionType == ConnectionType.USB_OTG) Icons.Default.Usb else Icons.Default.Wifi,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = printer?.displayName
                                ?: if (isArabic) "لا توجد طابعة محددة بعد" else "No printer selected yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (printer != null) {
                                val addr = printer.host?.let { "$it:${printer.port}" } ?: "USB OTG"
                                val duplexBadge = if (printer.capabilities.supportsDuplex) " • Duplex" else ""
                                "$addr$duplexBadge"
                            } else {
                                if (isArabic) "ابحث تلقائياً على الواي فاي أو وصّل كابل USB OTG" else "Auto-scan Wi-Fi/LAN or connect USB OTG"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                TextButton(onClick = onChangePrinter) {
                    Text(if (printer != null) {
                        if (isArabic) "تغيير" else "Switch"
                    } else {
                        if (isArabic) "إضافة" else "Add"
                    })
                }
            }
            if (printer == null) {
                OutlinedButton(onClick = onOpenWifiGuide, modifier = Modifier.fillMaxWidth()) {
                    Text(if (isArabic) "دليل توصيل الطابعات الاستيراد بالواي فاي (Ricoh / HP / Kyocera)" else "Easy Wi-Fi Setup Guide")
                }
            }
        }
    }
}

@Composable
private fun PrintProgressDialog(
    progress: PrintProgress,
    isArabic: Boolean,
    onCancel: () -> Unit,
    onContinueManualFlip: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (progress) {
                    is PrintProgress.Preparing -> if (isArabic) "جاري التجهيز..." else "Preparing..."
                    is PrintProgress.Streaming -> if (isArabic) "جاري الطباعة بالبث المباشر..." else "Streaming to Printer..."
                    is PrintProgress.WaitingForManualFlip -> if (isArabic) "اقلب الورق للوجه الخلفي" else "Flip Stack for Backs"
                    is PrintProgress.Completed -> if (isArabic) "تم إرسال الملف بنجاح ✓" else "Print Job Sent ✓"
                    is PrintProgress.Cancelled -> if (isArabic) "تم إلغاء الطباعة" else "Print Cancelled"
                    is PrintProgress.Failed -> progress.title
                    PrintProgress.Idle -> ""
                },
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (progress) {
                    is PrintProgress.Preparing -> {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(progress.message)
                    }
                    is PrintProgress.Streaming -> {
                        val frac = if (progress.totalPages > 0) {
                            progress.currentPage.toFloat() / progress.totalPages.toFloat()
                        } else 0f
                        LinearProgressIndicator(progress = { frac.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        val sizeText = if (progress.bytesSent >= 1024 * 1024) {
                            String.format("%.2f MB", progress.bytesSent / (1024.0 * 1024.0))
                        } else {
                            "${progress.bytesSent / 1024} KB"
                        }
                        Text(
                            if (isArabic) {
                                "صفحة ${progress.currentPage} من ${progress.totalPages}  •  $sizeText  •  ${progress.pdlFormat.name}"
                            } else {
                                "Page ${progress.currentPage} of ${progress.totalPages}  •  $sizeText  •  ${progress.pdlFormat.name}"
                            }
                        )
                        if (progress.phaseLabel.isNotBlank()) {
                            Text(progress.phaseLabel, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    is PrintProgress.WaitingForManualFlip -> {
                        Text(
                            if (isArabic) {
                                "تمت طباعة ${progress.frontsPrinted} وجه أمامي.\n\n" +
                                    "1. انتظر حتى تخرج كل الأوراق من الطابعة.\n" +
                                    "2. اقلب رزمة الورق وأعد وضعها في الدرج.\n" +
                                    "3. اضغط «طباعة الوجه الخلفي» لاستكمال ${progress.backsToPrint} صفحة."
                            } else {
                                "Printed ${progress.frontsPrinted} front faces.\n" +
                                    "1. Wait for all sheets to finish.\n" +
                                    "2. Flip the stack and reload into the tray.\n" +
                                    "3. Tap Print Backs for the remaining ${progress.backsToPrint} faces."
                            }
                        )
                    }
                    is PrintProgress.Completed -> {
                        val kb = progress.bytesSent / 1024
                        val sec = String.format("%.1f", progress.elapsedMs / 1000.0)
                        Text(
                            if (isArabic) {
                                "الصفحات: ${progress.pagesPrinted}\nالحجم المرسل: $kb KB\nالوقت: $sec ثانية\nاللغة: ${progress.pdlUsed.name}"
                            } else {
                                "Pages: ${progress.pagesPrinted}\nSent: $kb KB\nTime: ${sec}s\nPDL: ${progress.pdlUsed.name}"
                            }
                        )
                    }
                    is PrintProgress.Cancelled -> {
                        Text(if (isArabic) "تم إيقاف البث وإرسال أمر Reset للطابعة بأمان." else "Job stopped and printer reset sent.")
                    }
                    is PrintProgress.Failed -> {
                        Text(progress.details, color = MaterialTheme.colorScheme.error)
                        Text(progress.suggestion, style = MaterialTheme.typography.bodySmall)
                    }
                    PrintProgress.Idle -> Unit
                }
            }
        },
        confirmButton = {
            when (progress) {
                is PrintProgress.WaitingForManualFlip -> {
                    Button(onClick = onContinueManualFlip) {
                        Text(if (isArabic) "طباعة الوجه الخلفي" else "Print Backs")
                    }
                }
                is PrintProgress.Completed, is PrintProgress.Cancelled, is PrintProgress.Failed -> {
                    Button(onClick = onDismiss) {
                        Text(if (isArabic) "حسناً" else "OK")
                    }
                }
                else -> Unit
            }
        },
        dismissButton = {
            if (progress is PrintProgress.Streaming ||
                progress is PrintProgress.Preparing ||
                progress is PrintProgress.WaitingForManualFlip
            ) {
                OutlinedButton(onClick = onCancel) {
                    Text(if (isArabic) "إلغاء الطباعة" else "Cancel Job")
                }
            }
        }
    )
}
