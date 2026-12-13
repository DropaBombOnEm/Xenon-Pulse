package com.example.data.local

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
   * Discord fetches remote images over TLS, so only https URLs are ever sent — a plain-http
   * boxart URL renders as a broken-image icon. A custom URL wins when set.
   */
  fun imageUrl(candidate: String?, titleId: String?, settings: DiscordSettings): String? {
    val custom = settings.customImageUrl.trim()
    if (custom.startsWith("https://")) return custom.take(300)
    if (!settings.showBoxart) return null
    val url = candidate?.trim().orEmpty()
    if (url.startsWith("https://")) return url.take(300)
    // Boxart is usually http://download.xbox.com/... which Discord cannot fetch. The x360db repo
    // serves the same artwork over https, addressed by title id.
    if (settings.useX360DbArtwork) {
      val tid = titleId?.trim()?.uppercase().orEmpty()
      val isRealTitle = tid.matches(Regex("[0-9A-F]{8}")) &&
          tid != "00000000" &&
          tid != "FFFE07D1" &&
          tid != "FFFE07D2"
      if (isRealTitle) {
        return "https://raw.githubusercontent.com/xenia-manager/x360db/main/titles/$tid/artwork/boxart.jpg"
      }
    }
    return null
  }
}
