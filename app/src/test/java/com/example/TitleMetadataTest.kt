package com.example

import com.example.data.TitleMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TitleMetadataTest {

  private val row =
      listOf(
              "4e4d0003", "11", "227989", "Soulcalibur II", "Project Soul", "Namco",
              "Mar 27, 2003", "Fighting", "Action", "Single player", "Side view",
              "Xbox, PlayStation 2", "sword", "SC2", "9.1", "9.3", "1200", "9.4", "0", "0",
              "85", "4300", "co1.jpg", "https://www.igdb.com/games/soulcalibur-ii--3",
              "A tale of souls and swords.", "The spirit sword returns.",
              "sc1,sc2", "ar1", "vid1,vid2",
              "13|https://xbox.com ; 1|https://example.com", "ESRB|T|Violence ; PEGI|12|",
              "Soulcalibur", "Soulcalibur", "RenderWare", "splitscreen=2,onlinemax=2",
              "Xbox|Oct 22, 2002|2", "Soulcalibur III ; Soul Blade", "54540086,545400A3",
          )
          .joinToString("\t")

  private val tsv = sequenceOf("# titleId\tplatform", row, "# comment", "4E4D0003\tshort")

  @Test
  fun `parses every column for a title id`() {
    val map = TitleMetadata.parse(tsv)

    val info = map["4E4D0003"]!!
    assertEquals("11", info.platform)
    assertEquals("227989", info.igdbId)
    assertEquals("Soulcalibur II", info.title)
    assertEquals("Project Soul", info.developer)
    assertEquals("Mar 27, 2003", info.releaseDate)
    assertEquals(9.3, info.totalRating!!, 0.001)
    assertEquals(1200, info.totalRatingCount)
    assertEquals("https://www.igdb.com/games/soulcalibur-ii--3", info.igdbUrl)
    assertEquals(listOf("sc1", "sc2"), info.screenshots)
    assertEquals(listOf("vid1", "vid2"), info.videos)
    assertEquals(2, info.ageRatings.size)
    assertEquals("T" to "Teen", info.esrbRating)
    assertEquals("PEGI" to "12", info.otherAgeRating)
    assertEquals(listOf("Xbox|Oct 22, 2002|2"), info.releaseDates)
    assertEquals(listOf("Soulcalibur III", "Soul Blade"), info.similarGames)
    assertEquals(listOf("54540086", "545400A3"), info.alternateTitleIds)
    assertEquals("RenderWare", info.engine)
    assertEquals(
        "https://images.igdb.com/igdb/image/upload/t_screenshot_med/sc1.jpg",
        info.screenshotUrls.first(),
    )
  }

  @Test
  fun `comments and short rows are ignored`() {
    val map = TitleMetadata.parse(tsv)

    assertEquals(1, map.size)
    assertNull(map["#"])
  }
}
