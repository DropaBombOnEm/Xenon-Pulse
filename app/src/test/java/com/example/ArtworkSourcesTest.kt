package com.example

import com.example.data.ArtworkSources
import com.example.model.GamePlatform
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkSourcesTest {

  private fun og(title: String, alternate: String? = null) =
      ArtworkSources.candidates(
          boxartUrl = null,
          titleId = "5454000E",
          title = title,
          platform = GamePlatform.OG_XBOX,
          alternateTitle = alternate,
      )

  @Test
  fun `arabic numerals also try the roman spelling`() {
    val urls = og("Grand Theft Auto 3")

    assertTrue(
        urls.contains(
            "https://raw.githubusercontent.com/libretro-thumbnails/Microsoft_-_Xbox/master/Named_Boxarts/Grand%20Theft%20Auto%20III%20(USA).png"
        )
    )
  }

  @Test
  fun `roman numerals also try the arabic spelling`() {
    val urls = og("Grand Theft Auto III")

    assertTrue(urls.any { it.contains("Grand%20Theft%20Auto%203%20(USA).png") })
  }

  @Test
  fun `the console-reported name is tried alongside the catalogue name`() {
    val urls = og("GTA 3", alternate = "Grand Theft Auto III")

    assertTrue(urls.any { it.contains("Grand%20Theft%20Auto%20III%20(USA).png") })
  }

  @Test
  fun `subtitle punctuation is normalised`() {
    val urls = og("Grand Theft Auto: San Andreas")

    assertTrue(urls.any { it.contains("Grand%20Theft%20Auto%20-%20San%20Andreas%20(USA).png") })
  }

  @Test
  fun `og titles never fall back to the 360-only database`() {
    assertFalse(og("Grand Theft Auto 3").any { it.contains("x360db") })
  }
}
