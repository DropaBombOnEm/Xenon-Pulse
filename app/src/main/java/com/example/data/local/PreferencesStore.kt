package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by
    preferencesDataStore(name = "xenon_pulse_prefs")

data class AppPreferences(
    val activeConsoleId: Long? = null,
    val pollingIntervalSeconds: Int = 15,
    /** Name of a `ThemeStyle`; stored as text so the data layer does not depend on the UI. */
    val themeStyle: String = "DEFAULT_XENON",
    /** Xbox 360 look: dark (default) or light. Only the Xbox 360 theme reads it. */
    val x360Dark: Boolean = true,
    /** Navigation in the top bar instead of the bottom; off by default for every theme. */
    val topDock: Boolean = false,
    /** OG Xbox theme: drifting background glow. On by default. */
    val bgAnimation: Boolean = true,
    /** Look for a newer GitHub release when the app is opened and the interval has passed. */
    val updateCheckEnabled: Boolean = true,
    val updateIntervalHours: Int = 24,
    val lastUpdateCheckMs: Long = 0L,
    /** A version the user chose "Skip" on; not offered again until a newer one appears. */
    val skippedVersion: String = "",
)

class PreferencesStore(private val context: Context) {

  private object Keys {
    val ACTIVE_CONSOLE_ID = longPreferencesKey("active_console_id")
    val POLLING_INTERVAL_SEC = intPreferencesKey("polling_interval_sec")
    val BUNDLED_CATALOG_VERSION = intPreferencesKey("bundled_catalog_version")
    val THEME_STYLE = stringPreferencesKey("theme_style")
    val X360_DARK = booleanPreferencesKey("x360_dark")
    val TOP_DOCK = booleanPreferencesKey("top_dock")
    val BG_ANIMATION = booleanPreferencesKey("bg_animation")
    val UPDATE_CHECK_ENABLED = booleanPreferencesKey("update_check_enabled")
    val UPDATE_INTERVAL_HOURS = intPreferencesKey("update_interval_hours")
    val LAST_UPDATE_CHECK = longPreferencesKey("last_update_check_ms")
    val SKIPPED_VERSION = stringPreferencesKey("skipped_update_version")

    val DISCORD_ENABLED = booleanPreferencesKey("discord_enabled")
    val DISCORD_USE_DEFAULT = booleanPreferencesKey("discord_use_default")
    val DISCORD_APP_ID = stringPreferencesKey("discord_app_id")
    val DISCORD_CLIENT = stringPreferencesKey("discord_client_package")
    val DISCORD_NAME_TEMPLATE = stringPreferencesKey("discord_name_template")
    val DISCORD_IMAGE = stringPreferencesKey("discord_image_url")
    val DISCORD_DETAILS = stringPreferencesKey("discord_details_template")
    val DISCORD_STATE = stringPreferencesKey("discord_state_template")
    val DISCORD_TIMER = booleanPreferencesKey("discord_show_timer")
    val DISCORD_TIMER_RESET = booleanPreferencesKey("discord_timer_reset_on_change")
    val DISCORD_IMAGE_MODE =stringPreferencesKey("discord_image_mode")
    val DISCORD_BOXART = booleanPreferencesKey("discord_show_boxart")
    val DISCORD_ONE_TO_ONE_ICONS = booleanPreferencesKey("discord_1_to_1_icons")
    val DISCORD_BTN1_ENABLED = booleanPreferencesKey("discord_btn1_enabled")
    val DISCORD_BTN2_ENABLED = booleanPreferencesKey("discord_btn2_enabled")

  }

  val preferencesFlow: Flow<AppPreferences> =
      context.dataStore.data.map { prefs ->
        AppPreferences(
            activeConsoleId = prefs[Keys.ACTIVE_CONSOLE_ID],
            pollingIntervalSeconds = prefs[Keys.POLLING_INTERVAL_SEC] ?: 15,
            themeStyle = prefs[Keys.THEME_STYLE] ?: "DEFAULT_XENON",
            x360Dark = prefs[Keys.X360_DARK] ?: true,
            topDock = prefs[Keys.TOP_DOCK] ?: false,
            bgAnimation = prefs[Keys.BG_ANIMATION] ?: true,
            updateCheckEnabled = prefs[Keys.UPDATE_CHECK_ENABLED] ?: true,
            updateIntervalHours = prefs[Keys.UPDATE_INTERVAL_HOURS] ?: 24,
            lastUpdateCheckMs = prefs[Keys.LAST_UPDATE_CHECK] ?: 0L,
            skippedVersion = prefs[Keys.SKIPPED_VERSION] ?: "",
        )
      }

  suspend fun setUpdateCheckEnabled(on: Boolean) {
    context.dataStore.edit { prefs -> prefs[Keys.UPDATE_CHECK_ENABLED] = on }
  }

  suspend fun setUpdateIntervalHours(hours: Int) {
    context.dataStore.edit { prefs -> prefs[Keys.UPDATE_INTERVAL_HOURS] = hours.coerceIn(1, 24 * 30) }
  }

  suspend fun setLastUpdateCheck(timeMs: Long) {
    context.dataStore.edit { prefs -> prefs[Keys.LAST_UPDATE_CHECK] = timeMs }
  }

  suspend fun setSkippedVersion(version: String) {
    context.dataStore.edit { prefs -> prefs[Keys.SKIPPED_VERSION] = version }
  }

  /** Synchronous mirror of the theme so the first frame already uses the right look (no flash). */
  private val themeCache = context.getSharedPreferences("theme_cache", Context.MODE_PRIVATE)

  fun cachedThemeStyle(): String = themeCache.getString("style", null) ?: "DEFAULT_XENON"

  fun cachedX360Dark(): Boolean = themeCache.getBoolean("x360_dark", true)

  fun cachedTopDock(): Boolean = themeCache.getBoolean("top_dock", false)

  suspend fun setX360Dark(dark: Boolean) {
    themeCache.edit().putBoolean("x360_dark", dark).apply()
    context.dataStore.edit { prefs -> prefs[Keys.X360_DARK] = dark }
  }

  suspend fun setTopDock(top: Boolean) {
    themeCache.edit().putBoolean("top_dock", top).apply()
    context.dataStore.edit { prefs -> prefs[Keys.TOP_DOCK] = top }
  }

  suspend fun setBgAnimation(on: Boolean) {
    context.dataStore.edit { prefs -> prefs[Keys.BG_ANIMATION] = on }
  }

  suspend fun setThemeStyle(name: String) {
    themeCache.edit().putString("style", name).apply()
    context.dataStore.edit { prefs -> prefs[Keys.THEME_STYLE] = name }
  }

  suspend fun setActiveConsoleId(id: Long?) {
    context.dataStore.edit { prefs ->
      if (id == null) prefs.remove(Keys.ACTIVE_CONSOLE_ID) else prefs[Keys.ACTIVE_CONSOLE_ID] = id
    }
  }

  suspend fun setPollingIntervalSeconds(seconds: Int) {
    context.dataStore.edit { prefs -> prefs[Keys.POLLING_INTERVAL_SEC] = seconds.coerceIn(2, 30) }
  }

  /** One-shot guard so the bundled catalogue is seeded into the database only once. */
  suspend fun bundledCatalogSeedVersion(): Int =
      context.dataStore.data.first()[Keys.BUNDLED_CATALOG_VERSION] ?: 0

  suspend fun setBundledCatalogSeedVersion(version: Int) {
    context.dataStore.edit { prefs -> prefs[Keys.BUNDLED_CATALOG_VERSION] = version }
  }

  val discordFlow: Flow<DiscordSettings> =
      context.dataStore.data.map { prefs ->
        DiscordSettings(
            enabled = prefs[Keys.DISCORD_ENABLED] ?: false,
            useDefaultApplicationId = prefs[Keys.DISCORD_USE_DEFAULT] ?: true,
            applicationId = prefs[Keys.DISCORD_APP_ID] ?: "",
            clientPackage = prefs[Keys.DISCORD_CLIENT] ?: "",
            nameTemplate = prefs[Keys.DISCORD_NAME_TEMPLATE] ?: "Xenon Pulse - Xbox 360 Companion",
            detailsTemplate = prefs[Keys.DISCORD_DETAILS] ?: "{game}",
            stateTemplate = prefs[Keys.DISCORD_STATE] ?: "{platform}",
            showTimer = prefs[Keys.DISCORD_TIMER] ?: true,
            resetTimerOnChange = prefs[Keys.DISCORD_TIMER_RESET] ?: false,
            imageMode =
                DiscordImageMode.fromName(prefs[Keys.DISCORD_IMAGE_MODE])
                    ?: if (
                        prefs[Keys.DISCORD_BOXART] == null &&
                            prefs[Keys.DISCORD_ONE_TO_ONE_ICONS] == null &&
                            prefs[Keys.DISCORD_IMAGE].isNullOrBlank()
                    ) {
                      // Nothing saved under either the current or the retired settings: use the
                      // default (Box Art + Icon) instead of the legacy mapping's box-art-only.
                      DiscordSettings().imageMode
                    } else {
                      DiscordImageMode.migrate(
                          showBoxart = prefs[Keys.DISCORD_BOXART] ?: true,
                          oneToOneIcons = prefs[Keys.DISCORD_ONE_TO_ONE_ICONS] ?: false,
                          customUrl = prefs[Keys.DISCORD_IMAGE] ?: "",
                      )
                    },
            customImageUrl = prefs[Keys.DISCORD_IMAGE] ?: "",
            button1Enabled = prefs[Keys.DISCORD_BTN1_ENABLED] ?: false,
            button2Enabled = prefs[Keys.DISCORD_BTN2_ENABLED] ?: false,
        )
      }

  suspend fun setDiscord(settings: DiscordSettings) {
    context.dataStore.edit { prefs ->
      prefs[Keys.DISCORD_ENABLED] = settings.enabled
      prefs[Keys.DISCORD_USE_DEFAULT] = settings.useDefaultApplicationId
      prefs[Keys.DISCORD_APP_ID] = settings.applicationId.trim()
      prefs[Keys.DISCORD_CLIENT] = settings.clientPackage.trim()
      prefs[Keys.DISCORD_NAME_TEMPLATE] = settings.nameTemplate
      prefs[Keys.DISCORD_DETAILS] = settings.detailsTemplate
      prefs[Keys.DISCORD_STATE] = settings.stateTemplate
      prefs[Keys.DISCORD_TIMER] = settings.showTimer
      prefs[Keys.DISCORD_TIMER_RESET] = settings.resetTimerOnChange
      prefs[Keys.DISCORD_IMAGE_MODE] = settings.imageMode.name
      prefs[Keys.DISCORD_IMAGE] = settings.customImageUrl.trim()
      prefs[Keys.DISCORD_BTN1_ENABLED] = settings.button1Enabled
      prefs[Keys.DISCORD_BTN2_ENABLED] = settings.button2Enabled
    }
  }
}
