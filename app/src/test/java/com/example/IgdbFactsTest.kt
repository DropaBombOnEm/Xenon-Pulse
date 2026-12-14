package com.example

import com.example.data.isPlaceholderSummary
import com.example.model.GamePlatform
import com.example.network.expectedIgdbPlatform
import com.example.network.formatIgdbDate
import com.example.network.igdbCoverUrl
import com.example.network.igdbMatchScore
import com.example.network.mergePlatforms
import com.example.network.searchTitleVariants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IgdbFactsTest {

  @Test
  fun `search spellings split run-together names and numerals`() {
    assertTrue(searchTitleVariants("Area51").contains("Area 51"))
    assertTrue(searchTitleVariants("Grand Theft Auto 3").contains("Grand Theft Auto III"))
    assertEquals("Area51", searchTitleVariants("Area51").first())
    assertTrue(searchTitleVariants("  ").isEmpty())
  }

  @Test
  fun `platform filter maps to the right IGDB ids`() {
    assertEquals(11, expectedIgdbPlatform(GamePlatform.OG_XBOX))
    assertEquals(12, expectedIgdbPlatform(GamePlatform.XBOX_360))
    // XBLA titles are Xbox 360 entries in IGDB.
    assertEquals(12, expectedIgdbPlatform(GamePlatform.XBLA))
    assertNull(expectedIgdbPlatform(GamePlatform.DASHBOARD))
  }

  @Test
  fun `covers come from the IGDB image CDN`() {
    assertEquals(
        "https://images.igdb.com/igdb/image/upload/t_cover_big_2x/co1abc.jpg",
        igdbCoverUrl("co1abc"),
    )
    assertNull(igdbCoverUrl("  "))
    assertNull(igdbCoverUrl(null))
  }

  @Test
  fun `release epochs render as MMM dd, yyyy in UTC`() {
    // 22 October 2001 00:00:00 UTC
    assertEquals("Oct 22, 2001", formatIgdbDate(1003708800L))
    // 17 September 2013 00:00:00 UTC
    assertEquals("Sep 17, 2013", formatIgdbDate(1379376000L))
    assertNull(formatIgdbDate(0L))
  }

  @Test
  fun `the old fake synopsis counts as missing`() {
    assertTrue(
        isPlaceholderSummary(
            "Original Xbox title playable on modded Xbox 360 via XeFu backwards compatibility."
        )
    )
    assertTrue(isPlaceholderSummary(null))
    assertTrue(isPlaceholderSummary("   "))
    assertFalse(isPlaceholderSummary("187 Ride or Die is a video game for the PlayStation 2 and Xbox."))
  }

  @Test
  fun `name matching prefers exact titles but tolerates subtitles`() {
    assertTrue(igdbMatchScore("Grand Theft Auto III", "Grand Theft Auto III") == 100)
    assertTrue(igdbMatchScore("Grand Theft Auto III", "Grand Theft Auto") == 60)
    assertTrue(igdbMatchScore("BloodRayne 2", "BloodRayne") == 60)
    assertTrue(igdbMatchScore("Halo: Combat Evolved", "Halo") == 60)
    assertEquals(0, igdbMatchScore("Halo 3", "Crackdown"))
  }

  @Test
  fun `pinned entries add missing platform labels without duplicates`() {
    assertEquals("Xbox", mergePlatforms(null, listOf("Xbox")))
    assertEquals("PlayStation 2, Xbox", mergePlatforms("PlayStation 2", listOf("Xbox")))
    assertEquals("Wii, Xbox", mergePlatforms("Wii", listOf("Xbox")))
    // IGDB already lists it, so nothing is duplicated.
    assertEquals("Xbox", mergePlatforms("Xbox", listOf("Xbox")))
    assertNull(mergePlatforms(null, emptyList()))
    assertNull(mergePlatforms("   ", emptyList()))
  }
}
