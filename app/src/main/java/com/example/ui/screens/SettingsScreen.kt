package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.MediaAssetPack
import com.example.data.discord.DiscordStatus
import com.example.data.local.DiscordSettings
import com.example.ui.components.DiscordSettingsCard
import kotlinx.coroutines.launch

/** Everything configurable that is not a console or a game: Discord presence, offline media and metadata. */
@Composable
fun SettingsScreen(
    discordSettings: DiscordSettings,
    discordStatus: DiscordStatus,
    onUpdateDiscord: (DiscordSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
  Column(
      modifier =
          modifier
              .fillMaxSize()
              .verticalScroll(rememberScrollState())
              .padding(horizontal = 16.dp, vertical = 12.dp)
              .testTag("settings_screen"),
      verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Text("Settings", style = MaterialTheme.typography.titleLarge)
    OfflineMediaCard()
    DiscordSettingsCard(
        settings = discordSettings,
        status = discordStatus,
        onUpdate = onUpdateDiscord,
    )
  }
}

/**
 * Downloads/installs the on-demand Play Asset Delivery pack that ships every screenshot and video
 * thumbnail for offline viewing. Playback of the videos themselves still needs a connection.
 */
@Composable
private fun OfflineMediaCard() {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val state by MediaAssetPack.state.collectAsStateWithLifecycle()

  Card(
      modifier = Modifier.fillMaxWidth().testTag("offline_media_card"),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
  ) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text("Offline Media", style = MaterialTheme.typography.titleMedium)
      Text(
          "Preloads every game's screenshots and video thumbnails so the detail page shows them "
              + "with no network. The pack is a one-time ~550 MB download; actual video playback "
              + "still streams from YouTube.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      when (val current = state) {
        is MediaAssetPack.UiState.NotInstalled ->
            Button(
                onClick = { scope.launch { MediaAssetPack.install(context) } },
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("download_media_pack_button"),
            ) {
              Text("Download media pack (~550 MB)")
            }
        is MediaAssetPack.UiState.Downloading -> {
          LinearProgressIndicator(modifier = Modifier.fillMaxWidth().testTag("media_pack_progress"))
          Text(
              "Downloading media pack…",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        is MediaAssetPack.UiState.Installed ->
            Text(
                "Media pack installed - screenshots and video thumbnails now load offline.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        is MediaAssetPack.UiState.Error ->
            Text(
                current.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
      }
    }
  }
}
