package com.kemenkeu.bcpriok.rouxprint.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.kemenkeu.bcpriok.rouxprint.BuildConfig
import com.kemenkeu.bcpriok.rouxprint.data.ConfigRepository
import com.kemenkeu.bcpriok.rouxprint.network.PrintHistoryItem
import com.kemenkeu.bcpriok.rouxprint.network.PrinterConnectionConfig
import com.kemenkeu.bcpriok.rouxprint.network.PrinterConnectionMode
import com.kemenkeu.bcpriok.rouxprint.network.RemotePrinterInfo
import com.kemenkeu.bcpriok.rouxprint.network.RouxPrintApiClient
import com.kemenkeu.bcpriok.rouxprint.network.ServerProbeResult
import com.kemenkeu.bcpriok.rouxprint.update.AppUpdateCheckResult
import com.kemenkeu.bcpriok.rouxprint.update.AppUpdater
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RouxTheme {
                RouxDashboardScreen()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RouxDashboardScreen() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val repo = remember { ConfigRepository(context) }
    val apiClient = remember { RouxPrintApiClient() }
    val updater = remember { AppUpdater() }

    val initial = remember { repo.load() }
    var mode by remember { mutableStateOf(initial.mode) }
    var funnelUrl by remember { mutableStateOf(initial.funnelUrl) }
    var tailscaleIp by remember { mutableStateOf(initial.tailscaleIp) }
    var lanIp by remember { mutableStateOf(initial.lanIp) }
    var portText by remember { mutableStateOf(initial.port.toString()) }
    var printerName by remember { mutableStateOf(initial.printerName) }
    var hostname by remember { mutableStateOf(initial.hostname) }
    var userName by remember { mutableStateOf(initial.userName) }

    var probeResult by remember { mutableStateOf<ServerProbeResult?>(null) }
    var printers by remember { mutableStateOf<List<RemotePrinterInfo>>(emptyList()) }
    var history by remember { mutableStateOf<List<PrintHistoryItem>>(emptyList()) }
    var isTesting by remember { mutableStateOf(false) }
    var isTestPrinting by remember { mutableStateOf(false) }

    var showQrScanner by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var updateCheck by remember { mutableStateOf<AppUpdateCheckResult?>(null) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var isDownloadingApk by remember { mutableStateOf(false) }
    var downloadPercent by remember { mutableIntStateOf(0) }
    var downloadStatus by remember { mutableStateOf("") }

    fun currentConfig(): PrinterConnectionConfig {
        return PrinterConnectionConfig(
            mode = mode,
            funnelUrl = funnelUrl.trim(),
            tailscaleIp = tailscaleIp.trim(),
            lanIp = lanIp.trim(),
            port = portText.trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: PrinterConnectionConfig.DEFAULT_PORT,
            printerName = printerName.trim(),
            hostname = hostname.trim(),
            userName = userName.trim()
        )
    }

    fun runProbeAndHistory(cfg: PrinterConnectionConfig) {
        scope.launch {
            isTesting = true
            val res = apiClient.probeServer(cfg)
            probeResult = res
            if (res.online) {
                printers = res.printers
                if (res.hostname.isNotBlank()) hostname = res.hostname
                if (printerName.isBlank() && res.selectedPrinter.isNotBlank()) {
                    printerName = res.selectedPrinter
                }
                repo.save(currentConfig())
                history = apiClient.fetchHistory(res.baseUrl)
            }
            isTesting = false
        }
    }

    fun applyParsedConfig(parsed: PrinterConnectionConfig, sourceLabel: String) {
        mode = parsed.mode
        if (parsed.funnelUrl.isNotBlank()) funnelUrl = parsed.funnelUrl
        if (parsed.tailscaleIp.isNotBlank()) tailscaleIp = parsed.tailscaleIp
        if (parsed.lanIp.isNotBlank()) lanIp = parsed.lanIp
        portText = parsed.port.toString()
        if (parsed.printerName.isNotBlank()) printerName = parsed.printerName
        if (parsed.hostname.isNotBlank()) hostname = parsed.hostname

        val saved = currentConfig()
        repo.save(saved)
        val pcLabel = saved.hostname.ifBlank { "PC SIAP Print" }
        Toast.makeText(context, "Pengaturan dari $pcLabel ($sourceLabel) berhasil disalin", Toast.LENGTH_SHORT).show()
        runProbeAndHistory(saved)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showQrScanner = true
        } else {
            Toast.makeText(context, "Izin kamera diperlukan untuk memindai QR Code", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        if (initial.hasAnyEndpoint()) {
            runProbeAndHistory(initial)
        }
        // Cek update diam-diam saat startup
        val upd = updater.checkForUpdate()
        if (upd.success) {
            updateCheck = upd
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(RouxColors.Canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Header (Clean warm-white bar with subtle Roux identity, not all-red)
        Surface(
            color = RouxColors.Surface,
            shadowElevation = 0.dp
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(RouxColors.Primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Print,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Roux Print Service",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = RouxColors.Ink
                            )
                            Text(
                                text = "v${BuildConfig.VERSION_NAME} • Android System Printer",
                                fontSize = 12.sp,
                                color = RouxColors.InkMuted
                            )
                        }
                    }

                    val hasUpdate = updateCheck?.hasUpdate == true
                    Surface(
                        onClick = {
                            showUpdateDialog = true
                            if (updateCheck == null) {
                                scope.launch {
                                    isCheckingUpdate = true
                                    updateCheck = updater.checkForUpdate()
                                    isCheckingUpdate = false
                                }
                            }
                        },
                        shape = RoundedCornerShape(20.dp),
                        color = if (hasUpdate) RouxColors.PrimarySoft else RouxColors.SurfaceSubtle,
                        border = BorderStroke(
                            1.dp,
                            if (hasUpdate) RouxColors.Primary.copy(alpha = 0.35f) else RouxColors.Border
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.SystemUpdate,
                                contentDescription = "Update",
                                tint = if (hasUpdate) RouxColors.Primary else RouxColors.InkMuted,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = if (hasUpdate) "Update v${updateCheck?.release?.version}" else "Update",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (hasUpdate) RouxColors.Primary else RouxColors.Ink
                            )
                        }
                    }
                }
                HorizontalDivider(color = RouxColors.Border, thickness = 1.dp)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // CARD 1: Status & Aktivasi Layanan Cetak Android
            RouxCard(title = "STATUS & LAYANAN CETAK ANDROID") {
                val isOnline = probeResult?.online == true
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isTesting -> RouxColors.Warning
                                        isOnline -> RouxColors.Success
                                        else -> RouxColors.InkMuted
                                    }
                                )
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = when {
                                    isTesting -> "Memeriksa koneksi ke PC..."
                                    isOnline -> "Terhubung ke ${probeResult?.hostname?.ifBlank { "PC SIAP Print" }}"
                                    currentConfig().hasAnyEndpoint() -> "Belum terhubung ke PC"
                                    else -> "Belum terhubung — pindai QR dari PC"
                                },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = RouxColors.Ink
                            )
                            val subText = when {
                                isOnline -> "Via ${probeResult?.modeUsed?.label} • Printer: ${printerName.ifBlank { probeResult?.selectedPrinter ?: "-" }}"
                                probeResult != null && !probeResult!!.online -> probeResult!!.errorMessage
                                else -> "Aktifkan Roux Print Service di Pengaturan Cetak Android"
                            }
                            Text(
                                text = subText,
                                fontSize = 12.sp,
                                color = RouxColors.InkMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_PRINT_SETTINGS))
                        }.onFailure {
                            Toast.makeText(context, "Buka Pengaturan HP → Koneksi → Pencetakan", Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, RouxColors.Primary.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = RouxColors.PrimarySoft,
                        contentColor = RouxColors.PrimaryDark
                    ),
                    contentPadding = PaddingValues(vertical = 11.dp, horizontal = 14.dp)
                ) {
                    Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Aktifkan di Pengaturan Cetak Android",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // CARD 2: Koneksi Cepat via QR & Pengaturan Server PC
            RouxCard(title = "PENGATURAN SERVER PC (SIAP-PRINT-TAILSCALE)") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                showQrScanner = true
                            } else {
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        modifier = Modifier.weight(1.25f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RouxColors.Primary,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Scan QR dari PC", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                    }

                    OutlinedButton(
                        onClick = {
                            val clipText = clipboard.getText()?.text.orEmpty()
                            val parsed = PrinterConnectionConfig.parseQrConfigPayload(clipText, userName)
                            if (parsed != null) {
                                applyParsedConfig(parsed, "Clipboard")
                            } else {
                                Toast.makeText(context, "Clipboard tidak berisi JSON/alamat SIAP Print yang valid", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(0.95f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, RouxColors.Border),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = RouxColors.Ink),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) {
                        Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Tempel", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Mode selector
                Text("Jalur Koneksi", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = RouxColors.InkMuted)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(RouxColors.SurfaceSubtle)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    PrinterConnectionMode.entries.forEach { m ->
                        val selected = mode == m
                        Surface(
                            onClick = { mode = m },
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) RouxColors.Primary else Color.Transparent,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = m.label,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) Color.White else RouxColors.InkMuted,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                RouxTextField(
                    value = funnelUrl,
                    onValueChange = { funnelUrl = it },
                    label = "URL Tailscale Funnel (HTTPS)",
                    placeholder = "https://nama-pc.tailnet.ts.net"
                )
                Spacer(modifier = Modifier.height(8.dp))
                RouxTextField(
                    value = tailscaleIp,
                    onValueChange = { tailscaleIp = it },
                    label = "IP Tailscale PC",
                    placeholder = "100.x.x.x"
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(modifier = Modifier.weight(1.8f)) {
                        RouxTextField(
                            value = lanIp,
                            onValueChange = { lanIp = it },
                            label = "IP Lokal / Wi-Fi PC",
                            placeholder = "192.168.x.x"
                        )
                    }
                    Box(modifier = Modifier.weight(0.9f)) {
                        RouxTextField(
                            value = portText,
                            onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5) },
                            label = "Port",
                            placeholder = "1234",
                            keyboardType = KeyboardType.Number
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                RouxTextField(
                    value = userName,
                    onValueChange = { userName = it },
                    label = "Nama User (Tampil di Riwayat PC)",
                    placeholder = currentConfig().effectiveUserName()
                )

                if (printers.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Pilih Printer Default", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = RouxColors.InkMuted)
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        printers.forEach { p ->
                            val selected = printerName.equals(p.name, ignoreCase = true)
                            Surface(
                                onClick = {
                                    printerName = p.name
                                    repo.save(currentConfig())
                                },
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) RouxColors.PrimarySoft else RouxColors.SurfaceSubtle,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) RouxColors.Primary else RouxColors.Border
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (selected) {
                                        Icon(
                                            Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = RouxColors.Primary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    Text(
                                        text = p.name,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) RouxColors.PrimaryDark else RouxColors.Ink
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val cfg = currentConfig()
                            repo.save(cfg)
                            Toast.makeText(context, "Pengaturan disimpan", Toast.LENGTH_SHORT).show()
                            runProbeAndHistory(cfg)
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RouxColors.Ink,
                            contentColor = Color.White
                        )
                    ) {
                        if (isTesting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Simpan & Uji", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            val cfg = currentConfig()
                            repo.save(cfg)
                            scope.launch {
                                isTestPrinting = true
                                val pdf = generateTestPdfBytes(cfg.effectiveUserName(), cfg.hostname)
                                val res = apiClient.printPdf(
                                    config = cfg,
                                    pdfBytes = pdf,
                                    filename = "Roux_Test_Print.pdf",
                                    printerName = cfg.printerName,
                                    paperSize = "A4",
                                    pages = null,
                                    printedBy = cfg.effectiveUserName()
                                )
                                isTestPrinting = false
                                Toast.makeText(
                                    context,
                                    if (res.success) "Test print terkirim: ${res.printer}" else "Gagal: ${res.message}",
                                    Toast.LENGTH_LONG
                                ).show()
                                if (res.success && probeResult?.baseUrl?.isNotBlank() == true) {
                                    history = apiClient.fetchHistory(probeResult!!.baseUrl)
                                }
                            }
                        },
                        enabled = !isTestPrinting && currentConfig().hasAnyEndpoint(),
                        modifier = Modifier.weight(0.95f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, RouxColors.Border),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = RouxColors.Primary)
                    ) {
                        if (isTestPrinting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = RouxColors.Primary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Test Print", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // CARD 3: Riwayat Cetak PC Terbaru
            if (history.isNotEmpty()) {
                RouxCard(title = "RIWAYAT CETAK PC TERBARU") {
                    history.take(6).forEachIndexed { idx, item ->
                        if (idx > 0) {
                            HorizontalDivider(
                                color = RouxColors.Border.copy(alpha = 0.7f),
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.filename,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = RouxColors.Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val meta = buildString {
                                    if (item.user.isNotBlank()) append("${item.user} • ")
                                    append(item.time)
                                    append(" • ${item.pages} hal")
                                }
                                Text(
                                    text = meta,
                                    fontSize = 11.5.sp,
                                    color = RouxColors.InkMuted
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            val ok = item.status.equals("SUKSES", ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (ok) RouxColors.SuccessSoft else RouxColors.DangerSoft
                            ) {
                                Text(
                                    text = item.status,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (ok) RouxColors.Success else RouxColors.Danger,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (showQrScanner) {
        QrScannerDialog(
            onScanned = { raw ->
                showQrScanner = false
                val parsed = PrinterConnectionConfig.parseQrConfigPayload(raw, userName)
                if (parsed != null) {
                    applyParsedConfig(parsed, "QR Code")
                } else {
                    Toast.makeText(context, "QR Code bukan konfigurasi SIAP Print yang valid", Toast.LENGTH_LONG).show()
                }
            },
            onDismiss = { showQrScanner = false }
        )
    }

    if (showUpdateDialog) {
        AlertDialog(
            onDismissRequest = { if (!isDownloadingApk) showUpdateDialog = false },
            containerColor = RouxColors.Surface,
            title = {
                Text(
                    text = "Pembaruan Roux Print Service",
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = RouxColors.Ink
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Versi terpasang: v${BuildConfig.VERSION_NAME}",
                        fontSize = 12.5.sp,
                        color = RouxColors.InkMuted
                    )
                    when {
                        isCheckingUpdate -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = RouxColors.Primary,
                                    strokeWidth = 2.dp
                                )
                                Text("Memeriksa rilis terbaru di GitHub...", fontSize = 13.sp)
                            }
                        }
                        updateCheck == null || !updateCheck!!.success -> {
                            Text(
                                text = updateCheck?.errorMessage?.ifBlank { "Gagal memeriksa pembaruan." }
                                    ?: "Gagal memeriksa pembaruan.",
                                fontSize = 13.sp,
                                color = RouxColors.Danger
                            )
                        }
                        updateCheck!!.hasUpdate && updateCheck!!.release != null -> {
                            val rel = updateCheck!!.release!!
                            Text(
                                text = "Tersedia versi baru: ${rel.tagName}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = RouxColors.Primary
                            )
                            if (rel.releaseNotes.isNotBlank()) {
                                Text(
                                    text = rel.releaseNotes.replace("**", "").replace("#", "").trim(),
                                    fontSize = 12.5.sp,
                                    color = RouxColors.Ink,
                                    maxLines = 8,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        else -> {
                            Text(
                                text = "Aplikasi sudah versi terbaru (${updateCheck?.release?.tagName ?: "v${BuildConfig.VERSION_NAME}"}).",
                                fontSize = 13.5.sp,
                                color = RouxColors.Success,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    if (isDownloadingApk) {
                        Spacer(modifier = Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { downloadPercent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                            color = RouxColors.Primary,
                            trackColor = RouxColors.PrimarySoft
                        )
                        Text(downloadStatus, fontSize = 12.sp, color = RouxColors.InkMuted)
                    }
                }
            },
            confirmButton = {
                val rel = updateCheck?.release
                if (updateCheck?.hasUpdate == true && rel != null && !isDownloadingApk) {
                    Button(
                        onClick = {
                            scope.launch {
                                isDownloadingApk = true
                                downloadPercent = 0
                                downloadStatus = "Mengunduh ${rel.apkName}..."
                                try {
                                    val file = updater.downloadApk(context, rel) { dl, tot, pct ->
                                        downloadPercent = pct
                                        val dlMb = dl / (1024.0 * 1024.0)
                                        val totMb = tot / (1024.0 * 1024.0)
                                        downloadStatus = if (tot > 0) {
                                            String.format(Locale.US, "Mengunduh %.1f / %.1f MB (%d%%)", dlMb, totMb, pct)
                                        } else {
                                            String.format(Locale.US, "Mengunduh %.1f MB...", dlMb)
                                        }
                                    }
                                    isDownloadingApk = false
                                    showUpdateDialog = false
                                    updater.installApk(context, file)
                                } catch (e: Exception) {
                                    isDownloadingApk = false
                                    Toast.makeText(
                                        context,
                                        "Gagal mengunduh update: ${e.localizedMessage}",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = RouxColors.Primary)
                    ) {
                        Text("Unduh & Pasang")
                    }
                } else if (!isDownloadingApk) {
                    TextButton(
                        onClick = {
                            scope.launch {
                                isCheckingUpdate = true
                                updateCheck = updater.checkForUpdate()
                                isCheckingUpdate = false
                            }
                        }
                    ) {
                        Text("Cek Ulang", color = RouxColors.Primary)
                    }
                }
            },
            dismissButton = {
                if (!isDownloadingApk) {
                    TextButton(onClick = { showUpdateDialog = false }) {
                        Text("Tutup", color = RouxColors.InkMuted)
                    }
                }
            }
        )
    }
}

@Composable
private fun RouxCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = RouxColors.Surface,
        border = BorderStroke(1.dp, RouxColors.Border)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
                color = RouxColors.InkMuted
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun RouxTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Uri
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 12.sp) },
        placeholder = { Text(placeholder, fontSize = 13.sp, color = RouxColors.InkMuted.copy(alpha = 0.65f)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = RouxColors.Primary,
            unfocusedBorderColor = RouxColors.Border,
            focusedLabelColor = RouxColors.Primary,
            cursorColor = RouxColors.Primary,
            focusedContainerColor = RouxColors.Surface,
            unfocusedContainerColor = RouxColors.SurfaceSubtle.copy(alpha = 0.5f)
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

private fun generateTestPdfBytes(userName: String, hostname: String): ByteArray {
    val doc = PdfDocument()
    val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create() // A4 72dpi
    val page = doc.startPage(pageInfo)
    val canvas = page.canvas

    val titlePaint = Paint().apply {
        color = AndroidColor.rgb(155, 35, 53) // Roux Crimson
        textSize = 22f
        isFakeBoldText = true
    }
    val bodyPaint = Paint().apply {
        color = AndroidColor.rgb(28, 25, 23)
        textSize = 13f
    }
    val timeStr = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date())

    canvas.drawText("Roux Print Service — Halaman Uji Cetak", 56f, 96f, titlePaint)
    canvas.drawText("Versi Aplikasi : v${BuildConfig.VERSION_NAME}", 56f, 136f, bodyPaint)
    canvas.drawText("Perangkat/User : $userName", 56f, 158f, bodyPaint)
    canvas.drawText("Server PC      : ${hostname.ifBlank { "SIAP-Print-Tailscale" }}", 56f, 180f, bodyPaint)
    canvas.drawText("Waktu Cetak    : $timeStr", 56f, 202f, bodyPaint)
    canvas.drawText("Status         : Koneksi Android Print Service berjalan normal.", 56f, 240f, bodyPaint)

    doc.finishPage(page)
    val out = ByteArrayOutputStream()
    doc.writeTo(out)
    doc.close()
    return out.toByteArray()
}
