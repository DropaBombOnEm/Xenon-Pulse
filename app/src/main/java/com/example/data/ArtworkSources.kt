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
    urls += libretroCandidates(title, isOgXbox)
    return urls.toList()
  }

  /** libretro-thumbnails stores boxart as `<name> (<region>).png` under a per-platform repo. */
  private fun libretroCandidates(title: String?, isOgXbox: Boolean): List<String> {
    val base =
        title
            ?.replace(Regex("""[\\/:*?"<>|]"""), " ")
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.removeSuffix(".")
            .orEmpty()
    if (base.isEmpty()) return emptyList()
    val repo = if (isOgXbox) "Microsoft_-_Xbox" else "Microsoft_-_Xbox_360"
    return REGIONS.mapNotNull { region ->
      runCatching {
            URI(
                    "https",
                    "raw.githubusercontent.com",
                    "/libretro-thumbnails/$repo/master/Named_Boxarts/$base ($region).png",
                    null,
                )
                .toASCIIString()
          }
          .getOrNull()
    }
  }
}
