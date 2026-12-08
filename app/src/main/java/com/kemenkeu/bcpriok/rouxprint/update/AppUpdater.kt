package com.kemenkeu.bcpriok.rouxprint.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.kemenkeu.bcpriok.rouxprint.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class AppReleaseInfo(
    val tagName: String,
    val version: String,
    val title: String,
    val releaseNotes: String,
    val apkUrl: String,
    val apkName: String,
    val apkSize: Long
)

data class AppUpdateCheckResult(
    val success: Boolean,
    val hasUpdate: Boolean = false,
    val currentVersion: String = BuildConfig.VERSION_NAME,
    val release: AppReleaseInfo? = null,
    val errorMessage: String = ""
)

class AppUpdater {
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun checkForUpdate(): AppUpdateCheckResult = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(LATEST_RELEASE_URL)
                .header("User-Agent", "Roux-Print-Service/${BuildConfig.VERSION_NAME}")
                .header("Accept", "application/vnd.github+json")
                .get()
                .build()

            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext AppUpdateCheckResult(
                        success = false,
                        errorMessage = "GitHub merespons HTTP ${resp.code}"
                    )
                }

                val root = JSONObject(resp.body?.string().orEmpty())
                val tag = root.optString("tag_name", "").trim()
                val latestVer = tag.removePrefix("v").removePrefix("V")
                val title = root.optString("name", tag)
                val body = root.optString("body", "")

                var apkUrl = ""
                var apkName = ""
                var apkSize = 0L

                val assets = root.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val name = a.optString("name", "")
                        val url = a.optString("browser_download_url", "")
                        if (name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()) {
                            apkName = name
                            apkUrl = url
                            apkSize = a.optLong("size", 0L)
                            break
                        }
                    }
                }

                val release = AppReleaseInfo(
                    tagName = tag,
                    version = latestVer,
                    title = title,
                    releaseNotes = body,
                    apkUrl = apkUrl,
                    apkName = apkName,
                    apkSize = apkSize
                )

                val hasUpdate = isNewerVersion(latestVer, BuildConfig.VERSION_NAME) && apkUrl.isNotBlank()
                AppUpdateCheckResult(
                    success = true,
                    hasUpdate = hasUpdate,
                    currentVersion = BuildConfig.VERSION_NAME,
                    release = release
                )
            }
        } catch (e: Exception) {
            AppUpdateCheckResult(
                success = false,
                errorMessage = e.localizedMessage ?: "Gagal terhubung ke GitHub"
            )
        }
    }

    suspend fun downloadApk(
        context: Context,
        release: AppReleaseInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long, percent: Int) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val fileName = release.apkName.ifBlank { "Roux-Print-Service-${release.tagName}.apk" }
        val targetFile = File(dir, fileName)
        if (targetFile.exists()) targetFile.delete()

        val req = Request.Builder()
            .url(release.apkUrl)
            .header("User-Agent", "Roux-Print-Service/${BuildConfig.VERSION_NAME}")
            .get()
            .build()

        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Gagal mengunduh APK (HTTP ${resp.code})")
            }
            val body = resp.body ?: throw IllegalStateException("Body APK kosong")
            val total = body.contentLength().takeIf { it > 0 } ?: release.apkSize

            body.byteStream().use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(32768)
                    var read: Int
                    var downloaded = 0L
                    var lastPercent = -1
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        downloaded += read
                        val pct = if (total > 0) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
                        if (pct != lastPercent) {
                            lastPercent = pct
                            onProgress(downloaded, total, pct)
                        }
                    }
                }
            }
        }
        targetFile
    }

    fun installApk(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    companion object {
        const val LATEST_RELEASE_URL = "https://api.github.com/repos/fiqri1010/SIAP-Print-Android/releases/latest"

        /**
         * Membandingkan versi semantik fleksibel (mendukung 2 digit seperti "0.1" vs "0.2" maupun 3 digit).
         */
        fun isNewerVersion(candidate: String, current: String): Boolean {
            val cParts = parseVersionParts(candidate)
            val curParts = parseVersionParts(current)
            val maxLen = maxOf(cParts.size, curParts.size)
            for (i in 0 until maxLen) {
                val a = cParts.getOrElse(i) { 0 }
                val b = curParts.getOrElse(i) { 0 }
                if (a != b) return a > b
            }
            return false
        }

        private fun parseVersionParts(ver: String): List<Int> {
            return ver.trim()
                .removePrefix("v").removePrefix("V")
                .substringBefore('-')
                .split('.')
                .map { it.toIntOrNull() ?: 0 }
        }
    }
}
