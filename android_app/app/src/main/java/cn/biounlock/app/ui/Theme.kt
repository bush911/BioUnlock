package cn.biounlock.app.ui

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import cn.biounlock.app.data.AppLanguage
import cn.biounlock.app.data.ThemeColor
import cn.biounlock.app.data.ThemeMode
import java.util.Locale

data class BioAccentSpec(
    val themeColor: ThemeColor,
    val swatchColor: Color,
    val lightPrimary: Color,
    val lightPrimaryContainer: Color,
    val lightOnPrimaryContainer: Color,
    val darkPrimary: Color,
    val darkPrimaryContainer: Color,
    val darkOnPrimaryContainer: Color,
)

val PRESET_ACCENTS: List<BioAccentSpec> = listOf(
    BioAccentSpec(
        themeColor = ThemeColor.EMERALD,
        swatchColor = Color(0xFF059669),
        lightPrimary = Color(0xFF059669),
        lightPrimaryContainer = Color(0xFFD1FAE5),
        lightOnPrimaryContainer = Color(0xFF065F46),
        darkPrimary = Color(0xFF10B981),
        darkPrimaryContainer = Color(0xFF064E3B),
        darkOnPrimaryContainer = Color(0xFFA7F3D0),
    ),
    BioAccentSpec(
        themeColor = ThemeColor.BLUE,
        swatchColor = Color(0xFF2563EB),
        lightPrimary = Color(0xFF2563EB),
        lightPrimaryContainer = Color(0xFFDBEAFE),
        lightOnPrimaryContainer = Color(0xFF1E40AF),
        darkPrimary = Color(0xFF3B82F6),
        darkPrimaryContainer = Color(0xFF1E3A8A),
        darkOnPrimaryContainer = Color(0xFFBFDBFE),
    ),
    BioAccentSpec(
        themeColor = ThemeColor.VIOLET,
        swatchColor = Color(0xFF7C3AED),
        lightPrimary = Color(0xFF7C3AED),
        lightPrimaryContainer = Color(0xFFEDE9FE),
        lightOnPrimaryContainer = Color(0xFF5B21B6),
        darkPrimary = Color(0xFFA78BFA),
        darkPrimaryContainer = Color(0xFF4C1D95),
        darkOnPrimaryContainer = Color(0xFFDDD6FE),
    ),
    BioAccentSpec(
        themeColor = ThemeColor.ROSE,
        swatchColor = Color(0xFFE11D48),
        lightPrimary = Color(0xFFE11D48),
        lightPrimaryContainer = Color(0xFFFFE4E6),
        lightOnPrimaryContainer = Color(0xFF9F1239),
        darkPrimary = Color(0xFFFB7185),
        darkPrimaryContainer = Color(0xFF881337),
        darkOnPrimaryContainer = Color(0xFFFECDD3),
    ),
    BioAccentSpec(
        themeColor = ThemeColor.AMBER,
        swatchColor = Color(0xFFD97706),
        lightPrimary = Color(0xFFD97706),
        lightPrimaryContainer = Color(0xFFFEF3C7),
        lightOnPrimaryContainer = Color(0xFF92400E),
        darkPrimary = Color(0xFFF59E0B),
        darkPrimaryContainer = Color(0xFF78350F),
        darkOnPrimaryContainer = Color(0xFFFDE68A),
    ),
    BioAccentSpec(
        themeColor = ThemeColor.SLATE,
        swatchColor = Color(0xFF475569),
        lightPrimary = Color(0xFF475569),
        lightPrimaryContainer = Color(0xFFE2E8F0),
        lightOnPrimaryContainer = Color(0xFF1E293B),
        darkPrimary = Color(0xFF94A3B8),
        darkPrimaryContainer = Color(0xFF334155),
        darkOnPrimaryContainer = Color(0xFFF1F5F9),
    ),
)

data class BioSemanticPalette(
    val isDark: Boolean,
    val iconCircleBg: Color,
    val cardAccentWash: Color,
    val lockedBadgeBg: Color,
    val lockedBadgeFg: Color,
    val unlockedBadgeBg: Color,
    val unlockedBadgeFg: Color,
    val warningText: Color,
)

val LocalBioPalette = staticCompositionLocalOf {
    BioSemanticPalette(
        isDark = true,
        iconCircleBg = Color(0xFF1F2B27),
        cardAccentWash = Color(0x1F10B981),
        lockedBadgeBg = Color(0xFF422006),
        lockedBadgeFg = Color(0xFFFDE68A),
        unlockedBadgeBg = Color(0xFF064E3B),
        unlockedBadgeFg = Color(0xFF6EE7B7),
        warningText = Color(0xFFFBBF24),
    )
}

fun buildBioColorScheme(
    context: Context,
    isDark: Boolean,
    themeColor: ThemeColor,
): ColorScheme {
    val accent = PRESET_ACCENTS.firstOrNull { it.themeColor == themeColor } ?: PRESET_ACCENTS.first()

    val primary: Color
    val onPrimary: Color
    val primaryContainer: Color
    val onPrimaryContainer: Color
    val secondary: Color
    val tertiary: Color

    if (themeColor == ThemeColor.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val dyn = if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        primary = dyn.primary
        onPrimary = dyn.onPrimary
        primaryContainer = dyn.primaryContainer
        onPrimaryContainer = dyn.onPrimaryContainer
        secondary = dyn.secondary
        tertiary = dyn.tertiary
    } else if (isDark) {
        primary = accent.darkPrimary
        onPrimary = Color.White
        primaryContainer = accent.darkPrimaryContainer
        onPrimaryContainer = accent.darkOnPrimaryContainer
        secondary = accent.darkPrimary
        tertiary = accent.darkPrimary
    } else {
        primary = accent.lightPrimary
        onPrimary = Color.White
        primaryContainer = accent.lightPrimaryContainer
        onPrimaryContainer = accent.lightOnPrimaryContainer
        secondary = accent.lightPrimary
        tertiary = accent.lightPrimary
    }

    return if (isDark) {
        darkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = secondary,
            onSecondary = Color(0xFF0B0F0E),
            secondaryContainer = Color(0xFF1F262B),
            onSecondaryContainer = Color(0xFFE2E8F0),
            tertiary = tertiary,
            onTertiary = Color(0xFF0B0F0E),
            tertiaryContainer = primaryContainer,
            onTertiaryContainer = onPrimaryContainer,
            background = Color(0xFF0A0D0F),
            onBackground = Color(0xFFF8FAFC),
            surface = Color(0xFF151A1E),
            onSurface = Color(0xFFF1F5F9),
            surfaceVariant = Color(0xFF1F262B),
            onSurfaceVariant = Color(0xFF94A3B8),
            surfaceTint = primary,
            surfaceBright = Color(0xFF283037),
            surfaceDim = Color(0xFF080A0C),
            surfaceContainerLowest = Color(0xFF07090B),
            surfaceContainerLow = Color(0xFF151A1E),
            surfaceContainer = Color(0xFF151A1E),
            surfaceContainerHigh = Color(0xFF1F262B),
            surfaceContainerHighest = Color(0xFF283138),
            inverseSurface = Color(0xFFF1F5F9),
            inverseOnSurface = Color(0xFF151A1E),
            inversePrimary = accent.lightPrimary,
            outline = Color(0xFF2D373E),
            outlineVariant = Color(0xFF242C32),
            error = Color(0xFFF87171),
            onError = Color(0xFF450A0A),
            errorContainer = Color(0xFF450A0A),
            onErrorContainer = Color(0xFFFCA5A5),
        )
    } else {
        lightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = secondary,
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFEEF1F4),
            onSecondaryContainer = Color(0xFF1E293B),
            tertiary = tertiary,
            onTertiary = Color.White,
            tertiaryContainer = primaryContainer,
            onTertiaryContainer = onPrimaryContainer,
            background = Color(0xFFF3F5F5),
            onBackground = Color(0xFF111827),
            surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF111827),
            surfaceVariant = Color(0xFFEEF1F4),
            onSurfaceVariant = Color(0xFF64748B),
            surfaceTint = primary,
            surfaceBright = Color(0xFFFFFFFF),
            surfaceDim = Color(0xFFE5E9EC),
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = Color(0xFFFFFFFF),
            surfaceContainer = Color(0xFFFFFFFF),
            surfaceContainerHigh = Color(0xFFEEF1F4),
            surfaceContainerHighest = Color(0xFFE5E9EC),
            inverseSurface = Color(0xFF151A1E),
            inverseOnSurface = Color(0xFFF1F5F9),
            inversePrimary = accent.darkPrimary,
            outline = Color(0xFFD1D5DB),
            outlineVariant = Color(0xFFEAECEF),
            error = Color(0xFFDC2626),
            onError = Color.White,
            errorContainer = Color(0xFFFEE2E2),
            onErrorContainer = Color(0xFF991B1B),
        )
    }
}

@Composable
fun BioUnlockTheme(
    themeMode: ThemeMode,
    themeColor: ThemeColor = ThemeColor.EMERALD,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val colorScheme = buildBioColorScheme(context = context, isDark = isDark, themeColor = themeColor)
    val semantic = if (isDark) {
        BioSemanticPalette(
            isDark = true,
            iconCircleBg = Color(0xFF1F262B),
            cardAccentWash = colorScheme.primary.copy(alpha = 0.12f),
            lockedBadgeBg = Color(0xFF422006),
            lockedBadgeFg = Color(0xFFFDE68A),
            unlockedBadgeBg = Color(0xFF064E3B),
            unlockedBadgeFg = Color(0xFF6EE7B7),
            warningText = Color(0xFFFBBF24),
        )
    } else {
        BioSemanticPalette(
            isDark = false,
            iconCircleBg = Color(0xFFF1F4F6),
            cardAccentWash = colorScheme.primary.copy(alpha = 0.08f),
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
