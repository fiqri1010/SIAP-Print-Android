package com.kemenkeu.bcpriok.rouxprint.data

import android.content.Context
import com.kemenkeu.bcpriok.rouxprint.network.PrinterConnectionConfig
import com.kemenkeu.bcpriok.rouxprint.network.PrinterConnectionMode
import com.kemenkeu.bcpriok.rouxprint.service.RouxPrintService

class ConfigRepository(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): PrinterConnectionConfig {
        return PrinterConnectionConfig(
            mode = PrinterConnectionMode.fromString(prefs.getString(KEY_MODE, "AUTO")),
            funnelUrl = prefs.getString(KEY_FUNNEL, "") ?: "",
            tailscaleIp = prefs.getString(KEY_TAILSCALE, "") ?: "",
            lanIp = prefs.getString(KEY_LAN, "") ?: "",
            port = prefs.getInt(KEY_PORT, PrinterConnectionConfig.DEFAULT_PORT),
            printerName = prefs.getString(KEY_PRINTER, "") ?: "",
            hostname = prefs.getString(KEY_HOSTNAME, "") ?: "",
            userName = prefs.getString(KEY_USER, "") ?: ""
        )
    }

    fun save(config: PrinterConnectionConfig) {
        prefs.edit()
            .putString(KEY_MODE, config.mode.name)
            .putString(KEY_FUNNEL, config.funnelUrl.trim())
            .putString(KEY_TAILSCALE, config.tailscaleIp.trim())
            .putString(KEY_LAN, config.lanIp.trim())
            .putInt(KEY_PORT, config.port.takeIf { it in 1..65535 } ?: PrinterConnectionConfig.DEFAULT_PORT)
            .putString(KEY_PRINTER, config.printerName.trim())
            .putString(KEY_HOSTNAME, config.hostname.trim())
            .putString(KEY_USER, config.userName.trim())
            .apply()
        RouxPrintService.notifyConfigChanged()
    }

    companion object {
        private const val PREFS_NAME = "roux_print_config"
        private const val KEY_MODE = "mode"
        private const val KEY_FUNNEL = "funnel_url"
        private const val KEY_TAILSCALE = "tailscale_ip"
        private const val KEY_LAN = "lan_ip"
        private const val KEY_PORT = "port"
        private const val KEY_PRINTER = "printer_name"
        private const val KEY_HOSTNAME = "hostname"
        private const val KEY_USER = "user_name"
    }
}
