package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val XenonDarkColorScheme =
    darkColorScheme(
        primary = EmeraldPrimary,
        onPrimary = EmeraldOnPrimary,
        primaryContainer = EmeraldPrimaryContainer,
        onPrimaryContainer = EmeraldOnPrimaryContainer,
        secondary = CyanSecondary,
        onSecondary = CyanOnSecondary,
        secondaryContainer = CyanSecondaryContainer,
        onSecondaryContainer = CyanOnSecondaryContainer,
        tertiary = AmberTertiary,
        onTertiary = AmberOnTertiary,
        tertiaryContainer = AmberTertiaryContainer,
        onTertiaryContainer = AmberOnTertiaryContainer,
        background = ObsidianBg,
        onBackground = SlateOnSurface,
        surface = ObsidianSurface,
        onSurface = SlateOnSurface,
        surfaceVariant = ObsidianContainerHigh,
        onSurfaceVariant = SlateOnSurfaceVariant,
        surfaceContainerLowest = ObsidianBg,
        surfaceContainerLow = ObsidianContainerLow,
        surfaceContainer = ObsidianContainer,
        surfaceContainerHigh = ObsidianContainerHigh,
        surfaceContainerHighest = ObsidianContainerHighest,
        outline = SlateOutline,
        outlineVariant = SlateOutlineVariant,
        error = ErrorRed,
        errorContainer = ErrorContainerDark,
        onErrorContainer = OnErrorContainerDark,
    )

private val XenonShapes =
    Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(20.dp),
        extraLarge = RoundedCornerShape(28.dp),
    )

@Composable
fun XenonPulseTheme(content: @Composable () -> Unit) {
  MaterialTheme(
      colorScheme = XenonDarkColorScheme,
      typography = Typography,
      shapes = XenonShapes,
      content = content,
  )
}
