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

private val BrandShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

/** mode: system | light | dark | material ألوان خلفية الجوال */
@Composable
fun QalabTheme(mode: String, content: @Composable () -> Unit) {
    val sys = isSystemInDarkTheme()
    val dark = when (mode) { "dark" -> true; "light" -> false; else -> sys }
    val ctx = LocalContext.current
    val scheme = when {
        mode == "material" && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> BrandDark
        else -> BrandLight
    }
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
    val typo = remember(AppFont.rev) { AppFont.family?.let { androidx.compose.material3.Typography().withFont(it) } ?: androidx.compose.material3.Typography() }
    
    val rippleIndication = ripple(
        color = scheme.primary
    )
    
    CompositionLocalProvider(LocalIndication provides rippleIndication) {
        MaterialTheme(colorScheme = scheme, typography = typo, shapes = BrandShapes, content = content)
    }
}
