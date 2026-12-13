package com.example

import com.example.data.OgTitleRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OgTitleRegistryTest {

  private val tsv =
      sequenceOf(
          "Xbox Game Title\tTitle ID (Hex)\tTitle\tXDK version",
          "007: Agent Under Fire\t4541000D\tAgent Under Fire ™\t4039",
          "Area 51\t4D570005\tArea51\t5849",
          "Area 51\t4d570005\tArea51 dup\t5849",
          "Broken row without id",
          "Bad id\tZZZZZZZZ\tname\t1",
      )

  @Test
  fun `parsed map is keyed by uppercase title id`() {
    val map = OgTitleRegistry.parse(tsv)

    assertEquals("Area 51", map["4D570005"])
    assertEquals("007: Agent Under Fire", map["4541000D"])
  }

  @Test
  fun `header and malformed rows are ignored`() {
    val map = OgTitleRegistry.parse(tsv)

    assertEquals(2, map.size)
    assertNull(map["TITLEID("])
    assertNull(map["ZZZZZZZZ"])
  }
}
