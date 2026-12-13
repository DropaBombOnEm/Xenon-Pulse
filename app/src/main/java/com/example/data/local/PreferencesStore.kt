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
    val lastCatalogSyncMs: Long? = null,
    val autoEnrichWhenOnline: Boolean = true,
)

class PreferencesStore(private val context: Context) {

  private object Keys {
    val ACTIVE_CONSOLE_ID = longPreferencesKey("active_console_id")
    val POLLING_INTERVAL_SEC = intPreferencesKey("polling_interval_sec")
    val LAST_CATALOG_SYNC_MS = longPreferencesKey("last_catalog_sync_ms")
    val AUTO_ENRICH_ONLINE = booleanPreferencesKey("auto_enrich_online")

    val DISCORD_ENABLED = booleanPreferencesKey("discord_enabled")
    val DISCORD_APP_ID = stringPreferencesKey("discord_app_id")
    val DISCORD_CLIENT = stringPreferencesKey("discord_client_package")
    val DISCORD_IMAGE = stringPreferencesKey("discord_image_url")
    val DISCORD_X360DB_ART = booleanPreferencesKey("discord_x360db_art")
    val DISCORD_DETAILS = stringPreferencesKey("discord_details_template")
    val DISCORD_STATE = stringPreferencesKey("discord_state_template")
    val DISCORD_TIMER = booleanPreferencesKey("discord_show_timer")
    val DISCORD_BOXART = booleanPreferencesKey("discord_show_boxart")
    val DISCORD_HTTPS_ONLY = booleanPreferencesKey("discord_https_only")
    val DISCORD_BTN1_ENABLED = booleanPreferencesKey("discord_btn1_enabled")
    val DISCORD_BTN1_LABEL = stringPreferencesKey("discord_btn1_label")
    val DISCORD_BTN1_URL = stringPreferencesKey("discord_btn1_url")
    val DISCORD_BTN2_ENABLED = booleanPreferencesKey("discord_btn2_enabled")
    val DISCORD_BTN2_LABEL = stringPreferencesKey("discord_btn2_label")
    val DISCORD_BTN2_URL = stringPreferencesKey("discord_btn2_url")

    val IGDB_CLIENT_ID = stringPreferencesKey("igdb_client_id")
    val IGDB_CLIENT_SECRET = stringPreferencesKey("igdb_client_secret")
  }

  val igdbFlow: Flow<IgdbSettings> =
      context.dataStore.data.map { prefs ->
        IgdbSettings(
            clientId = prefs[Keys.IGDB_CLIENT_ID] ?: "",
            clientSecret = prefs[Keys.IGDB_CLIENT_SECRET] ?: "",
        )
      }

  suspend fun setIgdb(settings: IgdbSettings) {
    context.dataStore.edit { prefs ->
      prefs[Keys.IGDB_CLIENT_ID] = settings.clientId.trim()
      prefs[Keys.IGDB_CLIENT_SECRET] = settings.clientSecret.trim()
    }
  }

  /** One-shot read for the enrichment path, which has no UI scope to collect a flow in. */
  suspend fun igdb(): IgdbSettings {
    val prefs = context.dataStore.data.first()
    return IgdbSettings(
        clientId = prefs[Keys.IGDB_CLIENT_ID] ?: "",
        clientSecret = prefs[Keys.IGDB_CLIENT_SECRET] ?: "",
    )
  }

  val preferencesFlow: Flow<AppPreferences> =
      context.dataStore.data.map { prefs ->
        AppPreferences(
            activeConsoleId = prefs[Keys.ACTIVE_CONSOLE_ID],
            pollingIntervalSeconds = prefs[Keys.POLLING_INTERVAL_SEC] ?: 15,
            lastCatalogSyncMs = prefs[Keys.LAST_CATALOG_SYNC_MS],
            autoEnrichWhenOnline = prefs[Keys.AUTO_ENRICH_ONLINE] ?: true,
        )
      }

  suspend fun setActiveConsoleId(id: Long?) {
    context.dataStore.edit { prefs ->
      if (id == null) prefs.remove(Keys.ACTIVE_CONSOLE_ID) else prefs[Keys.ACTIVE_CONSOLE_ID] = id
    }
  }

  suspend fun setPollingIntervalSeconds(seconds: Int) {
    context.dataStore.edit { prefs -> prefs[Keys.POLLING_INTERVAL_SEC] = seconds.coerceIn(2, 30) }
  }

  suspend fun setLastCatalogSyncMs(epochMs: Long) {
    context.dataStore.edit { prefs -> prefs[Keys.LAST_CATALOG_SYNC_MS] = epochMs }
  }

  suspend fun setAutoEnrichWhenOnline(enabled: Boolean) {
    context.dataStore.edit { prefs -> prefs[Keys.AUTO_ENRICH_ONLINE] = enabled }
  }

  val discordFlow: Flow<DiscordSettings> =
      context.dataStore.data.map { prefs ->
        DiscordSettings(
            enabled = prefs[Keys.DISCORD_ENABLED] ?: false,
            applicationId = prefs[Keys.DISCORD_APP_ID] ?: "",
            clientPackage = prefs[Keys.DISCORD_CLIENT] ?: "",
            detailsTemplate = prefs[Keys.DISCORD_DETAILS] ?: "{game}",
            stateTemplate = prefs[Keys.DISCORD_STATE] ?: "{ip} · {protocol}",
            showTimer = prefs[Keys.DISCORD_TIMER] ?: true,
            showBoxart = prefs[Keys.DISCORD_BOXART] ?: true,
            customImageUrl = prefs[Keys.DISCORD_IMAGE] ?: "",
            useX360DbArtwork = prefs[Keys.DISCORD_X360DB_ART] ?: true,
            httpsOnlyImages = prefs[Keys.DISCORD_HTTPS_ONLY] ?: true,
            button1Enabled = prefs[Keys.DISCORD_BTN1_ENABLED] ?: false,
            button1Label = prefs[Keys.DISCORD_BTN1_LABEL] ?: "",
            button1Url = prefs[Keys.DISCORD_BTN1_URL] ?: "",
            button2Enabled = prefs[Keys.DISCORD_BTN2_ENABLED] ?: false,
            button2Label = prefs[Keys.DISCORD_BTN2_LABEL] ?: "",
            button2Url = prefs[Keys.DISCORD_BTN2_URL] ?: "",
        )
      }

  suspend fun setDiscord(settings: DiscordSettings) {
    context.dataStore.edit { prefs ->
      prefs[Keys.DISCORD_ENABLED] = settings.enabled
      prefs[Keys.DISCORD_APP_ID] = settings.applicationId.trim()
      prefs[Keys.DISCORD_CLIENT] = settings.clientPackage.trim()
      prefs[Keys.DISCORD_DETAILS] = settings.detailsTemplate
      prefs[Keys.DISCORD_STATE] = settings.stateTemplate
      prefs[Keys.DISCORD_TIMER] = settings.showTimer
      prefs[Keys.DISCORD_BOXART] = settings.showBoxart
      prefs[Keys.DISCORD_IMAGE] = settings.customImageUrl.trim()
      prefs[Keys.DISCORD_X360DB_ART] = settings.useX360DbArtwork
      prefs[Keys.DISCORD_HTTPS_ONLY] = settings.httpsOnlyImages
      prefs[Keys.DISCORD_BTN1_ENABLED] = settings.button1Enabled
      prefs[Keys.DISCORD_BTN1_LABEL] = settings.button1Label.trim()
      prefs[Keys.DISCORD_BTN1_URL] = settings.button1Url.trim()
      prefs[Keys.DISCORD_BTN2_ENABLED] = settings.button2Enabled
      prefs[Keys.DISCORD_BTN2_LABEL] = settings.button2Label.trim()
      prefs[Keys.DISCORD_BTN2_URL] = settings.button2Url.trim()
    }
  }
}
