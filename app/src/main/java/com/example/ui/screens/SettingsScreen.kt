package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.discord.DiscordStatus
import com.example.data.local.DiscordSettings
import com.example.data.local.IgdbSettings
import com.example.ui.components.DiscordSettingsCard
import com.example.ui.components.IgdbSettingsCard

/** Everything configurable that is not a console or a game: Discord presence and IGDB metadata. */
@Composable
fun SettingsScreen(
    discordSettings: DiscordSettings,
    discordStatus: DiscordStatus,
    onUpdateDiscord: (DiscordSettings) -> Unit,
    igdbSettings: IgdbSettings,
    onUpdateIgdb: (IgdbSettings) -> Unit,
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
    IgdbSettingsCard(settings = igdbSettings, onUpdate = onUpdateIgdb)
    DiscordSettingsCard(
        settings = discordSettings,
        status = discordStatus,
        onUpdate = onUpdateDiscord,
    )
  }
}
