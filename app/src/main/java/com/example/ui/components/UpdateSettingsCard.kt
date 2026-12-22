package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.local.AppPreferences
import com.example.ui.viewmodel.UpdateUiState
import java.text.DateFormat
import java.util.Date

private val INTERVALS = listOf(6 to "6 hours", 12 to "12 hours", 24 to "Daily", 72 to "3 days", 168 to "Weekly")

/** Settings card: current version, a manual check, and the automatic-check switch and interval. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UpdateSettingsCard(
    state: UpdateUiState,
    preferences: AppPreferences,
    onCheckNow: () -> Unit,
    onShowUpdate: () -> Unit,
    onEnabled: (Boolean) -> Unit,
    onInterval: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
  Card(
      modifier = modifier.fillMaxWidth().testTag("update_settings_card"),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
  ) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text("App updates", style = MaterialTheme.typography.titleMedium)
      Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(
            onClick = onCheckNow,
            enabled = state !is UpdateUiState.Checking && state !is UpdateUiState.Downloading,
            modifier = Modifier.testTag("update_check_now"),
        ) {
          Text("Check for updates")
        }
        Text(statusText(state), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      if (state is UpdateUiState.Available || state is UpdateUiState.ReadyToInstall) {
        TextButton(onClick = onShowUpdate) { Text("View update") }
      }
      Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text("Check automatically", style = MaterialTheme.typography.bodyMedium)
          Text(
              "Looks for a new release when the app is opened",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(checked = preferences.updateCheckEnabled, onCheckedChange = onEnabled, modifier = Modifier.testTag("update_auto_switch"))
      }
      if (preferences.updateCheckEnabled) {
        Text("How often", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          INTERVALS.forEach { (hours, label) ->
            FilterChip(
                selected = preferences.updateIntervalHours == hours,
                onClick = { onInterval(hours) },
                label = { Text(label) },
                modifier = Modifier.testTag("update_interval_$hours"),
            )
          }
        }
      }
    }
  }
}

private fun statusText(state: UpdateUiState): String =
    when (state) {
      UpdateUiState.Idle -> ""
      UpdateUiState.Checking -> "Checking\u2026"
      is UpdateUiState.UpToDate -> "You're up to date (checked ${time(state.checkedAtMs)})"
      is UpdateUiState.NoReleases -> "No releases published yet (checked ${time(state.checkedAtMs)})"
      is UpdateUiState.Available -> "Version ${state.info.version} is available"
      is UpdateUiState.Downloading -> "Downloading ${state.info.version}\u2026"
      is UpdateUiState.ReadyToInstall -> "Version ${state.info.version} is ready to install"
      is UpdateUiState.Error -> "Couldn't check: ${state.message}"
    }

private fun time(ms: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))

/** Shown when a newer release is found: notes, download progress, then install. */
@Composable
fun UpdateDialog(
    state: UpdateUiState,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onOpenPage: (String) -> Unit,
    onLater: () -> Unit,
    onSkip: () -> Unit,
) {
  val info =
      when (state) {
        is UpdateUiState.Available -> state.info
        is UpdateUiState.Downloading -> state.info
        is UpdateUiState.ReadyToInstall -> state.info
        else -> return
      }
  AlertDialog(
      onDismissRequest = onLater,
      title = { Text("Update available: ${info.version}") },
      text = {
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("You have ${BuildConfig.VERSION_NAME}.", style = MaterialTheme.typography.bodySmall)
          if (info.notes.isNotBlank()) Text(info.notes, style = MaterialTheme.typography.bodyMedium)
          if (info.apkUrl == null) {
            Text("This release has no download for your phone's CPU. Open the release page to get it.", style = MaterialTheme.typography.bodySmall)
          }
          if (state is UpdateUiState.Downloading) {
            LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
            Text("${(state.progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
          }
          if (state is UpdateUiState.ReadyToInstall) {
            Text("Downloaded. Android will ask you to confirm the install.", style = MaterialTheme.typography.bodySmall)
          }
        }
      },
      confirmButton = {
        when {
          state is UpdateUiState.Available && info.apkUrl != null ->
              TextButton(onClick = onDownload, modifier = Modifier.testTag("update_download")) { Text("Download and install") }
          state is UpdateUiState.Available -> TextButton(onClick = { onOpenPage(info.pageUrl) }) { Text("Open release page") }
          state is UpdateUiState.ReadyToInstall ->
              TextButton(onClick = onInstall, modifier = Modifier.testTag("update_install")) { Text("Install") }
          else -> Unit
        }
      },
      dismissButton = {
        Row {
          if (state !is UpdateUiState.Downloading) TextButton(onClick = onSkip) { Text("Skip this version") }
          TextButton(onClick = onLater) { Text("Later") }
        }
      },
  )
}
