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
  private var byName360: Map<String, String>? = null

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

  /**
   * Reverse lookup for the 360/XBLA list: normalised folder name -> most frequent title id, so
   * Games-folder titles resolve offline instead of defaulting to an XBDM XEX header read.
   */
  fun titleIdForName360(context: Context, name: String?): String? {
    val raw = name?.trim().orEmpty()
    if (raw.isEmpty()) return null
    val map = byName360 ?: build360NameIndex(context).also { byName360 = it }
    if (map.isEmpty()) return null
    val cleaned = GameTitleNormalizer.stripDiscSuffix(raw).trim()
    val normalised = GameTitleNormalizer.normalize(cleaned)
    // Curated folder-name pins win: a typo or odd abbreviation cannot be derived, so they point
    // straight at the exact title id.
    FOLDER_NAME_PINS[compressKey(normalised)]?.let { return it }
    val expanded = expandAbbreviations(normalised).orEmpty()
    return map[cleaned]
        ?: map[normalised]
        ?: map[expanded]
        ?: map[compressKey(normalised)]
        ?: map[compressKey(expanded)]
  }

  /**
   * Reverse index of the bundled Xbox 360 list: normalised name (dash/hyphen, "Disc"/"Disk" suffix
   * and junk tags stripped) -> most frequent title id. Lets Games-folder names resolve offline.
   */
  private fun build360NameIndex(context: Context): Map<String, String> {
    val counts = LinkedHashMap<String, LinkedHashMap<String, Int>>()
    runCatching {
          context.assets.open(ASSET_360).bufferedReader().useLines { lines ->
            var headerSkipped = false
            for (line in lines) {
              if (!headerSkipped) {
                headerSkipped = true
                continue
              }
              val columns = parseCsvLine(line)
              if (columns.size < 2) continue
              val id = columns[1].trim().uppercase(Locale.US)
              if (id.length != 8 || !id.all { it in '0'..'9' || it in 'A'..'F' }) continue
              val cleaned = GameTitleNormalizer.stripDiscSuffix(columns[0])
              if (cleaned.isBlank()) continue
              val normalised = GameTitleNormalizer.normalize(cleaned)
              val keys =
                  listOf(cleaned, normalised, compressKey(normalised))
                      .filter { it.isNotBlank() }
                      .distinct()
              for (key in keys) {
                val byName = counts.getOrPut(key) { LinkedHashMap() }
                byName[id] = (byName[id] ?: 0) + 1
              }
            }
          }
        }
    val result = LinkedHashMap<String, String>(counts.size)
    for ((key, ids) in counts) {
      result[key] = ids.entries.maxByOrNull { it.value }?.key ?: continue
    }
    return result
  }

  /** Whitespace/punctuation-insensitive key: a folder named Halo Combat Evolved and the CSV Halo: Combat Evolved collide. */
  private fun compressKey(value: String): String = value.lowercase(Locale.US).filter { it.isLetterOrDigit() }

  /** Folder names that no rule can derive (typos, odd abbreviations) -> exact title id, checked first. */
  private val FOLDER_NAME_PINS =
      mapOf(
          "earthdefensefoce2025" to "44500805",
          "soldieroffurtunepayback" to "41560802",
          "halocombatevolved" to "4D5309B1",
          "atworldsend" to "425607D1",
          "halo3odstmp" to "4D530877",
          "sniperelite3" to "464F0803",
          "silenthillhd" to "4B4E0845",
          "mercenaries2" to "45410828",
          "borderlandspresequel" to "545408B4",
          "fear2" to "575207D3",
          "hitmanhdtrilogy" to "5351081C",
          "diabloiiiros" to "394F07D1",
          "reddeadredemptionundeadnightmare" to "5454082B",
          "kingkong" to "555307D3",
          "splintercellda" to "555307D7",
          "serioussamcollection" to "565107DA",
      )

  /**
   * Expands common folder-name abbreviations so they match the bundled list: FlatOut UC ->
   * FlatOut Ultimate Carnage, DMC HD Collection -> Devil May Cry HD Collection, Splinter Cell
   * D.A -> Double Agent, etc. Only used for name lookups - displayed names come from the registry.
   */
  private fun expandAbbreviations(value: String?): String? {
    if (value.isNullOrBlank()) return null
    var expanded = value.orEmpty()
    for ((abbrKey, full) in ABBREVIATIONS) {
      expanded =
          expanded.replace(
              abbreviationPattern(abbrKey),
              " $full ",
          )
    }
    return expanded.replace(Regex("""\s+"""), " ").trim()
  }

  /** Letter-boundary match that tolerates dots between letters, so D.A and D.A. both expand. */
  private fun abbreviationPattern(key: String): Regex {
    val body = key.map { Regex.escape(it.toString()) }.joinToString("\\.?")
    return Regex("""(?i)(?<![A-Za-z0-9])$body(?![A-Za-z0-9])""")
  }

  private val ABBREVIATIONS =
      mapOf(
          "UC" to "Ultimate Carnage",
          "ULT" to "Ultimate",
          "MC" to "Modern Combat",
          "TCS" to "The Complete Saga",
          "OTR" to "Off the Record",
          "POTF" to "Path of the Furon",
          "ROS" to "Reaper of Souls",
          "TNO" to "The New Order",
          "FC" to "Far Cry",
          "DMC" to "Devil May Cry",
          "MGS" to "Metal Gear Solid",
          "DR2" to "Dead Rising 2",
          "NFS" to "Need for Speed",
          "DA" to "Double Agent",
          "VA" to "Virtual Arcade",
      )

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