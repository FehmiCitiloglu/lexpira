package com.lexpira.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.lexpira.core.common.i18n.AppStrings
import com.lexpira.core.common.preferences.AppLanguage
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Application Material theme. Deliberately independent from the reader's page
 * appearance engine ([com.lexpira.core.document.ReadingAppearance]) — changing the
 * reading theme never changes app chrome and vice versa.
 */

private val LexpiraPrimary = Color(0xFF1B3A6B)
private val LexpiraOnPrimary = Color(0xFFFFFFFF)
private val LexpiraPrimaryContainer = Color(0xFFD6E3FA)
private val LexpiraOnPrimaryContainer = Color(0xFF0A1D3D)

private val LexpiraSecondary = Color(0xFF4C5F7D)
private val LexpiraOnSecondary = Color(0xFFFFFFFF)
private val LexpiraSecondaryContainer = Color(0xFFE3EAF5)
private val LexpiraOnSecondaryContainer = Color(0xFF1A2840)

private val LexpiraTertiary = Color(0xFF6B4E71)
private val LexpiraOnTertiary = Color(0xFFFFFFFF)
private val LexpiraTertiaryContainer = Color(0xFFF3DAF8)
private val LexpiraOnTertiaryContainer = Color(0xFF28122E)

private val LexpiraBackground = Color(0xFFF7F9FC)
private val LexpiraOnBackground = Color(0xFF141B24)
private val LexpiraSurface = Color(0xFFF7F9FC)
private val LexpiraOnSurface = Color(0xFF141B24)
private val LexpiraSurfaceVariant = Color(0xFFE3E8F0)
private val LexpiraOnSurfaceVariant = Color(0xFF444D5C)
private val LexpiraOutline = Color(0xFF747E8E)
private val LexpiraOutlineVariant = Color(0xFFC5CCD8)

private val LightColors = lightColorScheme(
    primary = LexpiraPrimary,
    onPrimary = LexpiraOnPrimary,
    primaryContainer = LexpiraPrimaryContainer,
    onPrimaryContainer = LexpiraOnPrimaryContainer,
    secondary = LexpiraSecondary,
    onSecondary = LexpiraOnSecondary,
    secondaryContainer = LexpiraSecondaryContainer,
    onSecondaryContainer = LexpiraOnSecondaryContainer,
    tertiary = LexpiraTertiary,
    onTertiary = LexpiraOnTertiary,
    tertiaryContainer = LexpiraTertiaryContainer,
    onTertiaryContainer = LexpiraOnTertiaryContainer,
    background = LexpiraBackground,
    onBackground = LexpiraOnBackground,
    surface = LexpiraSurface,
    onSurface = LexpiraOnSurface,
    surfaceVariant = LexpiraSurfaceVariant,
    onSurfaceVariant = LexpiraOnSurfaceVariant,
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF1F4F9),
    surfaceContainer = Color(0xFFECEFF5),
    surfaceContainerHigh = Color(0xFFE6EAF2),
    surfaceContainerHighest = Color(0xFFDFE4EE),
    outline = LexpiraOutline,
    outlineVariant = LexpiraOutlineVariant,
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA8C7FA),
    onPrimary = Color(0xFF0B254B),
    primaryContainer = Color(0xFF243B61),
    onPrimaryContainer = Color(0xFFD6E3FA),
    secondary = Color(0xFFB5C7E4),
    onSecondary = Color(0xFF1F2F49),
    secondaryContainer = Color(0xFF2F3E58),
    onSecondaryContainer = Color(0xFFD9E3F5),
    tertiary = Color(0xFFD8B9DF),
    onTertiary = Color(0xFF3C2343),
    tertiaryContainer = Color(0xFF53395A),
    onTertiaryContainer = Color(0xFFF3DAF8),
    background = Color(0xFF0F1319),
    onBackground = Color(0xFFE3E7EE),
    surface = Color(0xFF0F1319),
    onSurface = Color(0xFFE3E7EE),
    surfaceVariant = Color(0xFF252C37),
    onSurfaceVariant = Color(0xFFB8C1D0),
    surfaceContainerLowest = Color(0xFF0A0D12),
    surfaceContainerLow = Color(0xFF161B23),
    surfaceContainer = Color(0xFF1B212A),
    surfaceContainerHigh = Color(0xFF222934),
    surfaceContainerHighest = Color(0xFF2B3340),
    outline = Color(0xFF8892A2),
    outlineVariant = Color(0xFF3B4352),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val LexpiraShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val LexpiraTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 24.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.1.sp,
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
    ),
)

val LocalAppStrings = staticCompositionLocalOf { AppStrings.en }

@Composable
fun LexpiraTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    appLanguage: AppLanguage = AppLanguage.ENGLISH,
    content: @Composable () -> Unit,
) {
    val strings = AppStrings.forLanguage(appLanguage)
    CompositionLocalProvider(LocalAppStrings provides strings) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            shapes = LexpiraShapes,
            typography = LexpiraTypography,
            content = content,
        )
    }
}