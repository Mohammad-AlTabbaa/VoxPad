package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val VoxPadDarkColorScheme = darkColorScheme(
    primary = DarkIndigoPrimary,
    onPrimary = OnDarkIndigoPrimary,
    primaryContainer = DarkIndigoContainer,
    onPrimaryContainer = OnDarkIndigoContainer,
    secondary = DarkTealSecondary,
    onSecondary = OnDarkTealSecondary,
    secondaryContainer = DarkTealContainer,
    onSecondaryContainer = OnDarkTealContainer,
    tertiary = DarkVioletTertiary,
    onTertiary = OnDarkVioletTertiary,
    tertiaryContainer = DarkVioletContainer,
    onTertiaryContainer = OnDarkVioletContainer,
    background = DarkBg,
    surface = DarkSurface,
    surfaceContainerHigh = DarkSurfaceHigh,
    outline = DarkOutline
)

private val VoxPadLightColorScheme = lightColorScheme(
    primary = SlateIndigoPrimary,
    onPrimary = OnSlateIndigoPrimary,
    primaryContainer = SlateIndigoContainer,
    onPrimaryContainer = OnSlateIndigoContainer,
    secondary = TealSecondary,
    onSecondary = OnTealSecondary,
    secondaryContainer = TealContainer,
    onSecondaryContainer = OnTealContainer,
    tertiary = VioletTertiary,
    onTertiary = OnVioletTertiary,
    tertiaryContainer = VioletContainer,
    onTertiaryContainer = OnVioletContainer,
    background = LightBg,
    surface = LightSurface,
    surfaceContainerHigh = LightSurfaceHigh,
    outline = LightOutline
)

@Composable
fun VoxPadTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> VoxPadDarkColorScheme
        else -> VoxPadLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = VoxPadTypography,
        content = content
    )
}
