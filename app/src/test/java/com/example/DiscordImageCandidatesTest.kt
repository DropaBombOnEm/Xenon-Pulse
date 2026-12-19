package com.example

import com.example.data.local.DiscordCardText
import com.example.data.local.DiscordSettings
import com.example.model.GamePlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscordImageCandidatesTest {

  private val settings = DiscordSettings(enabled = true, applicationId = "123456789012345678")

  private fun og(title: String = "BloodRayne 2", tid: String = "4D4A000D") =
      DiscordCardText.imageCandidates(null, tid, title, GamePlatform.OG_XBOX, settings)

  @Test
  fun `a custom https image wins over every source`() {
    val urls =
        DiscordCardText.imageCandidates(
            boxartUrl = null,
            titleId = "4D4A000D",
            title = "BloodRayne 2",
            platform = GamePlatform.OG_XBOX,
            settings = settings.copy(customImageUrl = "https://example.com/a.png"),
        )

    assertEquals(listOf("https://example.com/a.png"), urls)
  }

  @Test
  fun `og titles skip x360db and use the og libretro repo`() {
    val urls = og()

    assertFalse(urls.any { it.contains("x360db") })
    assertEquals(
        "https://raw.githubusercontent.com/libretro-thumbnails/Microsoft_-_Xbox/master/Named_Boxarts/BloodRayne%202%20(USA).png",
        urls.first(),
    )
    assertTrue(urls.drop(1).dropLast(1).all { it.contains("Microsoft_-_Xbox/") })
    assertEquals(DiscordCardText.FALLBACK_ARTWORK_URL, urls.last())
  }

  @Test
  fun `360 titles try x360db by title id before the 360 libretro repo`() {
    val urls =
        DiscordCardText.imageCandidates(
            null,
            "4D5307D5",
            "Gears of War",
            GamePlatform.XBOX_360,
            settings,
        )

    assertEquals(
        "https://raw.githubusercontent.com/xenia-manager/x360db/main/titles/4D5307D5/artwork/boxart.jpg",
        urls.first(),
    )
    assertTrue(urls.any { it.contains("Microsoft_-_Xbox_360/") })
  }

  @Test
  fun `names are sanitized into a libretro filename`() {
    val urls = og(title = "Halo: Combat Evolved")

    assertEquals(
        "https://raw.githubusercontent.com/libretro-thumbnails/Microsoft_-_Xbox/master/Named_Boxarts/Halo%20Combat%20Evolved%20(USA).png",
        urls.first(),
    )
  }

  @Test
  fun `boxart can be switched off and hosts never resolve artwork`() {
    assertTrue(og().isNotEmpty())
    assertTrue(
        DiscordCardText
            .imageCandidates(null, "4D4A000D", "BloodRayne 2", GamePlatform.OG_XBOX, settings.copy(showBoxart = false))
            .isEmpty()
    )
    assertEquals(
        listOf(DiscordCardText.FALLBACK_ARTWORK_URL),
        DiscordCardText.imageCandidates(
            null,
            "FFFE07D2",
            "Original Xbox game (via XeFu)",
            GamePlatform.OG_XBOX,
            settings,
        ),
    )
  }

  @Test
  fun `an og title id prefers the mobcat og icon when toggled on`() {
    val urls =
        DiscordCardText.imageCandidates(
            null,
            "4D4A000D",
            "BloodRayne 2",
            GamePlatform.OG_XBOX,
            settings.copy(useOneToOneIcons = true),
        )

    assertEquals(
        "https://raw.githubusercontent.com/MobCat/MobCats-original-xbox-game-list/main/icon/4D4A/4D4A000D.png",
        urls.first(),
    )
    assertTrue(urls.drop(1).dropLast(1).all { it.contains("Microsoft_-_Xbox/") })
    assertEquals(DiscordCardText.FALLBACK_ARTWORK_URL, urls.last())
  }

  @Test
  fun `a 360 title id prefers the mobcat 360 icon when toggled on`() {
    val urls =
        DiscordCardText.imageCandidates(
            null,
            "4D5307D5",
            "Gears of War",
            GamePlatform.XBOX_360,
            settings.copy(useOneToOneIcons = true),
        )

    assertEquals(
        "https://raw.githubusercontent.com/MobCat/MobCats-xbox-360-game-list/main/icon/4D53/4D5307D5.png",
        urls.first(),
    )
  }

  @Test
  fun `icon toggle still works when boxart is switched off`() {
    val urls =
        DiscordCardText.imageCandidates(
            null,
            "4D4A000D",
            "BloodRayne 2",
            GamePlatform.OG_XBOX,
            settings.copy(showBoxart = false, useOneToOneIcons = true),
        )

    assertTrue(urls.first().contains("MobCat"))
    assertEquals(DiscordCardText.FALLBACK_ARTWORK_URL, urls.last())
  }
}
