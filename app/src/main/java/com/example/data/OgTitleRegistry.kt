package com.example.data

import android.content.Context
import java.util.Locale

/**
 * Title-id to display-name map for Original Xbox discs.
 *
 * Sourced from jeltaqq/Xbox-Original-GameList (bundled as an asset). XBE names are inconsistent —
 * "Area51", "FROM RUSSIA WITH LOVE (TM)" — while this list carries the clean name for the id the
 * certificate reports, which is also what metadata lookups should search for.
 */
object OgTitleRegistry {

  private var byId: Map<String, String>? = null

  fun nameFor(context: Context, titleId: String?): String? {
    val id = titleId?.trim()?.uppercase(Locale.US) ?: return null
    if (id.length != 8) return null
    val map = byId ?: load(context).also { byId = it }
    return map[id]
  }

  private var byNormalized: Map<String, String>? = null

  /** Reverse lookup: a normalized display name -> its OG title id (used when enumerating folders). */
  fun titleIdForName(context: Context, name: String?): String? {
    val cleaned = name?.trim().orEmpty()
    if (cleaned.isEmpty()) return null
    val map = byNormalized ?: loadReverse(context).also { byNormalized = it }
    return map[normalize(cleaned)]
  }

  private fun loadReverse(context: Context): Map<String, String> =
      runCatching {
            context.assets.open(ASSET).bufferedReader().useLines { lines ->
              val map = LinkedHashMap<String, String>()
              for (line in lines) {
                val columns = line.split('\t')
                if (columns.size < 2) continue
                val name = columns[0].trim()
                val id = columns[1].trim().uppercase(Locale.US)
                if (name.isEmpty() || id.length != 8 || !id.all { it in '0'..'9' || it in 'A'..'F' }) continue
                map.putIfAbsent(normalize(name), id)
              }
              map
            }
          }
          .getOrDefault(emptyMap())

  /** "Blinx - The Time Sweeper" and "Blinx: The Time Sweeper" both normalise to the same key. */
  private fun normalize(value: String): String =
      value.lowercase(Locale.US).replace("&", "and").filter { it.isLetterOrDigit() }

  private fun load(context: Context): Map<String, String> =
      runCatching {
            context.assets.open(ASSET).bufferedReader().useLines { lines -> parse(lines) }
          }
          .getOrDefault(emptyMap())

  /** Rows are `name \t titleId \t xbeTitle \t xdk`; the first name for an id wins. */
  internal fun parse(lines: Sequence<String>): Map<String, String> {
    val map = LinkedHashMap<String, String>()
    for (line in lines) {
      val columns = line.split('\t')
      if (columns.size < 2) continue
      val name = columns[0].trim()
      val id = columns[1].trim().uppercase(Locale.US)
      if (name.isEmpty() || id.length != 8 || !id.all { it in '0'..'9' || it in 'A'..'F' }) continue
      map.putIfAbsent(id, name)
    }
    return map
  }

  private const val ASSET = "xbox_original_titles.tsv"
}
