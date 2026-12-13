package com.example

import com.example.data.isPlaceholderSummary
import com.example.network.formatIgdbDate
import com.example.network.igdbMatchScore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IgdbFactsTest {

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
}
