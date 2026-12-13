package com.example.data

import com.example.model.GamePlatform
import java.net.URI

/**
 * Where artwork for a title can come from, best first.
 *
 * x360db is keyed by title id but only indexes 360-era titles, so Original Xbox rows need another
 * source: libretro-thumbnails mirrors real OG Xbox boxart by name. The region suffix is not known
 * up front, so several spellings are offered as candidates. Pure and network-free — callers verify
 * the URLs before using them.
 */
object ArtworkSources {

  private val REGIONS = listOf("USA", "Europe", "World", "USA, Europe")

  fun candidates(
      boxartUrl: String?,
      titleId: String?,
      title: String?,
      platform: GamePlatform?,
      includeX360Db: Boolean = true,
      alternateTitle: String? = null,
  ): List<String> {
    val urls = LinkedHashSet<String>()
    val supplied = boxartUrl?.trim().orEmpty()
    if (supplied.startsWith("https://")) urls += supplied.take(300)

    val tid = titleId?.trim()?.uppercase().orEmpty()
    val isRealTitle =
        tid.matches(Regex("[0-9A-F]{8}")) && tid != "00000000" && tid != "FFFE07D1" && tid != "FFFE07D2"
    if (!isRealTitle) return urls.toList()

    val isOgXbox = platform == GamePlatform.OG_XBOX
    if (includeX360Db && !isOgXbox) {
      urls +=
          "https://raw.githubusercontent.com/xenia-manager/x360db/main/titles/$tid/artwork/boxart.jpg"
    }
    for (name in listOf(title, alternateTitle)) {
      urls += libretroCandidates(name, isOgXbox)
    }
    return urls.toList()
  }

  /** libretro-thumbnails stores boxart as `<name> (<region>).png` under a per-platform repo. */
  private fun libretroCandidates(title: String?, isOgXbox: Boolean): List<String> {
    val repo = if (isOgXbox) "Microsoft_-_Xbox" else "Microsoft_-_Xbox_360"
    val urls = LinkedHashSet<String>()
    for (variant in titleVariants(title)) {
      for (region in REGIONS) {
        val url =
            runCatching {
                  URI(
                          "https",
                          "raw.githubusercontent.com",
                          "/libretro-thumbnails/$repo/master/Named_Boxarts/$variant ($region).png",
                          null,
                      )
                      .toASCIIString()
                }
                .getOrNull()
        if (url != null) urls += url
      }
    }
    return urls.toList()
  }

  /**
   * Catalogue names and libretro file names disagree: "Grand Theft Auto 3" vs "… III", and
   * "Grand Theft Auto: San Andreas" vs "… - San Andreas". Both spellings are offered as candidates;
   * the resolver keeps the first one that actually serves an image.
   */
  internal fun titleVariants(title: String?): List<String> {
    val raw = title?.trim()?.removeSuffix(".").orEmpty()
    if (raw.isEmpty()) return emptyList()

    // Build spelling variants first, then strip characters that are illegal in a path segment —
    // otherwise the ":" that distinguishes "Auto: San Andreas" from "Auto - San Andreas" is gone.
    val bases = LinkedHashSet<String>()
    bases += raw
    bases += raw.replace(": ", " - ").replace(":", " - ")
    bases += raw.replace(":", " ")

    val variants = LinkedHashSet<String>()
    for (base in bases) {
      val clean =
          base.replace(Regex("""[\\/*?"<>|:]"""), " ").replace(Regex("\\s+"), " ").trim()
      if (clean.isEmpty()) continue
      variants += clean
      val trailingArabic = Regex("""\s(\d{1,2})$""").find(clean)
      if (trailingArabic != null) {
        val arabic = trailingArabic.groupValues[1].toIntOrNull()
        ROMAN_NUMERALS[arabic]?.let { variants += clean.replaceRange(trailingArabic.range, " $it") }
      }
      val trailingRoman = Regex("""\s(I{1,3}|IV|V|VI{1,3}|IX|X|XI|XII)$""").find(clean)
      if (trailingRoman != null) {
        ROMAN_TO_ARABIC[trailingRoman.groupValues[1]]?.let {
          variants += clean.replaceRange(trailingRoman.range, " $it")
        }
      }
    }
    return variants.map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }.distinct()
  }

  private val ROMAN_NUMERALS =
      mapOf(
          1 to "I",
          2 to "II",
          3 to "III",
          4 to "IV",
          5 to "V",
          6 to "VI",
          7 to "VII",
          8 to "VIII",
          9 to "IX",
          10 to "X",
          11 to "XI",
          12 to "XII",
      )
  private val ROMAN_TO_ARABIC = ROMAN_NUMERALS.entries.associate { (arabic, roman) -> roman to arabic }
}
