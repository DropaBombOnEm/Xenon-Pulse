package com.example

import com.example.ui.theme.ThemeStyle
import com.example.ui.theme.XenonStyles
import androidx.compose.ui.unit.isSpecified
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeStyleTest {
  @Test
  fun everyThemeHasASpecAndUniqueLook() {
    val specs = ThemeStyle.entries.map { XenonStyles.forTheme(it) }
    assertEquals(5, specs.size)
    assertEquals(5, specs.map { it.nav to it.backdrop }.toSet().size)
    assertTrue(!specs.single { it.theme == ThemeStyle.XBOX_360 }.isLight)
  }

  @Test
  fun defaultIsNamedDefaultXenonAndUnknownFallsBack() {
    assertEquals("Default/Xenon", ThemeStyle.DEFAULT_XENON.label)
    assertEquals(ThemeStyle.DEFAULT_XENON, ThemeStyle.fromName("nope"))
    assertEquals(ThemeStyle.XBOX_SERIES, ThemeStyle.fromName("XBOX_SERIES"))
  }

  @Test
  fun everyTitleStyleHasFiniteLetterSpacing() {
    // Unspecified spacing is NaN; adding to it once made titles vanish in every restyled theme.
    for (theme in ThemeStyle.entries) {
      val t = XenonStyles.forTheme(theme).typography
      listOf(t.displaySmall, t.headlineMedium, t.headlineSmall, t.titleLarge, t.titleMedium, t.titleSmall).forEach {
        val ls = it.letterSpacing
        assertTrue("$theme has NaN spacing", !ls.isSpecified || !ls.value.isNaN())
      }
    }
  }

  @Test
  fun x360DefaultsToDarkAndLightIsOptional() {
    assertTrue(!XenonStyles.forTheme(ThemeStyle.XBOX_360).isLight)
    assertTrue(XenonStyles.forTheme(ThemeStyle.XBOX_360, x360Dark = false).isLight)
    assertTrue(!XenonStyles.forTheme(ThemeStyle.XBOX_ONE, x360Dark = false).isLight)
  }

  @Test
  fun topDockIsOffByDefaultForEveryTheme() {
    ThemeStyle.entries.forEach {
      assertTrue(!XenonStyles.forTheme(it).topDock)
      assertTrue(XenonStyles.forTheme(it, topDock = true).topDock)
    }
  }
}
