package cn.biounlock.app.ui

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import cn.biounlock.app.data.AppLanguage
import cn.biounlock.app.data.ThemeMode
import java.util.Locale

data class BioSemanticPalette(
    val isDark: Boolean,
    val lockedBadgeBg: Color,
    val lockedBadgeFg: Color,
    val unlockedBadgeBg: Color,
    val unlockedBadgeFg: Color,
    val warningText: Color,
)

val LocalBioPalette = staticCompositionLocalOf {
    BioSemanticPalette(
        isDark = true,
        lockedBadgeBg = Color(0xFF422006),
        lockedBadgeFg = Color(0xFFFDE68A),
        unlockedBadgeBg = Color(0xFF064E3B),
        unlockedBadgeFg = Color(0xFF6EE7B7),
        warningText = Color(0xFFFBBF24),
    )
}

private val BioDarkColorScheme = darkColorScheme(
    primary = Color(0xFF10B981),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF064E3B),
    onPrimaryContainer = Color(0xFFA7F3D0),
    secondary = Color(0xFF34D399),
    onSecondary = Color(0xFF022C22),
    secondaryContainer = Color(0xFF1B2B2E),
    onSecondaryContainer = Color(0xFFCBD5E1),
    tertiary = Color(0xFF2DD4BF),
    onTertiary = Color(0xFF042F2E),
    tertiaryContainer = Color(0xFF115E59),
    onTertiaryContainer = Color(0xFF99F6E4),
    background = Color(0xFF0B1114),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xFF121C1E),
    onSurface = Color(0xFFE2E8F0),
    surfaceVariant = Color(0xFF1C2A2E),
    onSurfaceVariant = Color(0xFF94A3B8),
    surfaceTint = Color(0xFF10B981),
    surfaceBright = Color(0xFF233236),
    surfaceDim = Color(0xFF090E10),
    surfaceContainerLowest = Color(0xFF080D0F),
    surfaceContainerLow = Color(0xFF111A1C),
    surfaceContainer = Color(0xFF162225),
    surfaceContainerHigh = Color(0xFF1C2A2E),
    surfaceContainerHighest = Color(0xFF233438),
    inverseSurface = Color(0xFFE6EFEC),
    inverseOnSurface = Color(0xFF121C1E),
    inversePrimary = Color(0xFF059669),
    outline = Color(0xFF31444A),
    outlineVariant = Color(0xFF243439),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF450A0A),
    onErrorContainer = Color(0xFFFCA5A5),
)

private val BioLightColorScheme = lightColorScheme(
    primary = Color(0xFF059669),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD1FAE5),
    onPrimaryContainer = Color(0xFF065F46),
    secondary = Color(0xFF10B981),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE4EFEA),
    onSecondaryContainer = Color(0xFF134E4A),
    tertiary = Color(0xFF0D9488),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFCCFBF1),
    onTertiaryContainer = Color(0xFF115E59),
    background = Color(0xFFF4F7F6),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1E293B),
    surfaceVariant = Color(0xFFE6EFEC),
    onSurfaceVariant = Color(0xFF475569),
    surfaceTint = Color(0xFF059669),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFE2EAE7),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7FAF9),
    surfaceContainer = Color(0xFFEFF5F3),
    surfaceContainerHigh = Color(0xFFE8F0ED),
    surfaceContainerHighest = Color(0xFFDFEAE6),
    inverseSurface = Color(0xFF121C1E),
    inverseOnSurface = Color(0xFFE6EFEC),
    inversePrimary = Color(0xFF10B981),
    outline = Color(0xFFCBD5D1),
    outlineVariant = Color(0xFFDCE5E2),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF991B1B),
)

@Composable
fun BioUnlockTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit,
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val colorScheme = if (isDark) BioDarkColorScheme else BioLightColorScheme
    val semantic = if (isDark) {
        BioSemanticPalette(
            isDark = true,
            lockedBadgeBg = Color(0xFF422006),
            lockedBadgeFg = Color(0xFFFDE68A),
            unlockedBadgeBg = Color(0xFF064E3B),
            unlockedBadgeFg = Color(0xFF6EE7B7),
            warningText = Color(0xFFFBBF24),
        )
    } else {
        BioSemanticPalette(
            isDark = false,
            lockedBadgeBg = Color(0xFFFEF3C7),
            lockedBadgeFg = Color(0xFF92400E),
            unlockedBadgeBg = Color(0xFFD1FAE5),
            unlockedBadgeFg = Color(0xFF065F46),
            warningText = Color(0xFFB45309),
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.setDecorFitsSystemWindows(window, false)
            @Suppress("DEPRECATION")
            window.statusBarColor = Color.Transparent.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.Transparent.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !isDark
            controller.isAppearanceLightNavigationBars = !isDark
        }
    }

    CompositionLocalProvider(LocalBioPalette provides semantic) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}

fun getLocalizedResources(context: Context, language: AppLanguage): Resources {
    val targetLocale = when (language) {
        AppLanguage.SYSTEM -> return context.resources
        AppLanguage.ZH -> Locale.SIMPLIFIED_CHINESE
        AppLanguage.EN -> Locale.ENGLISH
    }
    val config = Configuration(context.resources.configuration)
    config.setLocale(targetLocale)
    return context.createConfigurationContext(config).resources
}
