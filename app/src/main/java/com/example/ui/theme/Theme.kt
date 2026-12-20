package com.example.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember

@Composable
fun XenonPulseTheme(
    themeStyle: ThemeStyle = ThemeStyle.DEFAULT_XENON,
    x360Dark: Boolean = true,
    topDock: Boolean = false,
    content: @Composable () -> Unit,
) {
  val style = remember(themeStyle, x360Dark, topDock) { XenonStyles.forTheme(themeStyle, x360Dark, topDock) }
  CompositionLocalProvider(LocalXenonStyle provides style) {
    MaterialTheme(
        colorScheme = style.colorScheme,
        typography = style.typography,
        shapes = style.shapes,
        content = {
          // Text placed straight on the app background (not inside a Surface) must still follow the theme.
          CompositionLocalProvider(LocalContentColor provides style.colorScheme.onBackground, content = content)
        },
    )
  }
}
