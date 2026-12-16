package com.example.data

import android.content.Context
import java.util.Locale

/**
 * One row of the bundled, pre-resolved IGDB metadata (`title_metadata.tsv`).
 *
 * The asset is generated offline by `tools/title-metadata/` so every Xbox / Xbox 360 / XBLA title id
 * already has IGDB's full record at install time: no credentials, no network, no waiting.
 */
data class BundledGameInfo(
    /** IGDB platform id as text: "11" Original Xbox, "12" Xbox 360 / XBLA. */
    val platform: String,
    val igdbId: String,
    val title: String,
    val developer: String?,
    val publisher: String?,
    val releaseDate: String?,
    val genres: String,
    val themes: String,
    val gameModes: String,
    val playerPerspectives: String,
    val platforms: String,
    val keywords: String,
    val alternateTitles: String,
    val rating: Double?,
    val totalRating: Double?,
    val totalRatingCount: Int?,
    val aggregatedRating: Double?,
    val gameType: Int,
    val status: Int,
    val hypes: Int?,
    val follows: Int?,
    val coverUrl: String?,
    val igdbUrl: String?,
    val synopsis: String?,
    val storyline: String?,
    /** IGDB screenshot image ids. */
    val screenshots: List<String>,
    /** IGDB artwork image ids. */
    val artworks: List<String>,
    /** YouTube video ids. */
    val videos: List<String>,
    /** `category|url` entries. */
    val websites: List<String>,
    /** `ORGANISATION|rating|descriptor` entries, e.g. `ESRB|M|`. */
    val ageRatings: List<String>,
    val collection: String?,
    val franchise: String?,
    val engine: String?,
    /** `key=value` pairs from IGDB's multiplayer modes. */
    val multiplayer: String?,
    /** `platform|date|region` entries. */
    val releaseDates: List<String>,
    val similarGames: List<String>,
    /** Other catalogue title ids that resolve to this same game (the asset's deduped aliases). */
    val alternateTitleIds: List<String>,
) {
  val screenshotUrls: List<String>
    get() = screenshots.map { "https://images.igdb.com/igdb/image/upload/t_screenshot_med/$it.jpg" }

  val artworkUrls: List<String>
    get() = artworks.map { "https://images.igdb.com/igdb/image/upload/t_cover_big/$it.jpg" }

  val videoUrls: List<String>
    get() = videos.map { "https://www.youtube.com/watch?v=$it" }

  val videoThumbs: List<String>
    get() = videos.map { "https://img.youtube.com/vi/$it/hqdefault.jpg" }

  /**
   * The ESRB entry for this title as `code to name` (e.g. `"M" to "Mature 17+"`), or null when IGDB
   * has no ESRB rating for it. IGDB lists every board (ACB, CERO, PEGI…) so the ESRB member is picked
   * explicitly rather than taking whichever came first.
   */
  val esrbRating: Pair<String, String>?
    get() {
      val entry = ageRatings.firstOrNull { it.startsWith("ESRB|") } ?: return null
      val code = entry.split('|').getOrNull(1)?.trim().orEmpty()
      if (code.isEmpty()) return null
      return code to (ESRB_NAMES[code.uppercase(Locale.US)] ?: "")
    }

  /** Fallback for titles IGDB only rates with another board: `board to code` (e.g. `PEGI to 18`). */
  val otherAgeRating: Pair<String, String>?
    get() {
      val entry = ageRatings.firstOrNull { !it.startsWith("ESRB|") } ?: return null
      val parts = entry.split('|')
      val board = parts.getOrNull(0)?.trim().orEmpty()
      val code = parts.getOrNull(1)?.trim().orEmpty()
      return if (board.isEmpty() || code.isEmpty()) null else board to code
    }
}

/** ESRB codes as IGDB spells them -> the board's own wording (the badges mirror the same codes). */
private val ESRB_NAMES =
    mapOf(
        "EC" to "Early Childhood",
        "E" to "Everyone",
        "E10+" to "Everyone 10+",
        "T" to "Teen",
        "M" to "Mature 17+",
        "AO" to "Adults Only 18+",
        "RP" to "Rating Pending",
        "RP-LM" to "Rating Pending - Likely Mature",
    )

/**
 * Loads the bundled title metadata, keyed by title id. Parsed once and cached for the process, so
 * the catalogue can seed a row (or answer a name lookup) straight from disk.
 */
object TitleMetadata {

  private var byId: Map<String, BundledGameInfo>? = null

  fun forTitle(context: Context, titleId: String?): BundledGameInfo? {
    val id = titleId?.trim()?.uppercase(Locale.US) ?: return null
    if (id.length != 8) return null
    val map = byId ?: load(context).also { byId = it }
    return map[id]
  }

  /** Every bundled row; used to seed the whole library into the local catalogue. */
  fun all(context: Context): Map<String, BundledGameInfo> =
      byId ?: load(context).also { byId = it }

  private fun load(context: Context): Map<String, BundledGameInfo> =
      runCatching {
            context.assets.open(ASSET).bufferedReader().useLines { lines -> parse(lines) }
          }
          .getOrDefault(emptyMap())

  /** Rows are the 37 tab-separated columns written by the generator; `#` lines are comments. */
  internal fun parse(lines: Sequence<String>): Map<String, BundledGameInfo> {
    val map = LinkedHashMap<String, BundledGameInfo>()
    for (line in lines) {
      if (line.startsWith("#")) continue
      val c = line.split('\t')
      if (c.size < 37) continue
      val id = c[0].trim().uppercase(Locale.US)
      if (id.length != 8 || id.any { it !in '0'..'9' && it !in 'A'..'F' }) continue
      map[id] =
          BundledGameInfo(
              platform = c[1].trim(),
              igdbId = c[2].trim(),
              title = c[3].trim(),
              developer = c[4].trim().ifBlank { null },
              publisher = c[5].trim().ifBlank { null },
              releaseDate = c[6].trim().ifBlank { null },
              genres = c[7].trim(),
              themes = c[8].trim(),
              gameModes = c[9].trim(),
              playerPerspectives = c[10].trim(),
              platforms = c[11].trim(),
              keywords = c[12].trim(),
              alternateTitles = c[13].trim(),
              rating = c[14].trim().toDoubleOrNull(),
              totalRating = c[15].trim().toDoubleOrNull(),
              totalRatingCount = c[16].trim().toIntOrNull(),
              aggregatedRating = c[17].trim().toDoubleOrNull(),
              gameType = c[18].trim().toIntOrNull() ?: 0,
              status = c[19].trim().toIntOrNull() ?: 0,
              hypes = c[20].trim().toIntOrNull(),
              follows = c[21].trim().toIntOrNull(),
              coverUrl = c[22].trim().ifBlank { null },
              igdbUrl = c[23].trim().ifBlank { null },
              synopsis = c[24].trim().ifBlank { null },
              storyline = c[25].trim().ifBlank { null },
              screenshots = c[26].commas(),
              artworks = c[27].commas(),
              videos = c[28].commas(),
              websites = c[29].semicolons(),
              ageRatings = c[30].semicolons(),
              collection = c[31].trim().ifBlank { null },
              franchise = c[32].trim().ifBlank { null },
              engine = c[33].trim().ifBlank { null },
              multiplayer = c[34].trim().ifBlank { null },
              releaseDates = c[35].semicolons(),
              similarGames = c[36].semicolons(),
              alternateTitleIds = if (c.size > 37) c[37].commas() else emptyList(),
          )
    }
    return map
  }

  private fun String.commas(): List<String> =
      split(',').map { it.trim() }.filter { it.isNotEmpty() }

  /** Text entries use ` ; ` because dates, descriptors and titles contain commas. */
  private fun String.semicolons(): List<String> =
      split(";").map { it.trim() }.filter { it.isNotEmpty() }

  private const val ASSET = "title_metadata.tsv"
}
