package io.github.mauricekleindienst.bulwark.ui.theme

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

// Brand colours from app/globals.css (--color-primary: #185aea).
private val BulwarkBlue = Color(0xFF185AEA)
private val BulwarkBlueLight = Color(0xFF60A5FA)

// Neutral greys (Tailwind neutral, as in the web theme) instead of Material's
// default lavender tints, so bars and chips match the web client.
private val LightColors = lightColorScheme(
    primary = BulwarkBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE6FD),
    onPrimaryContainer = Color(0xFF0B2A6F),
    secondary = Color(0xFF3B82F6),
    secondaryContainer = Color(0xFFEEF2FB),
    onSecondaryContainer = Color(0xFF1E293B),
    tertiary = Color(0xFFD97706),
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFF5F5F5),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFAFAFA),
    surfaceContainer = Color(0xFFF5F5F5),
    surfaceContainerHigh = Color(0xFFF0F0F0),
    surfaceContainerHighest = Color(0xFFE5E5E5),
)

private val DarkColors = darkColorScheme(
    primary = BulwarkBlueLight,
    onPrimary = Color(0xFF0A0A0A),
    primaryContainer = Color(0xFF1E3A8A),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = BulwarkBlueLight,
    secondaryContainer = Color(0xFF1F2937),
    onSecondaryContainer = Color(0xFFE5E7EB),
    tertiary = Color(0xFFFBBF24),
    background = Color(0xFF0A0A0A),
    surface = Color(0xFF0A0A0A),
    surfaceVariant = Color(0xFF262626),
    surfaceContainerLowest = Color(0xFF0A0A0A),
    surfaceContainerLow = Color(0xFF121212),
    surfaceContainer = Color(0xFF171717),
    surfaceContainerHigh = Color(0xFF1F1F1F),
    surfaceContainerHighest = Color(0xFF262626),
)

@Composable
fun BulwarkTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = colors, content = content)
}
