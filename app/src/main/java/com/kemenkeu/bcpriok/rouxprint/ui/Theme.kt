package com.kemenkeu.bcpriok.rouxprint.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object RouxColors {
    // Tema merah modern yang tenang & nyaman di mata (soft blush rose + velvet crimson + aksen mikro)
    val HeaderStart = Color(0xFF8F1D2C)
    val HeaderEnd = Color(0xFF6F1522)
    val HeaderText = Color(0xFFFFFFFF)
    val HeaderSubtext = Color(0xFFF5D6DA)
    val HeaderChipBg = Color(0x24FFFFFF)
    val HeaderChipBorder = Color(0x47FFFFFF)
    val HeaderChipAlertBg = Color(0xFFFFF1F2)

    val Primary = Color(0xFFA62235)        // Refined Roux Crimson
    val PrimaryDark = Color(0xFF7E1727)
    val PrimarySoft = Color(0xFFFCEAED)    // Soft blush tint untuk badge & chip terpilih
    val OnPrimarySoft = Color(0xFF7E1727)

    val Canvas = Color(0xFFF5E9EC)         // Latar rose lembut agar nyaman dipandang lama
    val Surface = Color(0xFFFFFDFD)        // Kartu putih hangat dengan nuansa blush
    val SurfaceSubtle = Color(0xFFF3E4E7)  // Dusty rose halus untuk kontrol & ringkasan
    val Border = Color(0xFFE6D1D5)         // Garis tepi halus bernuansa rose-taupe

    val Ink = Color(0xFF24171A)            // Deep espresso-charcoal bernuansa wine
    val InkMuted = Color(0xFF6D5459)       // Abu rose-taupe hangat untuk teks sekunder
    val ActionDark = Color(0xFF2E2023)     // Espresso-plum gelap agar tombol tidak monoton serba merah

    // Aksen mikro non-merah agar komponen sekunder tetap kontras & modern
    val MicroSlate = Color(0xFF3B4D61)
    val MicroSlateBg = Color(0xFFF1F4F8)
    val MicroSlateBorder = Color(0xFFD4DEE8)

    val Success = Color(0xFF16794B)
    val SuccessSoft = Color(0xFFEAF7F0)
    val Warning = Color(0xFFB45309)
    val WarningSoft = Color(0xFFFEF6E7)
    val Danger = Color(0xFFB91C1C)
    val DangerSoft = Color(0xFFFEECEE)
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
