package com.kemenkeu.bcpriok.rouxprint

import android.print.PrinterInfo
import com.kemenkeu.bcpriok.rouxprint.network.PrinterConnectionConfig
import com.kemenkeu.bcpriok.rouxprint.network.PrinterConnectionMode
import com.kemenkeu.bcpriok.rouxprint.network.RemotePrinterInfo
import com.kemenkeu.bcpriok.rouxprint.network.ServerProbeResult
import com.kemenkeu.bcpriok.rouxprint.service.RouxPrintService
import com.kemenkeu.bcpriok.rouxprint.update.AppUpdater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouxPrintUnitTest {

    @Test
    fun parseQrConfigPayload_validFullJson() {
        val json = """
            {
              "type": "siap-print-config",
              "v": 1,
              "mode": "AUTO",
              "funnelUrl": "https://fqrbc.taile81f15.ts.net",
              "tailscaleIp": "100.113.7.91",
              "lanIp": "192.168.38.145",
              "port": 1234,
              "printerName": "Kyocera TASKalfa MZ3200i KX",
              "hostname": "FQRBC"
            }
        """.trimIndent()

        val parsed = PrinterConnectionConfig.parseQrConfigPayload(json, existingUserName = "Fiqri")
        assertNotNull(parsed)
        assertEquals(PrinterConnectionMode.AUTO, parsed!!.mode)
        assertEquals("https://fqrbc.taile81f15.ts.net", parsed.funnelUrl)
        assertEquals("100.113.7.91", parsed.tailscaleIp)
        assertEquals("192.168.38.145", parsed.lanIp)
        assertEquals(1234, parsed.port)
        assertEquals("Kyocera TASKalfa MZ3200i KX", parsed.printerName)
        assertEquals("FQRBC", parsed.hostname)
        assertEquals("Fiqri", parsed.userName)
    }

    @Test
    fun parseQrConfigPayload_rejectsWrongType() {
        val json = """{"type":"other-app","port":1234}"""
        assertNull(PrinterConnectionConfig.parseQrConfigPayload(json))
    }

    @Test
    fun parseQrConfigPayload_fallbackSmartUrl() {
        val parsed = PrinterConnectionConfig.parseQrConfigPayload("https://fqrbc.taile81f15.ts.net")
        assertNotNull(parsed)
        assertEquals("https://fqrbc.taile81f15.ts.net", parsed!!.funnelUrl)
    }

    @Test
    fun appUpdater_versionComparisonWithoutPatch() {
        assertTrue(AppUpdater.isNewerVersion("0.2", "0.1"))
        assertTrue(AppUpdater.isNewerVersion("v0.10", "0.2"))
        assertTrue(AppUpdater.isNewerVersion("1.0", "0.9"))
        assertFalse(AppUpdater.isNewerVersion("0.1", "0.1"))
        assertFalse(AppUpdater.isNewerVersion("0.1.0", "0.1"))
        assertFalse(AppUpdater.isNewerVersion("0.1", "0.2"))
    }

    @Test
    fun resolvePrinterSpecs_onlineDeduplicatesPrioritizesAndMapsStatuses() {
        val config = PrinterConnectionConfig(printerName = "Canon LBP2900")
        val probe = ServerProbeResult(
            online = true,
            hostname = "PC-LOKET",
            selectedPrinter = "HP LaserJet",
            printers = listOf(
                RemotePrinterInfo(name = "EPSON L3210", status = "aktif", statusDescription = "Sedang mencetak"),
                RemotePrinterInfo(name = "Canon LBP2900", status = "idle", statusDescription = "Siap mencetak"),
                RemotePrinterInfo(name = " canon lbp2900 ", status = "idle", statusDescription = "Duplikat"),
                RemotePrinterInfo(name = "Brother HL", status = "idle", isOffline = true, statusDescription = "Offline"),
                RemotePrinterInfo(name = "   ", status = "idle")
            )
        )

        val specs = RouxPrintService.resolvePrinterSpecs(config, probe)
        assertEquals(3, specs.size)
        assertEquals("Canon LBP2900", specs[0].name)
        assertEquals("Canon LBP2900", specs[0].localId)
        assertEquals(PrinterInfo.STATUS_IDLE, specs[0].status)
        assertTrue(specs[0].description.contains("PC-LOKET"))

        val epson = specs.first { it.name == "EPSON L3210" }
        assertEquals(PrinterInfo.STATUS_BUSY, epson.status)

        val brother = specs.first { it.name == "Brother HL" }
        assertEquals(PrinterInfo.STATUS_UNAVAILABLE, brother.status)
    }

    @Test
    fun resolvePrinterSpecs_onlineWithEmptyPrintersUsesIdleFallback() {
        val config = PrinterConnectionConfig(printerName = "Kyocera TASKalfa")
        val probe = ServerProbeResult(
            online = true,
            hostname = "FQRBC",
            selectedPrinter = "Canon Office",
            printers = emptyList()
        )

        val specs = RouxPrintService.resolvePrinterSpecs(config, probe)
        assertEquals(1, specs.size)
        assertEquals("Canon Office", specs[0].name)
        assertEquals("Canon Office", specs[0].localId)
        assertEquals(PrinterInfo.STATUS_IDLE, specs[0].status)
        assertTrue(specs[0].description.contains("FQRBC"))
    }

    @Test
    fun resolvePrinterSpecs_offlineWithConfiguredPrinterMarksUnavailable() {
        val config = PrinterConnectionConfig(printerName = "Kyocera TASKalfa")
        val probe = ServerProbeResult(online = false, errorMessage = "Timeout")

        val specs = RouxPrintService.resolvePrinterSpecs(config, probe)
        assertEquals(1, specs.size)
        assertEquals("Kyocera TASKalfa", specs[0].name)
        assertEquals("Kyocera TASKalfa", specs[0].localId)
        assertEquals(PrinterInfo.STATUS_UNAVAILABLE, specs[0].status)
    }

    @Test
    fun resolvePrinterSpecs_offlineUnconfiguredUsesPlaceholder() {
        val config = PrinterConnectionConfig()
        val probe = ServerProbeResult(online = false)

        val specs = RouxPrintService.resolvePrinterSpecs(config, probe)
        assertEquals(1, specs.size)
        assertEquals(RouxPrintService.PLACEHOLDER_ID, specs[0].localId)
        assertEquals(PrinterInfo.STATUS_UNAVAILABLE, specs[0].status)
    }
}
