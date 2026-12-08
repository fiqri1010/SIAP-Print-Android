package com.kemenkeu.bcpriok.rouxprint.service

import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrinterCapabilitiesInfo
import android.print.PrinterId
import android.print.PrinterInfo
import android.printservice.PrintJob
import android.printservice.PrintService
import android.printservice.PrinterDiscoverySession
import android.util.Log
import com.kemenkeu.bcpriok.rouxprint.data.ConfigRepository
import com.kemenkeu.bcpriok.rouxprint.network.PrinterConnectionConfig
import com.kemenkeu.bcpriok.rouxprint.network.RouxPrintApiClient
import com.kemenkeu.bcpriok.rouxprint.network.ServerProbeResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Android System PrintService resmi untuk Roux Print Service.
 * Menghubungkan dialog Cetak bawaan Android (dari aplikasi apa saja) ke SIAP-Print-Tailscale di PC.
 */
class RouxPrintService : PrintService() {
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Unhandled error in RouxPrintService coroutine", throwable)
    }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val apiClient = RouxPrintApiClient()
    private val activeJobs = ConcurrentHashMap<String, Job>()

    override fun onCreatePrinterDiscoverySession(): PrinterDiscoverySession {
        lateinit var session: RouxPrinterDiscoverySession
        session = RouxPrinterDiscoverySession(
            service = this,
            repo = ConfigRepository(this),
            apiClient = apiClient,
            scope = serviceScope,
            mainHandler = mainHandler,
            onSessionDestroyed = { destroyed -> activeSessions.remove(destroyed) }
        )
        activeSessions.add(session)
        return session
    }

    override fun onPrintJobQueued(printJob: PrintJob) {
        val jobKey = printJob.id?.toString() ?: System.nanoTime().toString()
        val config = ConfigRepository(this).load()
        val info = printJob.info
        val printerName = info.printerId?.localId?.takeIf { it.isNotBlank() && it != PLACEHOLDER_ID }
            ?: config.printerName
        val label = info.label?.takeIf { it.isNotBlank() } ?: "Dokumen_Android.pdf"
        val filename = if (label.endsWith(".pdf", ignoreCase = true)) label else "$label.pdf"
        val copies = info.copies.coerceIn(1, 20)
        val paperSize = mapMediaSize(info.attributes?.mediaSize)
        val pagesParam = mapPageRanges(info.pages)

        if (!printJob.start()) {
            return
        }

        // Salin PDF dari ParcelFileDescriptor sebelum memproses di coroutine IO
        val fd = printJob.document.data
        if (fd == null) {
            runCatching {
                if (printJob.isStarted) {
                    printJob.fail("Dokumen PDF tidak tersedia dari sistem Android.")
                }
            }
            return
        }

        val job = serviceScope.launch {
            try {
                val pdfBytes = ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
                if (pdfBytes.isEmpty()) {
                    mainHandler.post {
                        runCatching {
                            if (printJob.isStarted) {
                                printJob.fail("Berkas PDF kosong.")
                            }
                        }
                    }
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
                    runCatching {
                        if (printJob.isStarted) {
                            if (lastError.isBlank()) {
                                printJob.complete()
                            } else {
                                printJob.fail(lastError)
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Gagal memproses antrean cetak", e)
                mainHandler.post {
                    runCatching {
                        if (printJob.isStarted) {
                            printJob.fail("Gagal mencetak: ${e.localizedMessage ?: "kesalahan tak terduga"}")
                        }
                    }
                }
            } finally {
                activeJobs.remove(jobKey)
            }
        }
        activeJobs[jobKey] = job
    }

    override fun onRequestCancelPrintJob(printJob: PrintJob) {
        val jobKey = printJob.id?.toString()
        if (jobKey != null) {
            activeJobs.remove(jobKey)?.cancel()
        }
        runCatching { printJob.cancel() }
    }

    override fun onDestroy() {
        super.onDestroy()
        activeJobs.clear()
        serviceScope.cancel()
    }

    internal data class DiscoveredPrinterSpec(
        val localId: String,
        val name: String,
        val status: Int,
        val description: String
    )

    companion object {
        private const val TAG = "RouxPrintService"
        internal const val PLACEHOLDER_ID = "__roux_unconfigured__"
        private val activeSessions = CopyOnWriteArraySet<RouxPrinterDiscoverySession>()

        fun notifyConfigChanged() {
            if (activeSessions.isEmpty()) return
            Handler(Looper.getMainLooper()).post {
                activeSessions.forEach { session ->
                    session.refreshFromConfigChange()
                }
            }
        }

        internal fun resolvePrinterSpecs(
            config: PrinterConnectionConfig,
            probe: ServerProbeResult
        ): List<DiscoveredPrinterSpec> {
            if (probe.online) {
                val uniquePrinters = probe.printers
                    .mapNotNull { remote ->
                        val cleanName = remote.name.trim()
                        if (cleanName.isEmpty()) null else remote.copy(name = cleanName)
                    }
                    .distinctBy { it.name.lowercase() }

                if (uniquePrinters.isNotEmpty()) {
                    val sorted = uniquePrinters.sortedByDescending { p ->
                        p.name.equals(config.printerName.trim(), ignoreCase = true) ||
                            p.name.equals(probe.selectedPrinter.trim(), ignoreCase = true) ||
                            p.isDefault
                    }
                    return sorted.map { remote ->
                        val status = when {
                            remote.isOffline -> PrinterInfo.STATUS_UNAVAILABLE
                            remote.status.equals("aktif", ignoreCase = true) -> PrinterInfo.STATUS_BUSY
                            else -> PrinterInfo.STATUS_IDLE
                        }
                        val desc = buildString {
                            if (probe.hostname.isNotBlank()) append("${probe.hostname} • ")
                            append(remote.statusDescription.ifBlank { "Siap mencetak" })
                        }
                        DiscoveredPrinterSpec(
                            localId = remote.name,
                            name = remote.name,
                            status = status,
                            description = desc
                        )
                    }
                }

                val fallbackName = probe.selectedPrinter.trim()
                    .ifBlank { config.printerName.trim() }
                    .ifBlank { "Roux Printer" }
                val desc = buildString {
                    if (probe.hostname.isNotBlank()) append("${probe.hostname} • ")
                    append("Siap mencetak")
                }
                return listOf(
                    DiscoveredPrinterSpec(
                        localId = fallbackName,
                        name = fallbackName,
                        status = PrinterInfo.STATUS_IDLE,
                        description = desc
                    )
                )
            }

            val configuredName = config.printerName.trim()
            if (configuredName.isNotBlank()) {
                return listOf(
                    DiscoveredPrinterSpec(
                        localId = configuredName,
                        name = configuredName,
                        status = PrinterInfo.STATUS_UNAVAILABLE,
                        description = "PC SIAP Print belum terjangkau — buka Roux Print Service untuk cek koneksi"
                    )
                )
            }

            return listOf(
                DiscoveredPrinterSpec(
                    localId = PLACEHOLDER_ID,
                    name = "Roux Print (Belum Diatur)",
                    status = PrinterInfo.STATUS_UNAVAILABLE,
                    description = "Buka aplikasi Roux Print Service lalu pindai QR dari PC"
                )
            )
        }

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
    private val mainHandler: Handler,
    private val onSessionDestroyed: (RouxPrinterDiscoverySession) -> Unit
) : PrinterDiscoverySession() {

    private var discoveryJob: Job? = null
    private var validationJob: Job? = null
    private val trackingJobs = mutableMapOf<PrinterId, Job>()

    @Volatile
    private var lastProbeResult: ServerProbeResult? = null
    @Volatile
    private var lastProbeTimestampMs: Long = 0L

    override fun onStartPrinterDiscovery(priorityList: List<PrinterId>) {
        if (printers.isEmpty() && !repo.load().hasAnyEndpoint()) {
            val specs = RouxPrintService.resolvePrinterSpecs(
                config = repo.load(),
                probe = ServerProbeResult(online = false)
            )
            publishSpecsOnMain(specs)
        }
        discoveryJob?.cancel()
        discoveryJob = launchProbeAndPublish(forceFresh = true)
    }

    override fun onStopPrinterDiscovery() {
        discoveryJob?.cancel()
        discoveryJob = null
    }

    override fun onValidatePrinters(printerIds: List<PrinterId>) {
        validationJob?.cancel()
        validationJob = launchProbeAndPublish(forceFresh = false)
    }

    override fun onStartPrinterStateTracking(printerId: PrinterId) {
        val existing = printers.firstOrNull { it.id == printerId }
        val cacheAge = SystemClock.elapsedRealtime() - lastProbeTimestampMs
        if (existing != null && existing.capabilities != null && lastProbeResult?.online == true && cacheAge in 0..PROBE_CACHE_TTL_MS) {
            runCatching { addPrinters(listOf(existing)) }
        }
        trackingJobs.remove(printerId)?.cancel()
        trackingJobs[printerId] = launchProbeAndPublish(forceFresh = false, trackedId = printerId)
    }

    override fun onStopPrinterStateTracking(printerId: PrinterId) {
        trackingJobs.remove(printerId)?.cancel()
    }

    fun refreshFromConfigChange() {
        if (isDestroyed) return
        lastProbeResult = null
        lastProbeTimestampMs = 0L
        discoveryJob?.cancel()
        discoveryJob = launchProbeAndPublish(forceFresh = true)
    }

    override fun onDestroy() {
        discoveryJob?.cancel()
        discoveryJob = null
        validationJob?.cancel()
        validationJob = null
        trackingJobs.values.forEach { it.cancel() }
        trackingJobs.clear()
        onSessionDestroyed(this)
    }

    private fun launchProbeAndPublish(
        forceFresh: Boolean,
        trackedId: PrinterId? = null
    ): Job {
        return scope.launch {
            val config = repo.load()
            try {
                val cached = lastProbeResult
                val cacheAge = SystemClock.elapsedRealtime() - lastProbeTimestampMs
                val probe = if (!forceFresh && cached?.online == true && cacheAge in 0..PROBE_CACHE_TTL_MS) {
                    cached
                } else {
                    apiClient.probeServer(config)
                }

                // Penting: resolvePrinterSpecs hanya mengolah data pure-Kotlin (tanpa call PrintService)
                val specs = RouxPrintService.resolvePrinterSpecs(config, probe)

                mainHandler.post {
                    if (!isDestroyed) {
                        if (probe.online) {
                            lastProbeResult = probe
                            lastProbeTimestampMs = SystemClock.elapsedRealtime()
                        } else {
                            lastProbeResult = null
                            lastProbeTimestampMs = 0L
                        }
                        publishSpecsOnMain(specs, trackedMissingId = trackedId)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error saat discovery printer", e)
                val fallbackSpecs = RouxPrintService.resolvePrinterSpecs(
                    config = config,
                    probe = ServerProbeResult(online = false, errorMessage = e.localizedMessage ?: "Error")
                )
                mainHandler.post {
                    if (!isDestroyed) {
                        lastProbeResult = null
                        lastProbeTimestampMs = 0L
                        publishSpecsOnMain(fallbackSpecs, trackedMissingId = trackedId)
                    }
                }
            }
        }
    }

    /**
     * WAJIB dipanggil hanya dari Main Thread (PrintService.generatePrinterId & addPrinters/removePrinters
     * melempar IllegalStateException jika dipanggil dari background thread).
     */
    private fun publishSpecsOnMain(
        specs: List<RouxPrintService.DiscoveredPrinterSpec>,
        trackedMissingId: PrinterId? = null
    ) {
        if (isDestroyed) return

        try {
            val discovered = specs.map { spec ->
                val pid = service.generatePrinterId(spec.localId)
                PrinterInfo.Builder(pid, spec.name, spec.status)
                    .setDescription(spec.description)
                    .setCapabilities(buildCapabilities(pid))
                    .build()
            }.toMutableList()

            if (trackedMissingId != null &&
                discovered.none { it.id == trackedMissingId } &&
                trackedMissingId.localId != RouxPrintService.PLACEHOLDER_ID
            ) {
                discovered.add(
                    PrinterInfo.Builder(
                        trackedMissingId,
                        trackedMissingId.localId,
                        PrinterInfo.STATUS_UNAVAILABLE
                    )
                        .setDescription("Printer tidak ditemukan di PC saat ini")
                        .setCapabilities(buildCapabilities(trackedMissingId))
                        .build()
                )
            }

            val validIds = discovered.map { it.id }.toSet()
            val staleIds = printers.map { it.id }.filter { it !in validIds }
            if (staleIds.isNotEmpty()) {
                removePrinters(staleIds)
            }
            if (discovered.isNotEmpty()) {
                addPrinters(discovered)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Gagal mempublikasikan daftar printer ke sistem Android", e)
        }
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

    companion object {
        private const val TAG = "RouxDiscoverySession"
        private const val PROBE_CACHE_TTL_MS = 3_000L
    }
}
