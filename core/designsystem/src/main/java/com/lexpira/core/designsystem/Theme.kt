package com.lexpira.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Application Material theme. Deliberately independent from the reader's page
 * appearance engine ([com.lexpira.core.document.ReadingAppearance]) — changing the
 * reading theme never changes app chrome and vice versa.
 */

private val LexpiraPrimary = Color(0xFF1B2A4A)
private val LexpiraOnPrimary = Color(0xFFFFFFFF)
private val LexpiraPrimaryContainer = Color(0xFFD8E2F4)
private val LexpiraOnPrimaryContainer = Color(0xFF0C1729)
private val LexpiraSecondary = Color(0xFF4A5B7C)
private val LexpiraBackground = Color(0xFFFBFCFF)
private val LexpiraSurface = Color(0xFFFBFCFF)
private val LexpiraSurfaceVariant = Color(0xFFE0E2EC)

private val LightColors = lightColorScheme(
    primary = LexpiraPrimary,
    onPrimary = LexpiraOnPrimary,
    primaryContainer = LexpiraPrimaryContainer,
    onPrimaryContainer = LexpiraOnPrimaryContainer,
    secondary = LexpiraSecondary,
    background = LexpiraBackground,
    surface = LexpiraSurface,
    surfaceVariant = LexpiraSurfaceVariant,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFAEC6F2),
    onPrimary = Color(0xFF0F2038),
    primaryContainer = Color(0xFF2C3F60),
    onPrimaryContainer = Color(0xFFD8E2F4),
    secondary = Color(0xFFB4C4E2),
    background = Color(0xFF111418),
    surface = Color(0xFF111418),
    surfaceVariant = Color(0xFF252B33),
)

@Composable
fun LexpiraTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = Typography(),
        content = content,
    )
}