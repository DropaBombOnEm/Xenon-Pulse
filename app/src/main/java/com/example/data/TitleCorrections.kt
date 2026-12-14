package com.example.data

import android.content.Context
import java.util.Locale

/**
 * Curated title-id -> corrected-name map, produced by fact-checking every catalog title against IGDB
 * (platform-filtered + name-similarity verified) and hand-reviewed. Applied as the highest-priority
 * name source: it carries the retail punctuation/casing/spelling that the bundled lists got wrong
 * (missing colons, one-word subtitles, typographic apostrophes) and that IGDB confirmed.
 */
object TitleCorrections {

  private var byId: Map<String, String>? = null

  fun nameFor(context: Context, titleId: String?): String? {
    val id = titleId?.trim()?.uppercase(Locale.US) ?: return null
    if (id.length != 8) return null
    val map = byId ?: load(context).also { byId = it }
    return map[id]
  }

  private fun load(context: Context): Map<String, String> =
      runCatching {
            context.assets.open(ASSET).bufferedReader().useLines { lines -> parse(lines) }
          }
          .getOrDefault(emptyMap())

  /** Rows are `titleId \t corrected name`; the file is small and hand-maintained. */
  internal fun parse(lines: Sequence<String>): Map<String, String> {
    val map = LinkedHashMap<String, String>()
    for (line in lines) {
      val columns = line.split('\t')
      if (columns.size < 2) continue
      val id = columns[0].trim().uppercase(Locale.US)
      val name = columns[1].trim()
      if (id.length == 8 && id.all { it in '0'..'9' || it in 'A'..'F' } && name.isNotEmpty()) {
        map[id] = name
      }
    }
    return map
  }

  private const val ASSET = "title_corrections.tsv"
}