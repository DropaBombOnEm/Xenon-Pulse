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
import com.example.data.local.DiscordCardText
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
          "Talks to the Discord app on this device. Register your own Discord application with the Social SDK enabled, then paste its Application ID. Nothing is published while this is off or the ID is blank.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      SettingsField(
          value = settings.applicationId,
          label = "Discord Application ID",
          digitsOnly = true,
          maxLength = 20,
          keyboardType = KeyboardType.Number,
          modifier = Modifier.fillMaxWidth().testTag("discord_app_id_field"),
          onCommit = { onUpdate(settings.copy(applicationId = it)) },
      )

      SettingsField(
          value = settings.detailsTemplate,
          label = "Details line",
          supportingText = "{game} {titleId} {platform} {ip} {protocol}",
          modifier = Modifier.fillMaxWidth(),
          onCommit = { onUpdate(settings.copy(detailsTemplate = it)) },
      )

      SettingsField(
          value = settings.stateTemplate,
          label = "State line",
          supportingText = "{game} {titleId} {platform} {ip} {protocol}",
          modifier = Modifier.fillMaxWidth(),
          onCommit = { onUpdate(settings.copy(stateTemplate = it)) },
      )

      ToggleRow("Send boxart as the large image", settings.showBoxart) {
        onUpdate(settings.copy(showBoxart = it))
      }
      SettingsField(
          value = settings.customImageUrl,
          label = "Custom image URL (https, optional)",
          maxLength = 300,
          keyboardType = KeyboardType.Uri,
          modifier = Modifier.fillMaxWidth(),
          onCommit = { onUpdate(settings.copy(customImageUrl = it)) },
      )
      ToggleRow("Use x360db cover (https) when boxart is http", settings.useX360DbArtwork) {
        onUpdate(settings.copy(useX360DbArtwork = it))
      }
      Text(
          "Image source: " +
              (settings.customImageUrl.trim().takeIf { it.startsWith("https://") }
                  ?: if (!settings.showBoxart) "none"
                  else if (settings.useX360DbArtwork) "x360db + libretro boxart (https, verified)"
                  else "boxart, https only (verified)"),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      ToggleRow("Show elapsed timer", settings.showTimer) {
        onUpdate(settings.copy(showTimer = it))
      }

      Text("Buttons (off by default)", style = MaterialTheme.typography.titleSmall)
      ButtonSlot(
          index = 1,
          enabled = settings.button1Enabled,
          label = settings.button1Label,
          url = settings.button1Url,
          onEnabledChange = { onUpdate(settings.copy(button1Enabled = it)) },
          onLabelChange = { onUpdate(settings.copy(button1Label = it)) },
          onUrlChange = { onUpdate(settings.copy(button1Url = it)) },
      )
      ButtonSlot(
          index = 2,
          enabled = settings.button2Enabled,
          label = settings.button2Label,
          url = settings.button2Url,
          onEnabledChange = { onUpdate(settings.copy(button2Enabled = it)) },
          onLabelChange = { onUpdate(settings.copy(button2Label = it)) },
          onUrlChange = { onUpdate(settings.copy(button2Url = it)) },
      )
    }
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

@Composable
private fun ButtonSlot(
    index: Int,
    enabled: Boolean,
    label: String,
    url: String,
    onEnabledChange: (Boolean) -> Unit,
    onLabelChange: (String) -> Unit,
    onUrlChange: (String) -> Unit,
) {
  Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
      Text("Button $index", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
      Switch(checked = enabled, onCheckedChange = onEnabledChange)
    }
    if (enabled) {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsField(
            value = label,
            label = "Label",
            maxLength = 32,
            modifier = Modifier.width(130.dp),
            onCommit = onLabelChange,
        )
        SettingsField(
            value = url,
            label = "https://…",
            maxLength = 256,
            keyboardType = KeyboardType.Uri,
            modifier = Modifier.weight(1f),
            onCommit = onUrlChange,
        )
      }
    }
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