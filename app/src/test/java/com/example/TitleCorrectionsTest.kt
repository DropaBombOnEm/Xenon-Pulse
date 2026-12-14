package com.example

import com.example.data.TitleCorrections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TitleCorrectionsTest {

  private val tsv =
      sequenceOf(
          "56550022\tAliens Versus Predator: Extinction",
          "4e4c0002\tDelta Force: Black Hawk Down",
          "header row without id",
          "ZZZZZZZZ\tbad id",
      )

  @Test
  fun `parsed map is keyed by uppercase title id`() {
    val map = TitleCorrections.parse(tsv)

    assertEquals("Aliens Versus Predator: Extinction", map["56550022"])
    assertEquals("Delta Force: Black Hawk Down", map["4E4C0002"])
    assertNull(map["ZZZZZZZZ"])
    assertEquals(2, map.size)
  }
}