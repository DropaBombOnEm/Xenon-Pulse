package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.TitleCorrections
import com.example.data.TitleIgdbPins
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Guards the hand-maintained assets against typos: every curated pin/correction must ship and parse,
 * so a malformed row fails the build instead of silently dropping a game's metadata.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CatalogRegistryAssetsTest {

  private val context: Context = ApplicationProvider.getApplicationContext()

  private fun assetLines(name: String) =
      context.assets.open(name).bufferedReader().useLines { it.toList() }.asSequence()

  @Test
  fun `every curated IGDB pin ships and parses`() {
    val pins = TitleIgdbPins.parse(assetLines("title_igdb_pins.tsv"))

    assertEquals(31, pins.size)
    assertEquals(227989L, pins["4E4D0003"]!!.igdbGameId)
    assertEquals(5856L, pins["43430005"]!!.igdbGameId)
    assertEquals(5750L, pins["58490004"]!!.igdbGameId)
    // Corrected from wrong name-search matches: the AC II bundle, NightCaster II and Alone in the Dark.
    assertEquals(128L, pins["555307D4"]!!.igdbGameId)
    assertEquals(47323L, pins["4D530008"]!!.igdbGameId)
    assertEquals(1347L, pins["545407EE"]!!.igdbGameId)
    // The 2002 Xbox Defender, not the 1981 arcade original (3873) — its IGDB row already lists Xbox.
    assertEquals(85569L, pins["4D570006"]!!.igdbGameId)
    assertEquals(emptyList<String>(), pins["4D570006"]!!.extraPlatforms)
    assertEquals(listOf("Xbox"), pins["41430022"]!!.extraPlatforms)
    assertEquals(listOf("Xbox"), pins["53450008"]!!.extraPlatforms)
    assertEquals(emptyList<String>(), pins["45410083"]!!.extraPlatforms)
  }

  @Test
  fun `every curated name correction ships and parses`() {
    val names = TitleCorrections.parse(assetLines("title_corrections.tsv"))

    assertEquals(141, names.size)
    assertEquals("Soulcalibur II", names["4E4D0003"])
    assertEquals("Group S Challenge", names["43430005"])
    assertEquals("Black Stone: Magic & Steel", names["58490004"])
    assertEquals("The Fairly OddParents: Breakin' Da Rules", names["54510020"])
  }
}
