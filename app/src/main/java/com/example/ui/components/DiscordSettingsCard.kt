package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.discord.DiscordClients
import com.example.data.discord.DiscordStatus
import com.example.data.local.DiscordImageMode
import com.example.data.local.DiscordSettings
import kotlinx.coroutines.delay

/**
 * Discord Rich Presence settings. Both button slots default to off.
 *
 * Text fields keep a local draft and persist after a short pause. Binding them straight to the
 * DataStore flow made every keystroke round-trip: the echoed value landed mid-edit and stole
 * characters and the cursor.
 */
@Composable
fun DiscordSettingsCard(
    settings: DiscordSettings,
    status: DiscordStatus,
    onUpdate: (DiscordSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
  var showAdvanced by rememberSaveable { mutableStateOf(false) }

  Card(
      modifier = modifier.fillMaxWidth().testTag("discord_settings_card"),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
  ) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
          Text("Discord Rich Presence", style = MaterialTheme.typography.titleMedium)
          Text(
              statusLabel(status),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
            checked = settings.enabled,
            onCheckedChange = { onUpdate(settings.copy(enabled = it)) },
            modifier = Modifier.testTag("discord_enable_switch"),
        )
      }

      Text(
          "Shows what you're playing on your Discord profile. Needs the Discord app on this phone. Xenon Pulse ships with its own Application ID; turn off Use Default to use yours.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      ToggleRow("Use Default", settings.useDefaultApplicationId) {
        onUpdate(settings.copy(useDefaultApplicationId = it))
      }
      SettingsField(
          value = settings.applicationId,
          label = "Discord Application ID",
          enabled = !settings.useDefaultApplicationId,
          supportingText =
              if (settings.useDefaultApplicationId) "Using default, untoggle to use your own" else null,
          digitsOnly = true,
          maxLength = 20,
          keyboardType = KeyboardType.Number,
          modifier = Modifier.fillMaxWidth().testTag("discord_app_id_field"),
          onCommit = { onUpdate(settings.copy(applicationId = it)) },
      )

      SettingsField(
          value = settings.nameTemplate,
          label = "Name (header)",
          supportingText = "{game} {platform} {gamertag} {gamerscore}",
          modifier = Modifier.fillMaxWidth(),
          onCommit = { onUpdate(settings.copy(nameTemplate = it)) },
      )
      SettingsField(
          value = settings.detailsTemplate,
          label = "Details line",
          supportingText = "{game} {platform} {gamertag} {gamerscore}",
          modifier = Modifier.fillMaxWidth(),
          onCommit = { onUpdate(settings.copy(detailsTemplate = it)) },
      )

      SettingsField(
          value = settings.stateTemplate,
          label = "State line",
          supportingText = "{game} {platform} {gamertag} {gamerscore}",
          modifier = Modifier.fillMaxWidth(),
          onCommit = { onUpdate(settings.copy(stateTemplate = it)) },
      )
      Text(
          "{gamertag} and {gamerscore} need an Aurora connection and show Player 1's account.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Text("Images", style = MaterialTheme.typography.titleSmall)
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        DiscordImageMode.entries.forEach { mode ->
          FilterChip(
              selected = settings.imageMode == mode,
              onClick = { onUpdate(settings.copy(imageMode = mode)) },
              label = { Text(mode.label) },
              modifier = Modifier.testTag("discord_image_${mode.name}"),
          )
        }
      }
      Text(
          settings.imageMode.hint,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      if (settings.imageMode == DiscordImageMode.CUSTOM) {
        SettingsField(
            value = settings.customImageUrl,
            label = "Image link (https)",
            maxLength = 300,
            keyboardType = KeyboardType.Uri,
            modifier = Modifier.fillMaxWidth(),
            onCommit = { onUpdate(settings.copy(customImageUrl = it)) },
        )
      }
      ToggleRow("Show elapsed timer", settings.showTimer) {
        onUpdate(settings.copy(showTimer = it))
      }
      if (settings.showTimer) {
        ToggleRow("Reset timer when game or app changes", settings.resetTimerOnChange) {
          onUpdate(settings.copy(resetTimerOnChange = it))
        }
      }
      Text("Discord client", style = MaterialTheme.typography.titleSmall)
      val context = LocalContext.current
      val detected = remember { DiscordClients.detect(context) }
      val effectiveTarget = DiscordClients.targetFor(settings.clientPackage, detected)
      Text(
          "Connecting to: $effectiveTarget",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(
            selected = settings.clientPackage.isBlank(),
            onClick = { onUpdate(settings.copy(clientPackage = "")) },
            label = { Text("Auto (first installed)") },
        )
        detected.forEach { client ->
          FilterChip(
              selected = settings.clientPackage == client.packageName,
              onClick = { onUpdate(settings.copy(clientPackage = client.packageName)) },
              label = { Text("${client.label} · ${client.packageName}") },
          )
        }
      }
      SettingsField(
          value = settings.clientPackage,
          label = "Custom client package",
          modifier = Modifier.fillMaxWidth(),
          onCommit = { onUpdate(settings.copy(clientPackage = it)) },
      )

      Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("Advanced", style = MaterialTheme.typography.titleSmall)
        TextButton(onClick = { showAdvanced = !showAdvanced }) {
          Text(if (showAdvanced) "Hide" else "Show")
        }
      }
      if (showAdvanced) {
        Text("Buttons", style = MaterialTheme.typography.titleSmall)
        ToggleRow("Game Info button", settings.button1Enabled) {
          onUpdate(settings.copy(button1Enabled = it))
        }
        ToggleRow("GitHub button", settings.button2Enabled) {
          onUpdate(settings.copy(button2Enabled = it))
        }
      }
    }

  }
}
private fun statusLabel(status: DiscordStatus): String =
    when (status) {
      DiscordStatus.Unavailable -> "Unavailable on this device"
      DiscordStatus.Off -> "Off"
      DiscordStatus.Ready -> "Ready — waiting for a running game"
      DiscordStatus.Sharing -> "Sharing with Discord"
      is DiscordStatus.Error -> status.message
    }

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
  Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
    Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    Switch(checked = checked, onCheckedChange = onChange)
  }
}

/**
 * Text field with a local draft.
 *
 * Binding straight to the settings flow meant every keystroke round-tripped through DataStore: the
 * echo arrived mid-edit and stole characters or moved the cursor. Here typing only touches local
 * state, the persisted value is adopted only while the field is unfocused, and the commit happens
 * once the user pauses.
 */
@Composable
private fun SettingsField(
    value: String,
    label: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    digitsOnly: Boolean = false,
    maxLength: Int = 200,
    keyboardType: KeyboardType = KeyboardType.Text,
    onCommit: (String) -> Unit,
) {
  var draft by rememberSaveable { mutableStateOf(value) }
  var focused by remember { mutableStateOf(false) }

  LaunchedEffect(value) {
    if (!focused && draft != value) draft = value
  }

  LaunchedEffect(draft) {
    if (draft != value) {
      delay(400)
      onCommit(draft)
    }
  }

  OutlinedTextField(
      value = draft,
      enabled = enabled,
      onValueChange = { raw ->
        val cleaned = if (digitsOnly) raw.filter(Char::isDigit) else raw
        draft = cleaned.take(maxLength)
      },
      label = { Text(label) },
      supportingText = supportingText?.let { text -> { Text(text) } },
      singleLine = true,
      keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
      modifier = modifier.onFocusChanged { focused = it.isFocused },
  )
}