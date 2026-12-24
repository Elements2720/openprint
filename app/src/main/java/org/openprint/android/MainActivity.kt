package org.openprint.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import org.openprint.android.ui.OpenPrintViewModel
import org.openprint.android.ui.screens.HistoryDiagnosticsScreen
import org.openprint.android.ui.screens.HomePrintScreen
import org.openprint.android.ui.screens.PrintersScreen
import org.openprint.android.ui.screens.WifiSetupScreen
import org.openprint.android.ui.theme.OpenPrintTheme
import org.openprint.android.usb.UsbPrinterManager

class MainActivity : ComponentActivity() {

    private val viewModel: OpenPrintViewModel by viewModels()

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            viewModel.refreshUsbAndLocalIp()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        handleIncomingIntent(intent)

        val filter = IntentFilter().apply {
            addAction(UsbPrinterManager.ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(usbReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(usbReceiver, filter)
        }

        setContent {
            val isArabic by viewModel.isArabic.collectAsState()
            OpenPrintTheme(isArabic = isArabic) {
                OpenPrintAppShell(vm = viewModel, isArabic = isArabic)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(usbReceiver) }
        super.onDestroy()
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                intent.data?.let { viewModel.importUri(it) }
            }
            Intent.ACTION_SEND -> {
                val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (streamUri != null) {
                    viewModel.importUri(streamUri)
                } else {
                    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                    if (!sharedText.isNullOrBlank()) {
                        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: "Shared Text.pdf"
                        viewModel.importSharedText(subject, sharedText)
                    }
                }
            }
            UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                viewModel.refreshUsbAndLocalIp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OpenPrintAppShell(
    vm: OpenPrintViewModel,
    isArabic: Boolean
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            vm.importUri(uri)
            selectedTab = 0
        }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = when (selectedTab) {
                            0 -> "OpenPrint"
                            1 -> if (isArabic) "الطابعات والاكتشاف" else "Printers & Discovery"
                            2 -> if (isArabic) "إعداد الواي فاي السهل" else "Easy Wi-Fi Setup"
                            else -> if (isArabic) "السجل والتشخيص" else "History & Diagnostics"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Print, contentDescription = null) },
                    label = { Text(if (isArabic) "طباعة" else "Print") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = {
                        vm.refreshUsbAndLocalIp()
                        selectedTab = 1
                    },
                    icon = { Icon(Icons.Default.Wifi, contentDescription = null) },
                    label = { Text(if (isArabic) "الطابعات" else "Printers") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Router, contentDescription = null) },
                    label = { Text(if (isArabic) "إعداد Wi-Fi" else "Wi-Fi Setup") }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Build, contentDescription = null) },
                    label = { Text(if (isArabic) "التشخيص" else "Diagnostics") }
                )
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            when (selectedTab) {
                0 -> HomePrintScreen(
                    vm = vm,
                    isArabic = isArabic,
                    onPickFile = {
                        filePicker.launch(arrayOf("application/pdf", "image/*", "text/plain"))
                    },
                    onGoToPrinters = { selectedTab = 1 },
                    onGoToWifiSetup = { selectedTab = 2 }
                )
                1 -> PrintersScreen(
                    vm = vm,
                    isArabic = isArabic,
                    onPrinterSelectedAndBack = { selectedTab = 0 },
                    onOpenWifiSetup = { selectedTab = 2 }
                )
                2 -> WifiSetupScreen(
                    isArabic = isArabic,
                    onStartAutoScan = {
                        selectedTab = 1
                        vm.startNetworkScan()
                    }
                )
                3 -> HistoryDiagnosticsScreen(
                    vm = vm,
                    isArabic = isArabic
                )
            }
        }
    }
}
