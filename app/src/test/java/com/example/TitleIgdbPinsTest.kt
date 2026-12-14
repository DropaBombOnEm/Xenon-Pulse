package com.example

import com.example.data.TitleIgdbPins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TitleIgdbPinsTest {

  private val tsv =
      sequenceOf(
          "# titleId\tigdbGameId\textra platforms",
          "4e4d0003\t227989",
          "41430022\t20370\tXbox",
          "4d570006\t3873\tXbox, Xbox 360",
          "header row without id",
          "ZZZZZZZZ\t123",
          "45410083\tnot-a-number",
      )

  @Test
  fun `parsed map is keyed by uppercase title id without extra platforms`() {
    val map = TitleIgdbPins.parse(tsv)

    val soul = map["4E4D0003"]!!
    assertEquals(227989L, soul.igdbGameId)
    assertEquals(emptyList<String>(), soul.extraPlatforms)
  }

  @Test
  fun `extra platforms are split on commas`() {
    val map = TitleIgdbPins.parse(tsv)

    assertEquals(listOf("Xbox"), map["41430022"]!!.extraPlatforms)
    assertEquals(listOf("Xbox", "Xbox 360"), map["4D570006"]!!.extraPlatforms)
  }

  @Test
  fun `comments and invalid rows are ignored`() {
    val map = TitleIgdbPins.parse(tsv)

    assertNull(map["ZZZZZZZZ"])
    assertNull(map["45410083"])
    assertEquals(3, map.size)
  }
}
