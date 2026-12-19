package com.example.data

import java.util.Locale

/**
 * Best-effort cleanup for titles that arrived from a raw source (a folder name, an XBE/XEX header,
 * or an Aurora/Nova report) rather than a curated registry. Curated names (the bundled Original
 * Xbox list and the Xbox 360 list) are preferred elsewhere, so this only polishes anything they
 * missed.
 */
object GameTitleNormalizer {

  /**
   * Removes control characters, stray nulls/whitespace and the U+FFFD replacement char, and
   * collapses runs of whitespace. Raw console headers (XBE certs, TitleMeta.xbx, folder names) can
   * contain padding/nulls or mis-decoded bytes that otherwise render as random symbols in the UI.
   */
  fun sanitize(raw: String?): String =
      raw
          ?.map { ch ->
            when {
              ch == '\uFFFD' -> ' '
              ch == '\r' -> ' '
              ch == '\n' -> ' '
              ch.isISOControl() || ch == '\u0000' -> ' '
              else -> ch
            }
          }
          ?.joinToString("")
          ?.replace(Regex("""\s+"""), " ")
          ?.trim()
          .orEmpty()

  /** Drops a disc qualifier: "Foo (Disc 1)" / "Foo (Disk 1)" -> "Foo", "Foo (Disc 2) (Multiplayer)" -> "Foo (Multiplayer)". */
  fun stripDiscSuffix(name: String?): String =
      name.orEmpty()
          .replace(Regex("""\s*\((?:Disc|Disk)\s+[0-9A-Za-z]+\)\s*""", RegexOption.IGNORE_CASE), " ")
          .replace(Regex("""\s*[-–—]\s*(?:Disc|Disk)\s+[0-9A-Za-z]+""", RegexOption.IGNORE_CASE), " ")
          .replace(Regex("""\s+"""), " ")
          .trim()

  /**
   * Drops parenthetical region/version/format noise the data sets carry — "(NTSC)", "(PAL)",
   * "(NTSC-J)", "(J)", "(USA)", "(GotY)", "(Unofficial DB Name)", "(beta)", "(Demo)". Legit
   * subtitles like "(The Godfather)" or "(Golden Edition)" are left alone.
   */
  fun stripJunkTags(name: String?): String? =
      name?.replace(JUNK_TAGS, " ")?.replace(Regex("""\s+"""), " ")?.trim()

  private val JUNK_TAGS =
      Regex(
          """\s*\((?:NTSC(?:-[JU])?|PAL|J|USA|EUR|KOR|Japan|Region-free|Japanese Version|Asian Version|Updated Version|Unofficial DB Name|XGD3 beta|beta|Demo|GotY|GOTYE)\)\s*""",
          RegexOption.IGNORE_CASE,
      )

  /** Turns a raw string into a clean title: splits run-together words and applies title casing. */
  fun normalize(raw: String?): String {
    val cleaned = (stripJunkTags(stripDiscSuffix(raw)) ?: "").replace(Regex("[™®©†‡]"), " ").replace('_', ' ').trim()
    if (cleaned.isEmpty()) return ""
    val split =
        cleaned
            .replace(" - ", ": ") // scene lists often use " - " where retail uses ": "
            .replace(Regex("([a-z])([A-Z])"), "$1 $2") // "CreedIV" -> "Creed IV", "BlackFlag" -> "Black Flag"
            .replace(Regex("\\s+"), " ")
            .trim()
    return titleCase(split)
  }

  fun titleCase(input: String): String {
    val small =
        setOf(
            "a", "an", "and", "as", "at", "but", "by", "for", "from", "in", "into", "of", "on",
            "or", "the", "to", "vs", "with",
        )
    val words = input.split(' ')
    return words
        .mapIndexed { index, word ->
          if (word.isEmpty()) return@mapIndexed word
          val isAcronym = word.length >= 2 && word.all { it.isUpperCase() }
          val isRoman = word.length <= 4 && word.uppercase(Locale.US).all { it in "IVXLCDM" }
          val isEdge = index == 0 || index == words.size - 1
          when {
            isRoman -> word.uppercase(Locale.US)
            isAcronym || isEdge -> capitalizeFirst(word)
            word.lowercase(Locale.US) in small -> word.lowercase(Locale.US)
            else -> capitalizeFirst(word)
          }
        }
        .joinToString(" ")
  }

  private fun capitalizeFirst(word: String): String =
      word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
}