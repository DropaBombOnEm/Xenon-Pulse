package com.example

import com.example.data.local.DiscordCardText
import com.example.data.local.DiscordImageMode
import com.example.data.local.DiscordSettings
import com.example.model.GamePlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscordImageCandidatesTest {
  private val base = DiscordSettings(enabled = true, applicationId = "123456789012345678")
  private val mobcatOg = "https://raw.githubusercontent.com/MobCat/MobCats-original-xbox-game-list/main/icon/4D4A/4D4A000D.png"

  private fun plan(mode: DiscordImageMode, custom: String = "", tid: String = "4D4A000D") =
      DiscordCardText.imagePlan(
          null, tid, "BloodRayne 2", GamePlatform.OG_XBOX, base.copy(imageMode = mode, customImageUrl = custom))

  @Test
  fun `box art large with icon small is the default`() {
    assertEquals(DiscordImageMode.BOX_ART_LARGE_ICON_SMALL, base.imageMode)
    val p = plan(DiscordImageMode.BOX_ART_LARGE_ICON_SMALL)
    assertTrue(p.large.first().contains("libretro-thumbnails/Microsoft_-_Xbox/"))
    assertEquals(DiscordCardText.FALLBACK_ARTWORK_URL, p.large.last())
    assertEquals(listOf(mobcatOg, DiscordCardText.FALLBACK_ARTWORK_URL), p.small)
  }

  @Test
  fun `icon large with box art small`() {
    val p = plan(DiscordImageMode.ICON_LARGE_BOX_ART_SMALL)
    assertEquals(mobcatOg, p.large.first())
    assertTrue(p.small.first().contains("libretro-thumbnails/Microsoft_-_Xbox/"))
    assertFalse(p.small.contains(DiscordCardText.FALLBACK_ARTWORK_URL))
  }

  @Test
  fun `single image modes leave the small slot empty`() {
    assertTrue(plan(DiscordImageMode.BOX_ART_ONLY).small.isEmpty())
    assertTrue(plan(DiscordImageMode.ICON_ONLY).small.isEmpty())
    assertEquals(mobcatOg, plan(DiscordImageMode.ICON_ONLY).large.first())
    assertTrue(plan(DiscordImageMode.CUSTOM, "https://example.com/a.png").small.isEmpty())
  }

  @Test
  fun `custom https image is the only large candidate`() {
    assertEquals(listOf("https://example.com/a.png"), plan(DiscordImageMode.CUSTOM, "https://example.com/a.png").large)
    // A non-https link is never offered.
    assertEquals(listOf(DiscordCardText.FALLBACK_ARTWORK_URL), plan(DiscordImageMode.CUSTOM, "http://x/a.png").large)
  }

  @Test
  fun `no images means no candidates`() {
    val p = plan(DiscordImageMode.NONE)
    assertTrue(p.large.isEmpty() && p.small.isEmpty())
  }

  @Test
  fun `titles without an icon fall back to the sphere for the large slot only`() {
    val p = plan(DiscordImageMode.ICON_ONLY, tid = "notanid")
    assertEquals(listOf(DiscordCardText.FALLBACK_ARTWORK_URL), p.large)
  }

  @Test
  fun `360 titles try x360db by title id first`() {
    val p = DiscordCardText.imagePlan(null, "4D5307D5", "Gears of War", GamePlatform.XBOX_360, base)
    assertEquals(
        "https://raw.githubusercontent.com/xenia-manager/x360db/main/titles/4D5307D5/artwork/boxart.jpg", p.large.first())
    assertEquals("https://raw.githubusercontent.com/MobCat/MobCats-xbox-360-game-list/main/icon/4D53/4D5307D5.png", p.small.first())
  }

  @Test
  fun `old settings migrate to one mode`() {
    assertEquals(DiscordImageMode.CUSTOM, DiscordImageMode.migrate(true, true, "https://a/b.png"))
    assertEquals(DiscordImageMode.BOX_ART_LARGE_ICON_SMALL, DiscordImageMode.migrate(true, true, ""))
    assertEquals(DiscordImageMode.ICON_ONLY, DiscordImageMode.migrate(false, true, ""))
    assertEquals(DiscordImageMode.BOX_ART_ONLY, DiscordImageMode.migrate(true, false, ""))
    assertEquals(DiscordImageMode.NONE, DiscordImageMode.migrate(false, false, ""))
  }
}
