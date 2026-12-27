package com.lenshub.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val LightColors = lightColorScheme(
    primary = Color(0xFF3E5F47),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD5E8D8),
    onPrimaryContainer = Color(0xFF102116),
    secondary = Color(0xFF4F6356),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDDE5DD),
    onSecondaryContainer = Color(0xFF18241C),
    tertiary = Color(0xFF8A5A2B),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF6DFC6),
    onTertiaryContainer = Color(0xFF2E1A06),
    background = Color(0xFFF6F7F2),
    onBackground = Color(0xFF191D19),
    surface = Color(0xFFF6F7F2),
    onSurface = Color(0xFF191D19),
    surfaceVariant = Color(0xFFE7EAE2),
    onSurfaceVariant = Color(0xFF434942),
    outline = Color(0xFF747B73),
    outlineVariant = Color(0xFFC5CBC1),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F2EB),
    surfaceContainer = Color(0xFFEAEDE5),
    surfaceContainerHigh = Color(0xFFE4E7DF),
    surfaceContainerHighest = Color(0xFFDEE2D9)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9ACFA5),
    onPrimary = Color(0xFF0E331B),
    primaryContainer = Color(0xFF274931),
    onPrimaryContainer = Color(0xFFD5E8D8),
    secondary = Color(0xFFB7CBB9),
    onSecondary = Color(0xFF233428),
    secondaryContainer = Color(0xFF394B3E),
    onSecondaryContainer = Color(0xFFDDE5DD),
    tertiary = Color(0xFFE5BD92),
    onTertiary = Color(0xFF4A2807),
    tertiaryContainer = Color(0xFF663D15),
    onTertiaryContainer = Color(0xFFF6DFC6),
    background = Color(0xFF111412),
    onBackground = Color(0xFFE1E5DF),
    surface = Color(0xFF111412),
    onSurface = Color(0xFFE1E5DF),
    surfaceVariant = Color(0xFF2A302B),
    onSurfaceVariant = Color(0xFFC1C9BF),
    outline = Color(0xFF8B938A),
    outlineVariant = Color(0xFF414942),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    surfaceContainerLowest = Color(0xFF0C0F0D),
    surfaceContainerLow = Color(0xFF181C19),
    surfaceContainer = Color(0xFF1D221E),
    surfaceContainerHigh = Color(0xFF272C28),
    surfaceContainerHighest = Color(0xFF313732)
)

@Composable
fun LensHubTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
