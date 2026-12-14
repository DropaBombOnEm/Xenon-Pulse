package com.example

import com.example.model.GamePlatform
import com.example.network.parseIgdbGames
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A curated pin fetches one exact IGDB entry by id, so it must resolve even when that entry does not
 * list the console the game shipped on (the ordinary name search filters those out and would drop it).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IgdbPinnedFactsTest {

  // The House of the Dead 2 & 3 Return is tagged Wii-only by IGDB, though it is in the OG Xbox catalogue.
  private val wiiOnly =
      JSONArray(
          """[{"id":4918,"name":"The House of the Dead 2 & 3 Return",""" +
              """"slug":"the-house-of-the-dead-2-3-return","platforms":[{"id":5,"name":"Wii"}]}]"""
      )

  @Test
  fun `pinned lookup resolves an entry the platform filter would reject`() {
    val pinned = parseIgdbGames(wiiOnly, "", platform = null)

    assertEquals("The House of the Dead 2 & 3 Return", pinned?.name)
    assertEquals("https://www.igdb.com/games/the-house-of-the-dead-2-3-return", pinned?.igdbUrl)
    assertEquals("Wii", pinned?.platforms)
  }

  @Test
  fun `ordinary search still rejects the wrong platform`() {
    assertNull(parseIgdbGames(wiiOnly, "", GamePlatform.OG_XBOX))
  }
}
