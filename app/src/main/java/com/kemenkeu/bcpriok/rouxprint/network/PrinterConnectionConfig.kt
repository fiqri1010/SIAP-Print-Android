package com.kemenkeu.bcpriok.rouxprint.network

import android.os.Build
import org.json.JSONObject

enum class PrinterConnectionMode(val label: String) {
    AUTO("Otomatis"),
    FUNNEL("Funnel"),
    TAILSCALE("Tailscale"),
    LAN("IP Lokal");

    companion object {
        fun fromString(raw: String?): PrinterConnectionMode {
            return when (raw?.trim()?.uppercase()) {
                "FUNNEL" -> FUNNEL
                "TAILSCALE" -> TAILSCALE
                "LAN" -> LAN
                else -> AUTO
            }
        }
    }
}

data class PrinterConnectionConfig(
    val mode: PrinterConnectionMode = PrinterConnectionMode.AUTO,
    val funnelUrl: String = "",
    val tailscaleIp: String = "",
    val lanIp: String = "",
    val port: Int = DEFAULT_PORT,
    val printerName: String = "",
    val hostname: String = "",
    val userName: String = ""
) {
    fun effectiveUserName(): String {
        val clean = userName.trim()
        if (clean.isNotEmpty()) return clean
        val model = Build.MODEL?.trim().orEmpty()
        return if (model.isNotEmpty()) "Android ($model)" else "Android"
    }

    fun hasAnyEndpoint(): Boolean =
        funnelUrl.isNotBlank() || tailscaleIp.isNotBlank() || lanIp.isNotBlank()

    fun candidateBaseUrls(): List<Pair<PrinterConnectionMode, String>> {
        val funnel = normalizeFunnel(funnelUrl)
        val ts = normalizeHost(tailscaleIp, port)
        val lan = normalizeHost(lanIp, port)
        val list = when (mode) {
            PrinterConnectionMode.FUNNEL -> listOf(PrinterConnectionMode.FUNNEL to funnel)
            PrinterConnectionMode.TAILSCALE -> listOf(PrinterConnectionMode.TAILSCALE to ts)
            PrinterConnectionMode.LAN -> listOf(PrinterConnectionMode.LAN to lan)
            PrinterConnectionMode.AUTO -> listOf(
                PrinterConnectionMode.LAN to lan,
                PrinterConnectionMode.TAILSCALE to ts,
                PrinterConnectionMode.FUNNEL to funnel
            )
        }
        return list.filter { it.second.isNotBlank() }.distinctBy { it.second }
    }

    companion object {
        const val DEFAULT_PORT = 1234

        fun normalizeFunnel(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isBlank()) return ""
            return when {
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
                trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substring(7)
                else -> "https://$trimmed"
            }
        }

        fun normalizeHost(rawHost: String, port: Int): String {
            val trimmed = rawHost.trim()
                .removePrefix("http://").removePrefix("HTTP://")
                .removePrefix("https://").removePrefix("HTTPS://")
                .substringBefore('/')
                .trim()
            if (trimmed.isBlank()) return ""
            val hasPort = Regex("""^.+:\d{2,5}$""").matches(trimmed)
            return if (hasPort) "http://$trimmed" else "http://$trimmed:$port"
        }

        /**
         * Mengurai JSON QR Code dari SIAP-Print-Tailscale (`type: "siap-print-config"`).
         */
        fun parseQrConfigPayload(raw: String, existingUserName: String = ""): PrinterConnectionConfig? {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return null

            if (trimmed.startsWith("{")) {
                return try {
                    val map = parseFlatJsonObject(trimmed)
                    val type = map["type"].orEmpty()
                    if (!type.equals("siap-print-config", ignoreCase = true)) {
                        return null
                    }
                    val portVal = map["port"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: DEFAULT_PORT
                    PrinterConnectionConfig(
                        mode = PrinterConnectionMode.fromString(map["mode"]),
                        funnelUrl = map["funnelUrl"].orEmpty().trim(),
                        tailscaleIp = stripHostPort(map["tailscaleIp"].orEmpty()),
                        lanIp = stripHostPort(map["lanIp"].orEmpty()),
                        port = portVal,
                        printerName = map["printerName"].orEmpty().trim(),
                        hostname = map["hostname"].orEmpty().trim(),
                        userName = existingUserName
                    )
                } catch (_: Exception) {
                    null
                }
            }

            // Fallback: URL atau IP tunggal
            return parseSmartUrl(trimmed, DEFAULT_PORT, existingUserName)
        }

        fun parseSmartUrl(
            raw: String,
            fallbackPort: Int = DEFAULT_PORT,
            existingUserName: String = ""
        ): PrinterConnectionConfig? {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isBlank()) return null
            val hasHttps = trimmed.startsWith("https://", ignoreCase = true)
            val stripped = trimmed
                .removePrefix("https://").removePrefix("HTTPS://")
                .removePrefix("http://").removePrefix("HTTP://")
                .substringBefore('/')
                .trim()
            if (stripped.isBlank()) return null

            val portMatch = Regex("""^(.+):(\d{2,5})$""").find(stripped)
            val host = portMatch?.groupValues?.get(1)?.trim() ?: stripped
            val parsedPort = portMatch?.groupValues?.get(2)?.toIntOrNull()?.takeIf { it in 1..65535 } ?: fallbackPort
            if (host.isBlank()) return null

            return when {
                hasHttps || host.endsWith(".ts.net", ignoreCase = true) -> PrinterConnectionConfig(
                    mode = PrinterConnectionMode.AUTO,
                    funnelUrl = normalizeFunnel(stripped),
                    port = parsedPort,
                    userName = existingUserName
                )
                isTailnetIpv4(host) -> PrinterConnectionConfig(
                    mode = PrinterConnectionMode.AUTO,
                    tailscaleIp = host,
                    port = parsedPort,
                    userName = existingUserName
                )
                else -> PrinterConnectionConfig(
                    mode = PrinterConnectionMode.AUTO,
                    lanIp = host,
                    port = parsedPort,
                    userName = existingUserName
                )
            }
        }

        private fun stripHostPort(raw: String): String {
            val clean = raw.trim()
                .removePrefix("http://").removePrefix("HTTP://")
                .removePrefix("https://").removePrefix("HTTPS://")
                .substringBefore('/')
                .trim()
            val match = Regex("""^(.+):(\d{2,5})$""").find(clean)
            return match?.groupValues?.get(1)?.trim() ?: clean
        }

        private fun isTailnetIpv4(host: String): Boolean {
            val parts = host.split('.')
            if (parts.size != 4) return false
            val nums = parts.map { it.toIntOrNull() ?: return false }
            return nums[0] == 100 && nums[1] in 64..127 && nums[2] in 0..255 && nums[3] in 0..255
        }

        /**
         * Parser JSON datar pure-Kotlin agar bekerja identik di Android maupun JVM unit test.
         */
        private fun parseFlatJsonObject(json: String): Map<String, String> {
            val result = mutableMapOf<String, String>()
            val pattern = Regex(""""([^"\\]+)"\s*:\s*(?:"((?:[^"\\]|\\.)*)"|(-?\d+(?:\.\d+)?)|true|false|null)""")
            for (match in pattern.findAll(json)) {
                val key = match.groupValues[1]
                val strVal = match.groups[2]?.value
                val numVal = match.groups[3]?.value
                val rawVal = when {
                    strVal != null -> strVal
                        .replace("\\\"", "\"")
                        .replace("\\\\", "\\")
                        .replace("\\/", "/")
                    numVal != null -> numVal
                    else -> ""
                }
                result[key] = rawVal
            }
            return result
        }
    }
}
