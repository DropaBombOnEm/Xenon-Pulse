package com.example.ui.theme

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.example.R
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

/** The selectable app looks. [label] is what the Settings picker shows. */
enum class ThemeStyle(val label: String, val tagline: String) {
  DEFAULT_XENON("Default/Xenon", "Dark obsidian, emerald accents, soft cards"),
  OG_XBOX("OG Xbox", "Black and toxic green, bevelled panels, glowing selection"),
  XBOX_360("Xbox 360", "Bright blades, glossy panels, lime accents"),
  XBOX_ONE("Xbox One", "Flat charcoal tiles, sharp corners, underline selection"),
  XBOX_SERIES("Xbox Series", "Glassy dark surfaces, big radii, floating pill navigation");

  companion object {
    fun fromName(name: String?): ThemeStyle =
        entries.firstOrNull { it.name == name } ?: DEFAULT_XENON
  }
}

enum class NavStyle {
  /** Material bottom bar. */
  STANDARD,
  /** Dark bar with a glowing selection bar above the active item. */
  BEVEL,
  /** Rounded tab strip, like the 360 Blades. */
  BLADES,
  /** Flat tiles with an underline under the active one. */
  TILES,
  /** Floating rounded pill. */
  PILL,
}

enum class BackdropStyle { SOLID, OG_ORBS, GLOSS, FLAT, GLOW }

/** Everything that makes a theme more than a palette: shape language, navigation and backdrop. */
data class XenonStyle(
    val theme: ThemeStyle,
    val colorScheme: ColorScheme,
    val typography: Typography,
    val shapes: Shapes,
    val isLight: Boolean,
    val nav: NavStyle,
    val backdrop: BackdropStyle,
    val uppercaseTitles: Boolean,
    /** Turns a design corner radius into this theme's shape: round, cut, sharp or extra round. */
    val shapeFor: (Dp) -> Shape,
    /** Navigation sits in the top bar instead of the bottom (user switch; bottom by default). */
    val topDock: Boolean = false,
)

val LocalXenonStyle = compositionLocalOf { XenonStyles.forTheme(ThemeStyle.DEFAULT_XENON) }

/** A theme-aware replacement for a hard-coded `RoundedCornerShape(radius)`. */
@Composable fun xenonShape(radius: Dp): Shape = LocalXenonStyle.current.shapeFor(radius)

/** Console fonts. Segoe UI (Xbox One / Series) ships as Regular and Bold; lighter weights use Regular, semibold uses Bold. */
private val OgFont = FontFamily(Font(R.font.og_xbox_regular, FontWeight.Normal), Font(R.font.og_xbox_bold, FontWeight.Bold))
private val X360Font = FontFamily(Font(R.font.x360, FontWeight.Normal), Font(R.font.x360, FontWeight.Bold))
private val SegoeFont =
    FontFamily(
        Font(R.font.segoe_ui_regular, FontWeight.Light),
        Font(R.font.segoe_ui_regular, FontWeight.Normal),
        Font(R.font.segoe_ui_regular, FontWeight.Medium),
        Font(R.font.segoe_ui_bold, FontWeight.SemiBold),
        Font(R.font.segoe_ui_bold, FontWeight.Bold),
    )

private fun Typography.withFamily(family: FontFamily): Typography =
    copy(
        displayLarge = displayLarge.copy(fontFamily = family),
        displayMedium = displayMedium.copy(fontFamily = family),
        displaySmall = displaySmall.copy(fontFamily = family),
        headlineLarge = headlineLarge.copy(fontFamily = family),
        headlineMedium = headlineMedium.copy(fontFamily = family),
        headlineSmall = headlineSmall.copy(fontFamily = family),
        titleLarge = titleLarge.copy(fontFamily = family),
        titleMedium = titleMedium.copy(fontFamily = family),
        titleSmall = titleSmall.copy(fontFamily = family),
        bodyLarge = bodyLarge.copy(fontFamily = family),
        bodyMedium = bodyMedium.copy(fontFamily = family),
        bodySmall = bodySmall.copy(fontFamily = family),
        labelLarge = labelLarge.copy(fontFamily = family),
        labelMedium = labelMedium.copy(fontFamily = family),
        labelSmall = labelSmall.copy(fontFamily = family),
    )

private fun Typography.restyle(
    letterSpacingExtra: Float = 0f,
    titleWeight: FontWeight? = null,
): Typography {
  fun androidx.compose.ui.text.TextStyle.t(isTitle: Boolean) =
      copy(
          // Unspecified spacing has a NaN value; adding to it made the title styles NaN and the text vanished.
          letterSpacing = ((if (letterSpacing.isSpecified) letterSpacing.value else 0f) + letterSpacingExtra).sp,
          fontWeight = if (isTitle && titleWeight != null) titleWeight else fontWeight,
      )
  return copy(
      displaySmall = displaySmall.t(true),
      headlineMedium = headlineMedium.t(true),
      headlineSmall = headlineSmall.t(true),
      titleLarge = titleLarge.t(true),
      titleMedium = titleMedium.t(true),
      titleSmall = titleSmall.t(true),
  )
}

object XenonStyles {
  private val xenonShapes =
      Shapes(
          extraSmall = RoundedCornerShape(8.dp),
          small = RoundedCornerShape(12.dp),
          medium = RoundedCornerShape(16.dp),
          large = RoundedCornerShape(20.dp),
          extraLarge = RoundedCornerShape(28.dp),
      )

  private fun scaledRounded(scale: Float) =
      Shapes(
          extraSmall = RoundedCornerShape((8 * scale).dp),
          small = RoundedCornerShape((12 * scale).dp),
          medium = RoundedCornerShape((16 * scale).dp),
          large = RoundedCornerShape((20 * scale).dp),
          extraLarge = RoundedCornerShape((28 * scale).dp),
      )

  private val ogShapes =
      Shapes(
          extraSmall = CutCornerShape(4.dp),
          small = CutCornerShape(topStart = 8.dp, bottomEnd = 8.dp),
          medium = CutCornerShape(topStart = 12.dp, bottomEnd = 12.dp),
          large = CutCornerShape(topStart = 16.dp, bottomEnd = 16.dp),
          extraLarge = CutCornerShape(topStart = 20.dp, bottomEnd = 20.dp),
      )

  private val oneShapes =
      Shapes(
          extraSmall = RoundedCornerShape(0.dp),
          small = RoundedCornerShape(0.dp),
          medium = RoundedCornerShape(0.dp),
          large = RoundedCornerShape(0.dp),
          extraLarge = RoundedCornerShape(0.dp),
      )

  private val xenonScheme =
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

  private val ogScheme =
      darkColorScheme(
          primary = Color(0xFF8CD21F),
          onPrimary = Color(0xFF0B1A00),
          primaryContainer = Color(0xFF1F3A0A),
          onPrimaryContainer = Color(0xFFCDF58A),
          secondary = Color(0xFF5FB04A),
          onSecondary = Color(0xFF05140A),
          secondaryContainer = Color(0xFF16301A),
          onSecondaryContainer = Color(0xFFB6EDA6),
          tertiary = Color(0xFFD7E04A),
          onTertiary = Color(0xFF1C1E00),
          tertiaryContainer = Color(0xFF3A3D0C),
          onTertiaryContainer = Color(0xFFF0F59A),
          background = Color(0xFF050805),
          onBackground = Color(0xFFE4EEDC),
          surface = Color(0xFF0B110B),
          onSurface = Color(0xFFE4EEDC),
          surfaceVariant = Color(0xFF1B2A19),
          onSurfaceVariant = Color(0xFF9DB594),
          surfaceContainerLowest = Color(0xFF050805),
          surfaceContainerLow = Color(0xFF0C130C),
          surfaceContainer = Color(0xFF121C12),
          surfaceContainerHigh = Color(0xFF192619),
          surfaceContainerHighest = Color(0xFF223221),
          outline = Color(0xFF3E5A39),
          outlineVariant = Color(0xFF263A23),
          error = Color(0xFFFF6B5E),
          errorContainer = Color(0xFF4A1612),
          onErrorContainer = Color(0xFFFFD2CC),
      )

  private val x360Scheme =
      lightColorScheme(
          primary = Color(0xFF3F8F1B),
          onPrimary = Color(0xFFFFFFFF),
          primaryContainer = Color(0xFFD5F0BE),
          onPrimaryContainer = Color(0xFF123300),
          secondary = Color(0xFF5E6A75),
          onSecondary = Color(0xFFFFFFFF),
          secondaryContainer = Color(0xFFDDE3E9),
          onSecondaryContainer = Color(0xFF1B2329),
          tertiary = Color(0xFF8A6D00),
          onTertiary = Color(0xFFFFFFFF),
          tertiaryContainer = Color(0xFFFFEFB3),
          onTertiaryContainer = Color(0xFF2A2000),
          background = Color(0xFFE6E9EC),
          onBackground = Color(0xFF1E2327),
          surface = Color(0xFFF6F7F8),
          onSurface = Color(0xFF1E2327),
          surfaceVariant = Color(0xFFDDE1E5),
          onSurfaceVariant = Color(0xFF4A535B),
          surfaceContainerLowest = Color(0xFFFFFFFF),
          surfaceContainerLow = Color(0xFFF1F3F5),
          surfaceContainer = Color(0xFFEAEDF0),
          surfaceContainerHigh = Color(0xFFE2E6EA),
          surfaceContainerHighest = Color(0xFFD8DDE2),
          outline = Color(0xFF8B959E),
          outlineVariant = Color(0xFFC3CAD0),
          error = Color(0xFFB3261E),
          errorContainer = Color(0xFFF9DEDC),
          onErrorContainer = Color(0xFF410E0B),
      )

  /** Xbox 360 dark: charcoal glass with the same lime accent as the light look. */
  private val x360DarkScheme =
      darkColorScheme(
          primary = Color(0xFF7FD135),
          onPrimary = Color(0xFF0E2400),
          primaryContainer = Color(0xFF2B4A12),
          onPrimaryContainer = Color(0xFFD2F5B0),
          secondary = Color(0xFFA9B4BE),
          onSecondary = Color(0xFF12181D),
          secondaryContainer = Color(0xFF353E46),
          onSecondaryContainer = Color(0xFFDDE3E9),
          tertiary = Color(0xFFE6C34A),
          onTertiary = Color(0xFF2A2000),
          tertiaryContainer = Color(0xFF4A3B00),
          onTertiaryContainer = Color(0xFFFFEFB3),
          background = Color(0xFF14181B),
          onBackground = Color(0xFFE6E9EC),
          surface = Color(0xFF1B2024),
          onSurface = Color(0xFFE6E9EC),
          surfaceVariant = Color(0xFF2B3238),
          onSurfaceVariant = Color(0xFFAAB3BB),
          surfaceContainerLowest = Color(0xFF101315),
          surfaceContainerLow = Color(0xFF1A1F22),
          surfaceContainer = Color(0xFF21272B),
          surfaceContainerHigh = Color(0xFF2A3136),
          surfaceContainerHighest = Color(0xFF343C42),
          outline = Color(0xFF6D7881),
          outlineVariant = Color(0xFF3A444C),
          error = Color(0xFFFF6B5E),
          errorContainer = Color(0xFF4A1612),
          onErrorContainer = Color(0xFFFFD2CC),
      )

  private val oneScheme =
      darkColorScheme(
          primary = Color(0xFF54B848),
          onPrimary = Color(0xFF031A02),
          primaryContainer = Color(0xFF0E5A0E),
          onPrimaryContainer = Color(0xFFC8F2C0),
          secondary = Color(0xFFB8BEC4),
          onSecondary = Color(0xFF16191C),
          secondaryContainer = Color(0xFF3A3F44),
          onSecondaryContainer = Color(0xFFE3E6E9),
          tertiary = Color(0xFFF2B01E),
          onTertiary = Color(0xFF2B1D00),
          tertiaryContainer = Color(0xFF4A3500),
          onTertiaryContainer = Color(0xFFFFE3A0),
          background = Color(0xFF181818),
          onBackground = Color(0xFFF2F2F2),
          surface = Color(0xFF202020),
          onSurface = Color(0xFFF2F2F2),
          surfaceVariant = Color(0xFF333333),
          onSurfaceVariant = Color(0xFFB4B4B4),
          surfaceContainerLowest = Color(0xFF141414),
          surfaceContainerLow = Color(0xFF1E1E1E),
          surfaceContainer = Color(0xFF262626),
          surfaceContainerHigh = Color(0xFF2F2F2F),
          surfaceContainerHighest = Color(0xFF3A3A3A),
          outline = Color(0xFF6B6B6B),
          outlineVariant = Color(0xFF3F3F3F),
          error = Color(0xFFFF5E55),
          errorContainer = Color(0xFF4C1B18),
          onErrorContainer = Color(0xFFFFD6D2),
      )

  private val seriesScheme =
      darkColorScheme(
          primary = Color(0xFF3EE08A),
          onPrimary = Color(0xFF00220F),
          primaryContainer = Color(0xFF0C4A2A),
          onPrimaryContainer = Color(0xFFB4F8D2),
          secondary = Color(0xFF3CD6E0),
          onSecondary = Color(0xFF00252A),
          secondaryContainer = Color(0xFF0B4147),
          onSecondaryContainer = Color(0xFFB7F1F6),
          tertiary = Color(0xFFB9A4FF),
          onTertiary = Color(0xFF1E1243),
          tertiaryContainer = Color(0xFF38295F),
          onTertiaryContainer = Color(0xFFE5DCFF),
          background = Color(0xFF080C0E),
          onBackground = Color(0xFFEAF2F2),
          surface = Color(0xFF0E1517),
          onSurface = Color(0xFFEAF2F2),
          surfaceVariant = Color(0xFF1D2A2D),
          onSurfaceVariant = Color(0xFF9FB4B7),
          surfaceContainerLowest = Color(0xFF080C0E),
          surfaceContainerLow = Color(0xFF111A1C),
          surfaceContainer = Color(0xFF16221F),
          surfaceContainerHigh = Color(0xFF1C2B2C),
          surfaceContainerHighest = Color(0xFF243537),
          outline = Color(0xFF3D5558),
          outlineVariant = Color(0xFF22353A),
          error = Color(0xFFFF7A70),
          errorContainer = Color(0xFF47191A),
          onErrorContainer = Color(0xFFFFD9D5),
      )

  private val specs: Map<ThemeStyle, XenonStyle> by lazy {
    mapOf(
        ThemeStyle.DEFAULT_XENON to
            XenonStyle(
                theme = ThemeStyle.DEFAULT_XENON,
                colorScheme = xenonScheme,
                typography = Typography,
                shapes = xenonShapes,
                isLight = false,
                nav = NavStyle.STANDARD,
                backdrop = BackdropStyle.SOLID,
                uppercaseTitles = false,
                shapeFor = { RoundedCornerShape(it) },
            ),
        ThemeStyle.OG_XBOX to
            XenonStyle(
                theme = ThemeStyle.OG_XBOX,
                colorScheme = ogScheme,
                typography = Typography.restyle(letterSpacingExtra = 1.1f, titleWeight = FontWeight.Bold).withFamily(OgFont),
                shapes = ogShapes,
                isLight = false,
                nav = NavStyle.BEVEL,
                backdrop = BackdropStyle.OG_ORBS,
                uppercaseTitles = true,
                shapeFor = { CutCornerShape(topStart = it, bottomEnd = it) },
            ),
        ThemeStyle.XBOX_360 to
            XenonStyle(
                theme = ThemeStyle.XBOX_360,
                colorScheme = x360Scheme,
                typography = Typography.restyle(letterSpacingExtra = 0.1f, titleWeight = FontWeight.SemiBold).withFamily(X360Font),
                shapes = scaledRounded(1.25f),
                isLight = true,
                nav = NavStyle.BLADES,
                backdrop = BackdropStyle.GLOSS,
                uppercaseTitles = false,
                shapeFor = { RoundedCornerShape(it * 1.4f) },
            ),
        ThemeStyle.XBOX_ONE to
            XenonStyle(
                theme = ThemeStyle.XBOX_ONE,
                colorScheme = oneScheme,
                typography = Typography.restyle(letterSpacingExtra = -0.1f, titleWeight = FontWeight.Normal).withFamily(SegoeFont),
                shapes = oneShapes,
                isLight = false,
                nav = NavStyle.TILES,
                backdrop = BackdropStyle.FLAT,
                uppercaseTitles = false,
                shapeFor = { RectangleShape },
            ),
        ThemeStyle.XBOX_SERIES to
            XenonStyle(
                theme = ThemeStyle.XBOX_SERIES,
                colorScheme = seriesScheme,
                typography = Typography.restyle(letterSpacingExtra = 0f, titleWeight = FontWeight.SemiBold).withFamily(SegoeFont),
                shapes = scaledRounded(1.5f),
                isLight = false,
                nav = NavStyle.PILL,
                backdrop = BackdropStyle.GLOW,
                uppercaseTitles = false,
                shapeFor = { RoundedCornerShape(it * 1.7f) },
            ),
    )
  }

  private val x360Dark: XenonStyle by lazy {
    specs.getValue(ThemeStyle.XBOX_360).copy(colorScheme = x360DarkScheme, isLight = false)
  }

  /**
   * The style for [theme]. Xbox 360 is the only theme with two looks: [x360Dark] (default) or light.
   * [topDock] moves navigation to the top bar for any theme.
   */
  fun forTheme(theme: ThemeStyle, x360Dark: Boolean = true, topDock: Boolean = false): XenonStyle {
    val base = if (theme == ThemeStyle.XBOX_360 && x360Dark) this.x360Dark else specs.getValue(theme)
    return if (topDock) base.copy(topDock = true) else base
  }
}
