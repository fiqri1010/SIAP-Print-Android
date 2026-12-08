package com.kemenkeu.bcpriok.rouxprint

import com.kemenkeu.bcpriok.rouxprint.network.PrinterConnectionConfig
import com.kemenkeu.bcpriok.rouxprint.network.PrinterConnectionMode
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
}
