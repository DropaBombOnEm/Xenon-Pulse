package com.example

import com.example.data.GameTitleRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

class GameTitleRegistryTest {

  private val csv =
      sequenceOf(
          "\uFEFFGame Name,Title ID,Serial,Type,Region,XEX CRC,Media ID,Wave",
          "Assassin's Creed IV: Black Flag (Disc 1),555308C2,US-2242,,RF,4B07879A,68EC85BF,XGD3",
          "Assassin's Creed IV: Black Flag (Disc 2),555308C2,US-2242,,RF,F0788763,656B5A2F,XGD3",
          "Assassin's Creed IV: Black Flag (Disc 1),555308C2,US-2242,,PAL,AD04E436,585C9A42,XGD3",
          "NBA 2K16,315A07D1,1Z-2001,,RF,E2A1A2F4,3AC236C5,XGD3",
          "The Witcher 2: Assassins of Kings -- Enhanced Edition (Disc 1),4E4D0855,NM-2133,,\"PAL, NTSC/J\",9FF409B1,6FEB834A,XGD3",
      )

  @Test
  fun `bundled csv name is disc-stripped and deduped by title id`() {
    val map = GameTitleRegistry.parse360(csv)

    assertEquals("Assassin's Creed IV: Black Flag", map["555308C2"])
    assertEquals("NBA 2K16", map["315A07D1"])
    assertEquals("The Witcher 2: Assassins of Kings -- Enhanced Edition", map["4E4D0855"])
  }

  @Test
  fun `csv parser honours quoted fields with embedded commas`() {
    val fields =
        GameTitleRegistry.parseCsvLine(
            "The Witcher 2: Assassins of Kings -- Enhanced Edition (Disc 1),4E4D0855,NM-2133,,\"PAL, NTSC/J\",9FF409B1,6FEB834A,XGD3",
        )

    assertEquals(8, fields.size)
    assertEquals("PAL, NTSC/J", fields[4])
  }

  @Test
  fun `base game name is preferred over edition subtitles`() {
    val csv =
        sequenceOf(
            "Game Name,Title ID,Serial,Type,Region,XEX CRC,Media ID,Wave",
            "The Elder Scrolls IV: Oblivion,425307D1,US-1000,,RF,AAAA1111,11111111,XGD3",
            "The Elder Scrolls IV: Oblivion -- 5th Anniversary Edition (Disc 1),425307D1,US-1001,,RF,BBBB2222,22222222,XGD3",
            "The Elder Scrolls IV: Oblivion -- 5th Anniversary Edition (Disc 2),425307D1,US-1002,,RF,CCCC3333,33333333,XGD3",
            "The Elder Scrolls IV: Oblivion -- Game of the Year Edition,425307E2,US-1003,,RF,DDDD4444,44444444,XGD3",
        )

    val map = GameTitleRegistry.parse360(csv)

    assertEquals("The Elder Scrolls IV: Oblivion", map["425307D1"])
    assertEquals("The Elder Scrolls IV: Oblivion -- Game of the Year Edition", map["425307E2"])
  }
}