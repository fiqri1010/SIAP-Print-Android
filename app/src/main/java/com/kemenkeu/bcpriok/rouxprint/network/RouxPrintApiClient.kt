package com.kemenkeu.bcpriok.rouxprint.network

import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class RemotePrinterInfo(
    val name: String,
    val isDefault: Boolean = false,
    val status: String = "idle",
    val statusDescription: String = "Siap mencetak",
    val isOffline: Boolean = false
)

data class ServerProbeResult(
    val online: Boolean,
    val baseUrl: String = "",
    val modeUsed: PrinterConnectionMode = PrinterConnectionMode.AUTO,
    val hostname: String = "",
    val serverVersion: String = "",
    val selectedPrinter: String = "",
    val printers: List<RemotePrinterInfo> = emptyList(),
    val errorMessage: String = ""
)

data class PrintHistoryItem(
    val time: String,
    val user: String,
    val filename: String,
    val printer: String,
    val pages: Int,
    val status: String,
    val message: String
)

data class PrintResult(
    val success: Boolean,
    val message: String,
    val jobId: String = "",
    val printer: String = "",
    val pages: Int = 0
)

class RouxPrintApiClient {
    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .writeTimeout(4, TimeUnit.SECONDS)
        .build()

    private val printClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private data class HttpTextResponse(
        val code: Int,
        val isSuccessful: Boolean,
        val body: String
    )

    private suspend fun OkHttpClient.executeText(request: Request): HttpTextResponse =
        suspendCancellableCoroutine { cont ->
            val call = newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) {
                        cont.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        val result = try {
                            HttpTextResponse(
                                code = resp.code,
                                isSuccessful = resp.isSuccessful,
                                body = resp.body?.string().orEmpty()
                            )
                        } catch (e: Exception) {
                            if (cont.isActive) {
                                cont.resumeWithException(e)
                            }
                            return
                        }
                        if (cont.isActive) {
                            cont.resume(result)
                        }
                    }
                }
            })
        }

    suspend fun probeServer(config: PrinterConnectionConfig): ServerProbeResult = withContext(Dispatchers.IO) {
        val candidates = config.candidateBaseUrls()
        if (candidates.isEmpty()) {
            return@withContext ServerProbeResult(
                online = false,
                errorMessage = "Belum ada alamat PC yang diatur. Silakan pindai QR dari SIAP Print di PC."
            )
        }

        if (candidates.size == 1) {
            val (mode, baseUrl) = candidates[0]
            val single = probeSingleCandidate(mode, baseUrl, config)
            return@withContext if (single.online) {
                single
            } else {
                ServerProbeResult(
                    online = false,
                    errorMessage = "PC SIAP Print tidak merespons (${single.errorMessage})"
                )
            }
        }

        coroutineScope {
            val channel = Channel<ServerProbeResult>(candidates.size)
            val jobs = candidates.map { (mode, baseUrl) ->
                launch {
                    val result = probeSingleCandidate(mode, baseUrl, config)
                    channel.trySend(result)
                }
            }

            val errors = mutableListOf<String>()
            try {
                repeat(candidates.size) {
                    val res = channel.receive()
                    if (res.online) {
                        jobs.forEach { it.cancel() }
                        return@coroutineScope res
                    }
                    if (res.errorMessage.isNotBlank()) {
                        errors += res.errorMessage
                    }
                }
            } finally {
                jobs.forEach { it.cancel() }
                channel.close()
            }

            ServerProbeResult(
                online = false,
                errorMessage = "PC SIAP Print tidak merespons (${errors.joinToString("; ")})"
            )
        }
    }

    private suspend fun probeSingleCandidate(
        mode: PrinterConnectionMode,
        baseUrl: String,
        config: PrinterConnectionConfig
    ): ServerProbeResult {
        return try {
            val infoReq = Request.Builder().url("$baseUrl/info").get().build()
            val resp = probeClient.executeText(infoReq)
            if (!resp.isSuccessful) {
                return ServerProbeResult(
                    online = false,
                    errorMessage = "${mode.label}: HTTP ${resp.code}"
                )
            }

            val obj = JSONObject(resp.body)
            val hostname = obj.optString("hostname", config.hostname)
            val version = obj.optString("version", "")
            val selectedPrinter = obj.optString("selectedPrinter").takeIf { it.isNotBlank() }
                ?: obj.optString("selected_printer").takeIf { it.isNotBlank() }
                ?: obj.optString("printer").takeIf { it.isNotBlank() }
                ?: config.printerName
            val printers = fetchPrintersInternal(baseUrl)

            ServerProbeResult(
                online = true,
                baseUrl = baseUrl,
                modeUsed = mode,
                hostname = hostname,
                serverVersion = version,
                selectedPrinter = selectedPrinter,
                printers = printers
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ServerProbeResult(
                online = false,
                errorMessage = "${mode.label}: ${e.localizedMessage ?: "tidak dapat dijangkau"}"
            )
        }
    }

    private suspend fun fetchPrintersInternal(baseUrl: String): List<RemotePrinterInfo> {
        return try {
            val req = Request.Builder().url("$baseUrl/printers").get().build()
            val resp = probeClient.executeText(req)
            if (!resp.isSuccessful) return emptyList()
            parsePrintersJson(resp.body)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parsePrintersJson(body: String): List<RemotePrinterInfo> {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return emptyList()

        val arr = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> {
                val root = JSONObject(trimmed)
                root.optJSONArray("printers") ?: root.optJSONArray("data") ?: return emptyList()
            }
            else -> return emptyList()
        }

        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name", "").trim()
                if (name.isNotEmpty()) {
                    val isDefault = if (o.has("is_default")) o.optBoolean("is_default", false) else o.optBoolean("isDefault", false)
                    val statusDesc = o.optString("status_description").takeIf { it.isNotBlank() }
                        ?: o.optString("statusDescription").takeIf { it.isNotBlank() }
                        ?: "Siap mencetak"
                    val isOffline = if (o.has("is_offline")) o.optBoolean("is_offline", false) else o.optBoolean("isOffline", false)
                    add(
                        RemotePrinterInfo(
                            name = name,
                            isDefault = isDefault,
                            status = o.optString("status", "idle"),
                            statusDescription = statusDesc,
                            isOffline = isOffline
                        )
                    )
                }
            }
        }
    }

    suspend fun fetchHistory(baseUrl: String): List<PrintHistoryItem> = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank()) return@withContext emptyList()
        try {
            val req = Request.Builder().url("$baseUrl/history").get().build()
            probeClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val arr = JSONArray(resp.body?.string().orEmpty())
                buildList {
                    val limit = minOf(arr.length(), 15)
                    for (i in 0 until limit) {
                        val o = arr.optJSONObject(i) ?: continue
                        add(
                            PrintHistoryItem(
                                time = o.optString("time", ""),
                                user = o.optString("user", ""),
                                filename = o.optString("filename", "Dokumen"),
                                printer = o.optString("printer", ""),
                                pages = o.optInt("pages", 1),
                                status = o.optString("status", "SUKSES"),
                                message = o.optString("message", "")
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun printPdf(
        config: PrinterConnectionConfig,
        pdfBytes: ByteArray,
        filename: String,
        printerName: String?,
        paperSize: String?,
        pages: String?,
        printedBy: String?,
        forcePrint: Boolean = false
    ): PrintResult = withContext(Dispatchers.IO) {
        val probe = probeServer(config)
        if (!probe.online || probe.baseUrl.isBlank()) {
            return@withContext PrintResult(false, probe.errorMessage.ifBlank { "Server SIAP Print offline" })
        }

        val payload = JSONObject().apply {
            val targetPrinter = printerName?.takeIf { it.isNotBlank() }
                ?: config.printerName.takeIf { it.isNotBlank() }
                ?: probe.selectedPrinter
            if (targetPrinter.isNotBlank()) put("printerName", targetPrinter)
            put("filename", filename.ifBlank { "Roux_Document.pdf" })
            put("pdfBase64", Base64.encodeToString(pdfBytes, Base64.NO_WRAP))
            if (!paperSize.isNullOrBlank()) put("paperSize", paperSize)
            if (!pages.isNullOrBlank()) put("pages", pages)
            if (!printedBy.isNullOrBlank()) put("printedBy", printedBy)
            put("forcePrint", forcePrint)
        }

        try {
            val reqBody = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val req = Request.Builder()
                .url("${probe.baseUrl}/print-pdf")
                .post(reqBody)
                .build()

            printClient.newCall(req).execute().use { resp ->
                val respStr = resp.body?.string().orEmpty()
                val obj = runCatching { JSONObject(respStr) }.getOrNull()
                if (resp.isSuccessful && obj != null && obj.optBoolean("success", false)) {
                    PrintResult(
                        success = true,
                        message = obj.optString("message", "Dokumen berhasil dikirim ke printer"),
                        jobId = obj.optString("job_id", ""),
                        printer = obj.optString("printer", ""),
                        pages = obj.optInt("pages", 1)
                    )
                } else {
                    val err = obj?.optString("error")?.takeIf { it.isNotBlank() }
                        ?: obj?.optString("message")?.takeIf { it.isNotBlank() }
                        ?: "HTTP ${resp.code}"
                    PrintResult(false, err)
                }
            }
        } catch (e: Exception) {
            PrintResult(false, "Gagal mengirim dokumen: ${e.localizedMessage ?: "kesalahan jaringan"}")
        }
    }
}
