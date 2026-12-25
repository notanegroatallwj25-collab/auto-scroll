package com.smartscroll.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

private val Dark = darkColorScheme(
    primary = Color(0xFFFF8A65), onPrimary = Color(0xFF3A0F00),
    primaryContainer = Color(0xFF57230F), onPrimaryContainer = Color(0xFFFFDBCF),
    secondary = Color(0xFFFFB59C), onSecondary = Color(0xFF3A0F00),
    secondaryContainer = Color(0xFF4A2A20), onSecondaryContainer = Color(0xFFFFDBCF),
    background = Color(0xFF14131A), onBackground = Color(0xFFECE9F1),
    surface = Color(0xFF14131A), onSurface = Color(0xFFECE9F1),
    surfaceVariant = Color(0xFF2A2833), onSurfaceVariant = Color(0xFFB9B4C4),
    surfaceContainer = Color(0xFF1D1C25), surfaceContainerHigh = Color(0xFF262430),
    surfaceContainerHighest = Color(0xFF312F3C), surfaceContainerLow = Color(0xFF191820),
    outline = Color(0xFF8B8696), outlineVariant = Color(0xFF3A3745),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
)

private val Light = lightColorScheme(
    primary = Color(0xFFB53A12), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBCF), onPrimaryContainer = Color(0xFF3A0F00),
    secondary = Color(0xFF8F3515), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDBCF), onSecondaryContainer = Color(0xFF3A0F00),
    background = Color(0xFFF7F6FA), onBackground = Color(0xFF1C1A22),
    surface = Color(0xFFF7F6FA), onSurface = Color(0xFF1C1A22),
    surfaceVariant = Color(0xFFE6E3EC), onSurfaceVariant = Color(0xFF565161),
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFEFEDF4),
    surfaceContainerHighest = Color(0xFFE4E1EB), surfaceContainerLow = Color.White,
    outline = Color(0xFF7A7586), outlineVariant = Color(0xFFD6D2DF),
)

private val Type = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.02).em),
        displaySmall = displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.02).em, fontFeatureSettings = "tnum"),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
    )
}

@Composable
fun SmartScrollTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Type, content = content)
