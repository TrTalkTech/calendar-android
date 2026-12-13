package com.example.calendar.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.example.calendar.data.AppAccentColor
import com.example.calendar.data.AppThemeMode

@Composable
fun CalendarTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    accentColor: AppAccentColor = AppAccentColor.RED,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> systemDark
    }
    val palette = (if (darkTheme) MacColorPalette.Dark else MacColorPalette.Light)
        .withAccent(accentColor, darkTheme)
    val onAccent = accentColor.onComposeColor(darkTheme)
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = palette.accentBlue,
            onPrimary = onAccent,
            primaryContainer = palette.accentBlue.copy(alpha = 0.24f),
            onPrimaryContainer = palette.primaryLabel,
            secondary = palette.secondaryLabel,
            onSecondary = Color.White,
            tertiary = palette.todayRed,
            background = palette.windowBackground,
            onBackground = palette.primaryLabel,
            surface = palette.contentBackground,
            onSurface = palette.primaryLabel,
            surfaceVariant = palette.segmentBackground,
            onSurfaceVariant = palette.secondaryLabel,
            outline = palette.separator,
        )
    } else {
        lightColorScheme(
            primary = palette.accentBlue,
            onPrimary = onAccent,
            primaryContainer = palette.accentBlue.copy(alpha = 0.12f),
            onPrimaryContainer = palette.primaryLabel,
            secondary = palette.secondaryLabel,
            onSecondary = Color.White,
            tertiary = palette.todayRed,
            background = palette.windowBackground,
            onBackground = palette.primaryLabel,
            surface = palette.contentBackground,
            onSurface = palette.primaryLabel,
            surfaceVariant = palette.segmentBackground,
            onSurfaceVariant = palette.secondaryLabel,
            outline = palette.separator,
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            val controller = WindowCompat.getInsetsController(window, view)
            // Light chrome → dark status/nav icons (matches Messages Theme).
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalMacColorPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MacTypography,
            content = content,
        )
    }
}
