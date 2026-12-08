package com.kemenkeu.bcpriok.rouxprint.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object RouxColors {
    // Nuansa merah "Roux" (muted burgundy/crimson) yang tenang, modest, dan modern — bukan all-red
    val Primary = Color(0xFF9B2335)        // Muted Roux Crimson
    val PrimaryDark = Color(0xFF7A1A29)
    val PrimarySoft = Color(0xFFFBF0F2)    // Soft blush tint untuk badge & chip terpilih
    val OnPrimarySoft = Color(0xFF7A1A29)

    val Canvas = Color(0xFFFAF8F7)         // Warm off-white, nyaman di mata
    val Surface = Color(0xFFFFFFFF)        // Kartu putih bersih
    val SurfaceSubtle = Color(0xFFF3EFED)  // Warm stone untuk input & segmented control
    val Border = Color(0xFFE6E0DC)         // Garis tepi halus

    val Ink = Color(0xFF1C1917)            // Charcoal gelap untuk keterbacaan optimal
    val InkMuted = Color(0xFF6B6561)       // Abu hangat untuk teks sekunder

    val Success = Color(0xFF15803D)
    val SuccessSoft = Color(0xFFECFDF5)
    val Warning = Color(0xFFB45309)
    val WarningSoft = Color(0xFFFFFBEB)
    val Danger = Color(0xFFB91C1C)
    val DangerSoft = Color(0xFFFEF2F2)
}

private val RouxLightScheme = lightColorScheme(
    primary = RouxColors.Primary,
    onPrimary = Color.White,
    primaryContainer = RouxColors.PrimarySoft,
    onPrimaryContainer = RouxColors.OnPrimarySoft,
    secondary = RouxColors.InkMuted,
    onSecondary = Color.White,
    background = RouxColors.Canvas,
    onBackground = RouxColors.Ink,
    surface = RouxColors.Surface,
    onSurface = RouxColors.Ink,
    surfaceVariant = RouxColors.SurfaceSubtle,
    onSurfaceVariant = RouxColors.InkMuted,
    outline = RouxColors.Border,
    error = RouxColors.Danger
)

@Composable
fun RouxTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = RouxLightScheme,
        content = content
    )
}
