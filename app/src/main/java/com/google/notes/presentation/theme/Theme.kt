package com.google.notes.presentation.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val PaperLight = lightColorScheme(
    primary = Color(0xFF2B3A67),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDDE3F8),
    onPrimaryContainer = Color(0xFF16234A),
    secondary = Color(0xFFB4761A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFDEBC8),
    onSecondaryContainer = Color(0xFF4A2F00),
    tertiary = Color(0xFF7C4A6D),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF6DDEC),
    onTertiaryContainer = Color(0xFF3A1B31),
    background = Color(0xFFF7F4EE),
    onBackground = Color(0xFF1C1B18),
    surface = Color(0xFFFFFCF6),
    onSurface = Color(0xFF1C1B18),
    surfaceVariant = Color(0xFFEAE4D8),
    onSurfaceVariant = Color(0xFF55503F),
    surfaceTint = Color(0xFF2B3A67),
    outline = Color(0xFF8C8574),
    outlineVariant = Color(0xFFD8D1C2),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    scrim = Color(0xFF000000)
)

private val PaperDark = darkColorScheme(
    primary = Color(0xFFB9C6F2),
    onPrimary = Color(0xFF1B2A55),
    primaryContainer = Color(0xFF33427A),
    onPrimaryContainer = Color(0xFFDDE3F8),
    secondary = Color(0xFFF0BE72),
    onSecondary = Color(0xFF452B00),
    secondaryContainer = Color(0xFF62400A),
    onSecondaryContainer = Color(0xFFFDEBC8),
    tertiary = Color(0xFFE3B7D6),
    onTertiary = Color(0xFF42213A),
    tertiaryContainer = Color(0xFF5B3450),
    onTertiaryContainer = Color(0xFFF6DDEC),
    background = Color(0xFF121218),
    onBackground = Color(0xFFE9E5DC),
    surface = Color(0xFF191921),
    onSurface = Color(0xFFE9E5DC),
    surfaceVariant = Color(0xFF2A2A34),
    onSurfaceVariant = Color(0xFFC6C0B2),
    surfaceTint = Color(0xFFB9C6F2),
    outline = Color(0xFF8E887A),
    outlineVariant = Color(0xFF3C3C46),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    scrim = Color(0xFF000000)
)

private val NotesTypography = Typography().run {
    copy(
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = titleSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp)
    )
}

@Composable
fun NotesTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) PaperDark else PaperLight,
        typography = NotesTypography,
        content = content
    )
}