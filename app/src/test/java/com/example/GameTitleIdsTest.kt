package com.example

import com.example.data.GameTitleIds
import com.example.data.IdFamily
import com.example.data.local.GameMetadataEntity
import com.example.model.GamePlatform
import org.junit.Assert.assertEquals
import org.junit.Test

class GameTitleIdsTest {
  private val families =
      mapOf("4D530004" to IdFamily.OG, "4D5307E6" to IdFamily.X360, "4D53ABCD" to IdFamily.OG)

  @Test
  fun ogGameDropsThe360Id() {
    val g = GameMetadataEntity(titleId = "4D530004", title = "Halo", platform = GamePlatform.OG_XBOX.name,
        alternateTitleIds = "4D5307E6,4D53ABCD")
    assertEquals(listOf("4D530004", "4D53ABCD"), GameTitleIds.forDisplay(g) { families[it] })
  }

  @Test
  fun x360GameDropsOgIdAndKeepsUnknown() {
    val g = GameMetadataEntity(titleId = "4D5307E6", title = "Halo 3",
        alternateTitleIds = "4D530004, 11112222 ,4d5307e6")
    assertEquals(listOf("4D5307E6", "11112222"), GameTitleIds.forDisplay(g) { families[it] })
  }

  @Test
  fun labels() {
    assertEquals("A", GameTitleIds.label(listOf("A")))
    assertEquals("A & B", GameTitleIds.label(listOf("A", "B")))
    assertEquals("A, B & C", GameTitleIds.label(listOf("A", "B", "C")))
  }
}
