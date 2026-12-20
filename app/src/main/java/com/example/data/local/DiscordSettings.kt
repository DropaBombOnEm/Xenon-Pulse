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
    /** Restart the elapsed timer whenever the game or app changes. */
    val resetTimerOnChange: Boolean = false,
    /** One choice for both image slots, so conflicting combinations cannot exist. */
    val imageMode: DiscordImageMode = DiscordImageMode.BOX_ART_LARGE_ICON_SMALL,
    /** Used only in [DiscordImageMode.CUSTOM]. */
    val customImageUrl: String = "",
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

/** What goes in Discord's large and small image slots. */
enum class DiscordImageMode(val label: String, val hint: String) {
  BOX_ART_LARGE_ICON_SMALL("Box Art + Icon", "Large: Box Art. Small: Icon."),
  ICON_LARGE_BOX_ART_SMALL("Icon + Box Art", "Large: Icon. Small: Box Art."),
  BOX_ART_ONLY("Box Art only", "Large: Box Art. No small image."),
  ICON_ONLY("Icon only", "Large: Icon. No small image."),
  CUSTOM("Custom image", "Large: your own image (https link). No small image."),
  NONE("No images", "Text only.");

  companion object {
    fun fromName(name: String?): DiscordImageMode? = entries.firstOrNull { it.name == name }

    /** Maps the retired boxart / 1:1-icon / custom-URL settings onto the single mode. */
    fun migrate(showBoxart: Boolean, oneToOneIcons: Boolean, customUrl: String): DiscordImageMode =
        when {
          customUrl.trim().startsWith("https://") -> CUSTOM
          showBoxart && oneToOneIcons -> BOX_ART_LARGE_ICON_SMALL
          oneToOneIcons -> ICON_ONLY
          showBoxart -> BOX_ART_ONLY
          else -> NONE
        }
  }
}

/** Candidate URLs for the large and small image slots; the caller verifies each over HTTP. */
data class DiscordImagePlan(val large: List<String>, val small: List<String>)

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
   * The artwork the card may use, best first. Discord fetches these itself over TLS, so only https
   * is ever offered. Candidate lists, not single URLs: Discord draws an "unknown asset" glyph for
   * anything that does not load, so the caller verifies each entry before publishing. The generic
   * sphere backs up the large image only, and the small slot never repeats the large image.
   */
  fun imagePlan(
      boxartUrl: String?,
      titleId: String?,
      title: String?,
      platform: GamePlatform?,
      settings: DiscordSettings,
  ): DiscordImagePlan {
    val box by lazy {
      com.example.data.ArtworkSources.candidates(
          boxartUrl = boxartUrl,
          titleId = titleId,
          title = title,
          platform = platform,
          includeX360Db = true,
      )
    }
    val icon = listOfNotNull(oneToOneIconUrl(titleId, platform))
    val sphere = listOf(FALLBACK_ARTWORK_URL)
    return when (settings.imageMode) {
      DiscordImageMode.BOX_ART_LARGE_ICON_SMALL -> DiscordImagePlan((box + sphere).distinct(), (icon + sphere).distinct())
      DiscordImageMode.ICON_LARGE_BOX_ART_SMALL -> DiscordImagePlan((icon + box + sphere).distinct(), box)
      DiscordImageMode.BOX_ART_ONLY -> DiscordImagePlan((box + sphere).distinct(), emptyList())
      DiscordImageMode.ICON_ONLY -> DiscordImagePlan((icon + sphere).distinct(), emptyList())
      DiscordImageMode.CUSTOM -> {
        val custom = settings.customImageUrl.trim()
        DiscordImagePlan(
            if (custom.startsWith("https://")) listOf(custom.take(300)) else sphere,
            emptyList(),
        )
      }
      DiscordImageMode.NONE -> DiscordImagePlan(emptyList(), emptyList())
    }
  }
}
