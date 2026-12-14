package com.example.data

import android.content.Context
import java.util.Locale

/**
 * A curated pin from a title id to one exact IGDB entry, used where a name search is unreliable:
 * generic titles ("Black", "SpyHunter"), scene/localised names ("Project Gotham - World Street
 * Racer") or names IGDB spells differently ("Fireblade" -> "Fire Blade").
 */
data class TitleIgdbPin(
    val igdbGameId: Long,
    /** Extra platform labels to add to IGDB's list (e.g. "Xbox" when the entry omits it). */
    val extraPlatforms: List<String> = emptyList(),
)

/**
 * Curated title-id -> IGDB-entry map, hand-reviewed against IGDB. When a pin exists the lookup
 * fetches that entry directly instead of searching by name, so the metadata always comes from the
 * game a person picked rather than the first fuzzy search hit.
 */
object TitleIgdbPins {

  private var byId: Map<String, TitleIgdbPin>? = null

  fun forTitle(context: Context, titleId: String?): TitleIgdbPin? {
    val id = titleId?.trim()?.uppercase(Locale.US) ?: return null
    if (id.length != 8) return null
    val map = byId ?: load(context).also { byId = it }
    return map[id]
  }

  private fun load(context: Context): Map<String, TitleIgdbPin> =
      runCatching {
            context.assets.open(ASSET).bufferedReader().useLines { lines -> parse(lines) }
          }
          .getOrDefault(emptyMap())

  /**
   * Rows are `titleId \t igdbGameId \t optional,comma,separated,platforms`; lines beginning with `#`
   * (comments) and any row whose id is not an 8-hex title id are ignored.
   */
  internal fun parse(lines: Sequence<String>): Map<String, TitleIgdbPin> {
    val map = LinkedHashMap<String, TitleIgdbPin>()
    for (line in lines) {
      val columns = line.split('\t')
      if (columns.size < 2) continue
      val id = columns[0].trim().uppercase(Locale.US)
      val gameId = columns[1].trim().toLongOrNull() ?: continue
      if (id.length != 8 || id.any { it !in '0'..'9' && it !in 'A'..'F' } || gameId <= 0L) continue
      val extras =
          columns.getOrNull(2).orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
      map[id] = TitleIgdbPin(gameId, extras)
    }
    return map
  }

  private const val ASSET = "title_igdb_pins.tsv"
}
