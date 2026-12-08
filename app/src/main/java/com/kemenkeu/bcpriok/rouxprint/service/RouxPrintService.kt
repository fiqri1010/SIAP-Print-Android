package com.kemenkeu.bcpriok.rouxprint.service

import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrinterCapabilitiesInfo
import android.print.PrinterId
import android.print.PrinterInfo
import android.printservice.PrintJob
import android.printservice.PrintService
import android.printservice.PrinterDiscoverySession
import com.kemenkeu.bcpriok.rouxprint.data.ConfigRepository
import com.kemenkeu.bcpriok.rouxprint.network.RouxPrintApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Android System PrintService resmi untuk Roux Print Service.
 * Menghubungkan dialog Cetak bawaan Android (dari aplikasi apa saja) ke SIAP-Print-Tailscale di PC.
 */
class RouxPrintService : PrintService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val apiClient = RouxPrintApiClient()
    private val activeJobs = ConcurrentHashMap<String, Job>()

    override fun onCreatePrinterDiscoverySession(): PrinterDiscoverySession {
        return RouxPrinterDiscoverySession(this, ConfigRepository(this), apiClient, serviceScope, mainHandler)
    }

    override fun onPrintJobQueued(printJob: PrintJob) {
        val jobKey = printJob.id.toString()
        val config = ConfigRepository(this).load()
        val info = printJob.info
        val printerName = info.printerId?.localId?.takeIf { it.isNotBlank() && it != PLACEHOLDER_ID }
            ?: config.printerName
        val label = info.label?.takeIf { it.isNotBlank() } ?: "Dokumen_Android.pdf"
        val filename = if (label.endsWith(".pdf", ignoreCase = true)) label else "$label.pdf"
        val copies = info.copies.coerceIn(1, 20)
        val paperSize = mapMediaSize(info.attributes.mediaSize)
        val pagesParam = mapPageRanges(info.pages)

        if (!printJob.start()) {
            return
        }

        // Salin PDF dari ParcelFileDescriptor sebelum memproses di coroutine IO
        val fd = printJob.document.data
        if (fd == null) {
            printJob.fail("Dokumen PDF tidak tersedia dari sistem Android.")
            return
        }

        val job = serviceScope.launch {
            try {
                val pdfBytes = ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
                if (pdfBytes.isEmpty()) {
                    mainHandler.post { printJob.fail("Berkas PDF kosong.") }
                    return@launch
                }

                var lastError = ""
                for (copyIndex in 1..copies) {
                    val copyName = if (copies > 1) "${filename.removeSuffix(".pdf")}_salinan${copyIndex}.pdf" else filename
                    val result = apiClient.printPdf(
                        config = config,
                        pdfBytes = pdfBytes,
                        filename = copyName,
                        printerName = printerName,
                        paperSize = paperSize,
                        pages = pagesParam,
                        printedBy = config.effectiveUserName()
                    )
                    if (!result.success) {
                        lastError = result.message
                        break
                    }
                }

                mainHandler.post {
                    if (lastError.isBlank()) {
                        printJob.complete()
                    } else {
                        printJob.fail(lastError)
                    }
                }
            } catch (e: Exception) {
                mainHandler.post {
                    printJob.fail("Gagal mencetak: ${e.localizedMessage ?: "kesalahan tak terduga"}")
                }
            } finally {
                activeJobs.remove(jobKey)
            }
        }
        activeJobs[jobKey] = job
    }

    override fun onRequestCancelPrintJob(printJob: PrintJob) {
        val jobKey = printJob.id.toString()
        activeJobs.remove(jobKey)?.cancel()
        printJob.cancel()
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    companion object {
        internal const val PLACEHOLDER_ID = "__roux_unconfigured__"

        internal fun mapMediaSize(mediaSize: PrintAttributes.MediaSize?): String? {
            if (mediaSize == null) return "A4"
            return when (mediaSize.id) {
                PrintAttributes.MediaSize.ISO_A4.id -> "A4"
                "ROUX_F4_FOLIO", PrintAttributes.MediaSize.NA_FOOLSCAP.id -> "F4"
                PrintAttributes.MediaSize.NA_LETTER.id -> "Letter"
                PrintAttributes.MediaSize.NA_LEGAL.id -> "Legal"
                else -> "A4"
            }
        }

        internal fun mapPageRanges(ranges: Array<PageRange>?): String? {
            if (ranges == null || ranges.isEmpty()) return null
            if (ranges.any { it == PageRange.ALL_PAGES }) return null
            val parts = ranges.mapNotNull { r ->
                val start = r.start + 1
                val end = r.end + 1
                when {
                    start <= 0 || end < start -> null
                    start == end -> "$start"
                    else -> "$start-$end"
                }
            }
            return parts.takeIf { it.isNotEmpty() }?.joinToString(",")
        }
    }
}

private class RouxPrinterDiscoverySession(
    private val service: PrintService,
    private val repo: ConfigRepository,
    private val apiClient: RouxPrintApiClient,
    private val scope: CoroutineScope,
    private val mainHandler: Handler
) : PrinterDiscoverySession() {

    private var discoveryJob: Job? = null

    override fun onStartPrinterDiscovery(priorityList: List<PrinterId>) {
        discoveryJob?.cancel()
        discoveryJob = scope.launch {
            val config = repo.load()
            val probe = apiClient.probeServer(config)

            val discovered = if (probe.online && probe.printers.isNotEmpty()) {
                val sorted = probe.printers.sortedByDescending { p ->
                    p.name.equals(config.printerName, ignoreCase = true) ||
                        p.name.equals(probe.selectedPrinter, ignoreCase = true) ||
                        p.isDefault
                }
                sorted.map { remote ->
                    val pid = service.generatePrinterId(remote.name)
                    val status = when {
                        remote.isOffline -> PrinterInfo.STATUS_UNAVAILABLE
                        remote.status.equals("aktif", ignoreCase = true) -> PrinterInfo.STATUS_BUSY
                        else -> PrinterInfo.STATUS_IDLE
                    }
                    val desc = buildString {
                        if (probe.hostname.isNotBlank()) append("${probe.hostname} • ")
                        append(remote.statusDescription.ifBlank { "Siap mencetak" })
                    }
                    PrinterInfo.Builder(pid, remote.name, status)
                        .setDescription(desc)
                        .setCapabilities(buildCapabilities(pid))
                        .build()
                }
            } else if (config.printerName.isNotBlank()) {
                val pid = service.generatePrinterId(config.printerName)
                listOf(
                    PrinterInfo.Builder(pid, config.printerName, PrinterInfo.STATUS_UNAVAILABLE)
                        .setDescription("PC SIAP Print belum terjangkau — buka Roux Print Service untuk cek koneksi")
                        .setCapabilities(buildCapabilities(pid))
                        .build()
                )
            } else {
                val pid = service.generatePrinterId(RouxPrintService.PLACEHOLDER_ID)
                listOf(
                    PrinterInfo.Builder(pid, "Roux Print (Belum Diatur)", PrinterInfo.STATUS_UNAVAILABLE)
                        .setDescription("Buka aplikasi Roux Print Service lalu pindai QR dari PC")
                        .setCapabilities(buildCapabilities(pid))
                        .build()
                )
            }

            mainHandler.post {
                if (!isDestroyed) {
                    addPrinters(discovered)
                }
            }
        }
    }

    override fun onStopPrinterDiscovery() {
        discoveryJob?.cancel()
    }

    override fun onValidatePrinters(printerIds: List<PrinterId>) {
        // Refresh dilakukan saat onStartPrinterStateTracking / onStartPrinterDiscovery
    }

    override fun onStartPrinterStateTracking(printerId: PrinterId) {
        onStartPrinterDiscovery(listOf(printerId))
    }

    override fun onStopPrinterStateTracking(printerId: PrinterId) = Unit

    override fun onDestroy() {
        discoveryJob?.cancel()
    }

    private fun buildCapabilities(printerId: PrinterId): PrinterCapabilitiesInfo {
        val f4Media = PrintAttributes.MediaSize(
            "ROUX_F4_FOLIO",
            "F4 / Folio (215 × 330 mm)",
            8465,
            12992
        )
        return PrinterCapabilitiesInfo.Builder(printerId)
            .addMediaSize(PrintAttributes.MediaSize.ISO_A4, true)
            .addMediaSize(f4Media, false)
            .addMediaSize(PrintAttributes.MediaSize.NA_LETTER, false)
            .addMediaSize(PrintAttributes.MediaSize.NA_LEGAL, false)
            .addResolution(PrintAttributes.Resolution("roux-300", "300 DPI (Standar)", 300, 300), true)
            .addResolution(PrintAttributes.Resolution("roux-600", "600 DPI (Tinggi)", 600, 600), false)
            .setColorModes(
                PrintAttributes.COLOR_MODE_COLOR or PrintAttributes.COLOR_MODE_MONOCHROME,
                PrintAttributes.COLOR_MODE_COLOR
            )
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .build()
    }
}
