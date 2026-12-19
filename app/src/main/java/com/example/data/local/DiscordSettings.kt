package com.example.data.local

import com.example.model.GamePlatform

/**
 * Everything the user can tune about the Discord card. Off by default; nothing is published
 * until an application ID is supplied by the user.
 */
data class DiscordSettings(
    val enabled: Boolean = false,
    val useDefaultApplicationId: Boolean = true,
    val applicationId: String = "",
    val clientPackage: String = "",
    val nameTemplate: String = "Xenon Pulse - Xbox 360 Companion",
    val detailsTemplate: String = "{game}",
    val stateTemplate: String = "{platform}",
    val showTimer: Boolean = true,
    val showBoxart: Boolean = true,
    val customImageUrl: String = "",
    val useOneToOneIcons: Boolean = false,
    val button1Enabled: Boolean = false,
    val button2Enabled: Boolean = false,
) {
  /** The privately-defaulted client: the built-in app while the Use Default switch is on. */
  val effectiveApplicationId: String
    get() = if (useDefaultApplicationId) DEFAULT_DISCORD_APPLICATION_ID else applicationId.trim()

  val hasValidApplicationId: Boolean
    get() = effectiveApplicationId.let { it.length >= 17 && it.all(Char::isDigit) }

  /** Discord publishes nothing useful without an ID, so treat that as "not configured". */
  val isConfigured: Boolean
    get() = enabled && hasValidApplicationId
}

/** Built-in Discord client used while the "Use Default" switch is on. Kept out of the UI - the number itself is never displayed. */
internal const val DEFAULT_DISCORD_APPLICATION_ID = "1581548724063043717"

/**
 * Discord rejects `details`, `state` and image captions outside 2..128 characters, and does no
 * client-side validation before the call, so everything is clamped here.
 */
object DiscordCardText {
  const val MIN_LENGTH = 2
  const val MAX_LENGTH = 128

  /** Fixed labels and target for the two presence buttons. */
  const val GAME_INFO_BUTTON_LABEL = "Game Info"
  const val GITHUB_BUTTON_LABEL = "Xenon Pulse - Github"
  const val GITHUB_URL = "https://github.com/DropaBombOnEm/Xenon-Pulse"

  /** Generic 360 sphere used as the last-resort image when a title has none of its own. */
  const val FALLBACK_ARTWORK_URL =
      "https://www.gamespot.com/wp-content/uploads/original/1601/16018044/4689246-xbox-11.jpg"

  /** MobCat's square game icons, keyed by title id (`icon/<first4>/<titleId>.png`). */
  const val MOBCAT_OG_ICON_BASE =
      "https://raw.githubusercontent.com/MobCat/MobCats-original-xbox-game-list/main/icon"
  const val MOBCAT_360_ICON_BASE =
      "https://raw.githubusercontent.com/MobCat/MobCats-xbox-360-game-list/main/icon"

  /**
   * The MobCat 1:1 game icon for a title id, or null for an id that is not a real 8-hex retail
   * title (dashboards, idle, homebrew) or an id MobCat does not index.
   */
  fun oneToOneIconUrl(titleId: String?, platform: GamePlatform?): String? {
    val id = titleId?.trim()?.uppercase(java.util.Locale.US).orEmpty()
    if (id.length != 8 || id.any { it !in '0'..'9' && it !in 'A'..'F' }) return null
    val repo = if (platform == GamePlatform.OG_XBOX) MOBCAT_OG_ICON_BASE else MOBCAT_360_ICON_BASE
    return "$repo/${id.take(4)}/$id.png"
  }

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

  /**
   * The two presence buttons. Button 1 links to the current game's IGDB page and is omitted when the
   * title has no IGDB entry; button 2 is a fixed link to the project on GitHub. Labels are fixed.
   */
  fun buttons(settings: DiscordSettings, igdbUrl: String?): List<Pair<String, String>> =
      buildList {
        if (settings.button1Enabled && !igdbUrl.isNullOrBlank()) {
          add(GAME_INFO_BUTTON_LABEL to igdbUrl)
        }
        if (settings.button2Enabled) {
          add(GITHUB_BUTTON_LABEL to GITHUB_URL)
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
    if (!settings.showBoxart && !settings.useOneToOneIcons) return emptyList()
    val candidates = mutableListOf<String>()
    // MobCat's square game icons win when the toggle is on: they are keyed by title id (best
    // fidelity), then the usual boxart list backs up any title id MobCat has not indexed yet.
    if (settings.useOneToOneIcons) {
      oneToOneIconUrl(titleId, platform)?.let { candidates += it }
    }
    if (settings.showBoxart) {
      candidates +=
          com.example.data.ArtworkSources.candidates(
              boxartUrl = boxartUrl,
              titleId = titleId,
              title = title,
              platform = platform,
              includeX360Db = true,
          )
    }
    // Dashboards, homebrew and unknown titles have no cover of their own, and a dead upstream URL
    // would otherwise leave Discord with an empty large image. Append a generic Xbox sphere as the
    // last resort so a card always has verified artwork.
    candidates += FALLBACK_ARTWORK_URL
    return candidates.distinct()
  }
}
