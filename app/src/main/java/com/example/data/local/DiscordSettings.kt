package com.example.data.local

import com.example.model.GamePlatform

/**
 * Everything the user can tune about the Discord card. Off by default; nothing is published
 * until an application ID is supplied by the user.
 */
data class DiscordSettings(
    val enabled: Boolean = false,
    val applicationId: String = "",
    val clientPackage: String = "",
    val detailsTemplate: String = "{game}",
    val stateTemplate: String = "{ip} · {protocol}",
    val showTimer: Boolean = true,
    val showBoxart: Boolean = true,
    val customImageUrl: String = "",
    val useX360DbArtwork: Boolean = true,
    val httpsOnlyImages: Boolean = true,
    val button1Enabled: Boolean = false,
    val button1Label: String = "",
    val button1Url: String = "",
    val button2Enabled: Boolean = false,
    val button2Label: String = "",
    val button2Url: String = "",
) {
  val hasValidApplicationId: Boolean
    get() = applicationId.trim().let { it.length >= 17 && it.all(Char::isDigit) }

  /** Discord publishes nothing useful without an ID, so treat that as "not configured". */
  val isConfigured: Boolean
    get() = enabled && hasValidApplicationId
}

/**
 * Discord rejects `details`, `state` and image captions outside 2..128 characters, and does no
 * client-side validation before the call, so everything is clamped here.
 */
object DiscordCardText {
  const val MIN_LENGTH = 2
  const val MAX_LENGTH = 128
  private const val MAX_BUTTON_LABEL = 32
  private const val MAX_URL = 256

  fun render(template: String, values: Map<String, String>): String {
    var out = template
    for ((key, value) in values) {
      out = out.replace("{$key}", value)
    }
    return clamp(out)
  }

  fun clamp(value: String): String {
    val trimmed = value.trim().take(MAX_LENGTH)
    return if (trimmed.length < MIN_LENGTH) "" else trimmed
  }

  /** Button slots default to off; a slot needs both a label and an http(s) URL to be sent. */
  fun buttons(settings: DiscordSettings): List<Pair<String, String>> =
      buildList {
            addIfValid(settings.button1Enabled, settings.button1Label, settings.button1Url)
            addIfValid(settings.button2Enabled, settings.button2Label, settings.button2Url)
          }
          .take(2)

  private fun MutableList<Pair<String, String>>.addIfValid(
      enabled: Boolean,
      label: String,
      url: String,
  ) {
    if (!enabled) return
    val cleanLabel = label.trim().take(MAX_BUTTON_LABEL)
    val cleanUrl = url.trim().take(MAX_URL)
    if (cleanLabel.isNotEmpty() && (cleanUrl.startsWith("https://") || cleanUrl.startsWith("http://"))) {
      add(cleanLabel to cleanUrl)
    }
  }

  /**
   * Every artwork URL the card may use, best first. Discord fetches these itself over TLS, so only
   * https is ever offered; a plain-http boxart URL renders as a broken-image icon.
   *
   * The list is a *candidate* list on purpose: Discord draws its "unknown asset" glyph for anything
   * that does not load, so the caller verifies each entry over HTTP before publishing. x360db is
   * keyed by title id but only covers 360-era titles, while libretro-thumbnails mirrors real OG
   * Xbox boxart by name (the region suffix is unknown until probed).
   */
  fun imageCandidates(
      boxartUrl: String?,
      titleId: String?,
      title: String?,
      platform: GamePlatform?,
      settings: DiscordSettings,
  ): List<String> {
    val custom = settings.customImageUrl.trim()
    if (custom.startsWith("https://")) return listOf(custom.take(300))
    if (!settings.showBoxart) return emptyList()

    val urls = LinkedHashSet<String>()
    val supplied = boxartUrl?.trim().orEmpty()
    if (supplied.startsWith("https://")) urls += supplied.take(300)

    val tid = titleId?.trim()?.uppercase().orEmpty()
    val isRealTitle = tid.matches(Regex("[0-9A-F]{8}")) &&
        tid != "00000000" &&
        tid != "FFFE07D1" &&
        tid != "FFFE07D2"
    if (!isRealTitle) return urls.toList()

    val isOgXbox = platform == GamePlatform.OG_XBOX
    if (settings.useX360DbArtwork && !isOgXbox) {
      urls += "https://raw.githubusercontent.com/xenia-manager/x360db/main/titles/$tid/artwork/boxart.jpg"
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
            java.net.URI(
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

  private val REGIONS = listOf("USA", "Europe", "World", "USA, Europe")
}
