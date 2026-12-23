package com.qalab.hisabat

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.unit.isSpecified
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val BrandLight = lightColorScheme(
    primary = Color(0xFF006D78), onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEBF0), onPrimaryContainer = Color(0xFF004D56),
    secondary = Color(0xFF68777B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE1E8EA), onSecondaryContainer = Color(0xFF27383C),
    tertiary = Color(0xFF4F9B83), onTertiary = Color.White,
    background = Color(0xFFF1F9FB), onBackground = Color(0xFF202A2D),
    surface = Color(0xFFE4EAED), onSurface = Color(0xFF202A2D),
    surfaceVariant = Color(0xFFE4EAED), onSurfaceVariant = Color(0xFF4D5A5E),
    surfaceContainer = Color(0xFFE4EAED), surfaceContainerHigh = Color(0xFFE8EEF0),
    surfaceContainerHighest = Color(0xFFDCE5E8),
    outline = Color(0xFFB8C5C9), outlineVariant = Color(0xFFC8D3D6), error = Color(0xFFB3261E)
)

private val BrandDark = darkColorScheme(
    primary = Color(0xFF818CF8), onPrimary = Color(0xFF1E1B4B),
    primaryContainer = Color(0xFF312E81), onPrimaryContainer = Color(0xFFEEF2FF),
    secondary = Color(0xFF94A3B8), onSecondary = Color(0xFF0F172A),
    secondaryContainer = Color(0xFF1E293B), onSecondaryContainer = Color(0xFFF1F5F9),
    tertiary = Color(0xFF34D399), onTertiary = Color(0xFF064E3B),
    background = Color(0xFF0F1117), onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF161B22), onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF21262D), onSurfaceVariant = Color(0xFF94A3B8),
    surfaceContainer = Color(0xFF161B22), surfaceContainerHigh = Color(0xFF21262D),
    surfaceContainerHighest = Color(0xFF30363D),
    outline = Color(0xFF30363D), outlineVariant = Color(0xFF484F58), error = Color(0xFFF87171)
)

private data class AccentPalette(
    val lightPrimary: Color,
    val lightContainer: Color,
    val lightOnContainer: Color,
    val darkPrimary: Color,
    val darkContainer: Color,
    val darkOnContainer: Color
)

private val AccentPalettes = mapOf(
    "teal" to AccentPalette(Color(0xFF006D78), Color(0xFFCDEBF0), Color(0xFF004D56), Color(0xFF80D5DF), Color(0xFF164B53), Color(0xFFD5F5F8)),
    "blue" to AccentPalette(Color(0xFF3566A8), Color(0xFFD9E7FA), Color(0xFF1D416F), Color(0xFF9CC4FA), Color(0xFF23436D), Color(0xFFE0EDFF)),
    "sage" to AccentPalette(Color(0xFF527C70), Color(0xFFDCECE5), Color(0xFF294D42), Color(0xFFA3D2BE), Color(0xFF294E42), Color(0xFFE0F4EA)),
    "slate" to AccentPalette(Color(0xFF64748B), Color(0xFFE1E8F0), Color(0xFF344256), Color(0xFFB2C2D8), Color(0xFF35465D), Color(0xFFE7EEF8)),
    "lavender" to AccentPalette(Color(0xFF786B9A), Color(0xFFE9E2F5), Color(0xFF493D68), Color(0xFFC7B6ED), Color(0xFF4A3E68), Color(0xFFF0E9FF))
)

private fun applyAccent(scheme: androidx.compose.material3.ColorScheme, accent: String, dark: Boolean) : androidx.compose.material3.ColorScheme {
    val p = AccentPalettes[accent] ?: AccentPalettes.getValue("teal")
    val primary = if (dark) p.darkPrimary else p.lightPrimary
    val container = if (dark) p.darkContainer else p.lightContainer
    val onContainer = if (dark) p.darkOnContainer else p.lightOnContainer
    val onPrimary = if (dark) Color(0xFF17212B) else Color.White
    return scheme.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        secondary = primary,
        onSecondary = onPrimary,
        secondaryContainer = container,
        onSecondaryContainer = onContainer,
        tertiary = primary,
        onTertiary = onPrimary
    )
}

private val BrandShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

/** Appearance mode, Material dynamic colors, and AMOLED darkness are independent settings. */
@Composable
fun QalabTheme(
    mode: String,
    materialEnabled: Boolean = false,
    amoledDark: Boolean = false,
    accent: String = "teal",
    fontScale: Float = 1f,
    content: @Composable () -> Unit
) {
    val sys = isSystemInDarkTheme()
    val dark = when (mode) { "dark" -> true; "light" -> false; else -> sys }
    val ctx = LocalContext.current
    val baseScheme = when {
        materialEnabled && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> BrandDark
        else -> BrandLight
    }
    val dynamic = materialEnabled && Build.VERSION.SDK_INT >= 31
    val accentedScheme = if (dynamic) baseScheme else applyAccent(baseScheme, accent, dark)
    val scheme = if (dark && amoledDark) {
        accentedScheme.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceVariant = Color(0xFF080808),
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color.Black,
            surfaceContainer = Color.Black,
            surfaceContainerHigh = Color(0xFF080808),
            surfaceContainerHighest = Color(0xFF101010),
            inverseSurface = Color(0xFFE6E6E6)
        )
    } else accentedScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            window.statusBarColor = scheme.background.toArgb()
            window.navigationBarColor = scheme.background.toArgb()
            val c = WindowCompat.getInsetsController(window, view)
            c.isAppearanceLightStatusBars = !dark
            c.isAppearanceLightNavigationBars = !dark
        }
    }
    val baseTypo = remember(AppFont.rev) { AppFont.family?.let { androidx.compose.material3.Typography().withFont(it) } ?: androidx.compose.material3.Typography() }
    // حجم الخط يُطبَّق على الأنماط نفسها لأن النوافذ المنبثقة لا ترث LocalDensity
    val systemScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    val typo = remember(baseTypo, fontScale, systemScale) { baseTypo.scaled(fontScale / systemScale) }

    val rippleIndication = ripple(color = scheme.primary)
    CompositionLocalProvider(LocalIndication provides rippleIndication) {
        MaterialTheme(colorScheme = scheme, typography = typo, shapes = BrandShapes, content = content)
    }
}

private fun androidx.compose.ui.text.TextStyle.scaled(k: Float) = copy(
    fontSize = if (fontSize.isSpecified) fontSize * k else fontSize,
    lineHeight = if (lineHeight.isSpecified) lineHeight * k else lineHeight
)

private fun androidx.compose.material3.Typography.scaled(k: Float) = androidx.compose.material3.Typography(
    displayLarge = displayLarge.scaled(k), displayMedium = displayMedium.scaled(k), displaySmall = displaySmall.scaled(k),
    headlineLarge = headlineLarge.scaled(k), headlineMedium = headlineMedium.scaled(k), headlineSmall = headlineSmall.scaled(k),
    titleLarge = titleLarge.scaled(k), titleMedium = titleMedium.scaled(k), titleSmall = titleSmall.scaled(k),
    bodyLarge = bodyLarge.scaled(k), bodyMedium = bodyMedium.scaled(k), bodySmall = bodySmall.scaled(k),
    labelLarge = labelLarge.scaled(k), labelMedium = labelMedium.scaled(k), labelSmall = labelSmall.scaled(k)
)
