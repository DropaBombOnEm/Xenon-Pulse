package com.example.data

import android.content.Context
import java.util.Locale

/**
 * Offline title-id -> display-name registry bundling both curated lists:
 *  - Original Xbox: `xbox_original_titles.tsv`
 *  - Xbox 360 / XBLA: `xbox360_titles.csv`
 *
 * These names carry the retail punctuation (colons, apostrophes), so they are preferred over the
 * x360db `title` field (raw XEX strings like "Assassins CreedIV Black Flag") and IGDB's `name`
 * (which drops subtitle colons).
 */
object GameTitleRegistry {

  private var byId360: Map<String, String>? = null

  /** Best bundled name for a title id, regardless of platform. */
  fun nameFor(context: Context, titleId: String?): String? {
    val id = titleId?.trim()?.uppercase(Locale.US) ?: return null
    if (id.length != 8 || !id.all { it in '0'..'9' || it in 'A'..'F' }) return null
    // Curated, IGDB-fact-checked corrections win over the raw bundled list.
    TitleCorrections.nameFor(context, id)?.let { return it }
    // The pre-resolved metadata asset carries the full North-America retail name.
    TitleMetadata.forTitle(context, id)?.title?.takeIf { it.isNotBlank() }?.let { return it }
    GameTitleNormalizer.stripJunkTags(OgTitleRegistry.nameFor(context, id))?.let { return it }
    val map = byId360 ?: load360(context).also { byId360 = it }
    return GameTitleNormalizer.stripJunkTags(map[id])
  }

  /** Reverse lookup: a normalized OG folder name -> its title id (used when enumerating folders). */
  fun titleIdForName(context: Context, name: String?): String? =
      OgTitleRegistry.titleIdForName(context, name)

  private fun load360(context: Context): Map<String, String> =
      runCatching {
            context.assets.open(ASSET_360).bufferedReader().useLines { lines -> parse360(lines) }
          }
          .getOrDefault(emptyMap())

  /**
   * Rows are `Game Name,Title ID,...` with one row per region/disc. Names have their `(Disc N)`
   * suffix stripped, then the most frequent spelling (shortest on ties) wins per title id.
   */
  internal fun parse360(lines: Sequence<String>): Map<String, String> {
    val counts = LinkedHashMap<String, LinkedHashMap<String, Int>>()
    var headerSkipped = false
    for (line in lines) {
      if (!headerSkipped) {
        headerSkipped = true // first line is the (BOM-prefixed) header
        continue
      }
      val columns = parseCsvLine(line)
      if (columns.size < 2) continue
      val name = GameTitleNormalizer.stripDiscSuffix(columns[0])
      val id = columns[1].trim().uppercase(Locale.US)
      if (name.isEmpty() || id.length != 8 || !id.all { it in '0'..'9' || it in 'A'..'F' }) continue
      val byName = counts.getOrPut(id) { LinkedHashMap() }
      byName[name] = (byName[name] ?: 0) + 1
    }
    val result = LinkedHashMap<String, String>(counts.size)
    for ((id, names) in counts) {
      val best =
          names.entries
              .maxWithOrNull(
                  compareBy(
                      { !it.key.contains("--") }, // base names (no "--") outrank editions/subtitles/demos
                      { it.value },
                      { -it.key.length },
                  )
              )
              ?.key
              ?: continue
      result[id] = best
    }
    return result
  }

  /** Splits a CSV line into fields, honouring double-quoted fields with embedded commas/quotes. */
  internal fun parseCsvLine(line: String): List<String> {
    val fields = mutableListOf<String>()
    val current = StringBuilder()
    var inQuotes = false
    var i = 0
    while (i < line.length) {
      val c = line[i]
      when {
        inQuotes -> {
          if (c == '"') {
            if (i + 1 < line.length && line[i + 1] == '"') {
              current.append('"')
              i++
            } else {
              inQuotes = false
            }
          } else {
            current.append(c)
          }
        }
        c == '"' -> inQuotes = true
        c == ',' -> {
          fields += current.toString()
          current.setLength(0)
        }
        else -> current.append(c)
      }
      i++
    }
    fields += current.toString()
    return fields
  }

  private const val ASSET_360 = "xbox360_titles.csv"
}