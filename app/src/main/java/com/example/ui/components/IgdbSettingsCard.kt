package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.IgdbSettings
import kotlinx.coroutines.delay

/**
 * IGDB (Twitch) credentials for the OG metadata lookup.
 *
 * Fields keep a local draft and persist after a pause: binding straight to the DataStore flow made
 * every keystroke round-trip and steal characters. Secrets are stored only on this device.
 */
@Composable
fun IgdbSettingsCard(
    settings: IgdbSettings,
    onUpdate: (IgdbSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
  var clientId by rememberSaveable { mutableStateOf(settings.clientId) }
  var clientSecret by rememberSaveable { mutableStateOf(settings.clientSecret) }
  var focusedField by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(settings.clientId) {
    if (focusedField != "id") clientId = settings.clientId
  }
  LaunchedEffect(settings.clientSecret) {
    if (focusedField != "secret") clientSecret = settings.clientSecret
  }
  LaunchedEffect(clientId, clientSecret) {
    if (clientId == settings.clientId && clientSecret == settings.clientSecret) {
      return@LaunchedEffect
    }
    delay(600)
    onUpdate(IgdbSettings(clientId = clientId.trim(), clientSecret = clientSecret.trim()))
  }

  Card(
      modifier = modifier.fillMaxWidth().testTag("igdb_settings_card"),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
  ) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text("OG Xbox metadata", style = MaterialTheme.typography.titleSmall)
      Text(
          "Developer, publisher, release date, genre and synopsis for Original Xbox titles come " +
              "from IGDB. Create a free app at dev.twitch.tv/console/apps and paste its values here. " +
              "They are stored on this device only.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      OutlinedTextField(
          value = clientId,
          onValueChange = { clientId = it.take(64) },
          label = { Text("IGDB Client ID") },
          singleLine = true,
          modifier =
              Modifier.fillMaxWidth()
                  .testTag("igdb_client_id")
                  .onFocusChanged { focusedField = if (it.isFocused) "id" else null },
      )
      OutlinedTextField(
          value = clientSecret,
          onValueChange = { clientSecret = it.take(96) },
          label = { Text("IGDB Client Secret") },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
          modifier =
              Modifier.fillMaxWidth()
                  .testTag("igdb_client_secret")
                  .onFocusChanged { focusedField = if (it.isFocused) "secret" else null },
      )
      Text(
          if (settings.isConfigured) {
            "Configured — OG cards will fill in after the next poll."
          } else {
            "Not configured — OG cards keep showing the generic XeFu description."
          },
          style = MaterialTheme.typography.labelSmall,
          color =
              if (settings.isConfigured) MaterialTheme.colorScheme.primary
              else MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}
