package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by
    preferencesDataStore(name = "xenon_pulse_prefs")

data class AppPreferences(
    val activeConsoleId: Long? = null,
    val pollingIntervalSeconds: Int = 4,
    val lastCatalogSyncMs: Long? = null,
    val autoEnrichWhenOnline: Boolean = true,
)

class PreferencesStore(private val context: Context) {

  private object Keys {
    val ACTIVE_CONSOLE_ID = longPreferencesKey("active_console_id")
    val POLLING_INTERVAL_SEC = intPreferencesKey("polling_interval_sec")
    val LAST_CATALOG_SYNC_MS = longPreferencesKey("last_catalog_sync_ms")
    val AUTO_ENRICH_ONLINE = booleanPreferencesKey("auto_enrich_online")
  }

  val preferencesFlow: Flow<AppPreferences> =
      context.dataStore.data.map { prefs ->
        AppPreferences(
            activeConsoleId = prefs[Keys.ACTIVE_CONSOLE_ID],
            pollingIntervalSeconds = prefs[Keys.POLLING_INTERVAL_SEC] ?: 4,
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
}
