package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.WifiFind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.AppPreferences
import com.example.data.local.ConsoleProfileEntity
import com.example.data.local.DiscordSettings
import com.example.data.discord.DiscordStatus
import com.example.ui.components.DiscordSettingsCard
import com.example.model.DiagnosticResult
import com.example.model.ProtocolMode
import com.example.ui.components.ConsoleEditorDialog

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConsolesScreen(
    consoles: List<ConsoleProfileEntity>,
    preferences: AppPreferences,
    diagnosticResult: DiagnosticResult?,
    isDiagnosing: Boolean,
    onSelectConsole: (Long) -> Unit,
    onSaveConsole: (
        id: Long,
        name: String,
        ip: String,
        xbdmPort: Int,
        auroraPort: Int,
        user: String,
        pass: String,
        mode: ProtocolMode,
    ) -> Unit,
    onDeleteConsole: (Long) -> Unit,
    onRunDiagnostics: (ConsoleProfileEntity) -> Unit,
    onClearDiagnostics: () -> Unit,
    onOpenLanScan: () -> Unit,
    onSetPollingInterval: (Int) -> Unit,
    onSetAutoEnrich: (Boolean) -> Unit,
    onOpenSetupGuide: () -> Unit,
    discordSettings: DiscordSettings,
    discordStatus: DiscordStatus,
    onUpdateDiscord: (DiscordSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
  var editingConsole by remember { mutableStateOf<ConsoleProfileEntity?>(null) }
  var showAddDialog by remember { mutableStateOf(false) }

  BoxWithConstraints(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
        modifier = Modifier.widthIn(max = 960.dp).fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        DiscordSettingsCard(
            settings = discordSettings,
            status = discordStatus,
            onUpdate = onUpdateDiscord,
        )
      }


      item {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Button(
              onClick = onOpenLanScan,
              modifier = Modifier.weight(1f).height(48.dp).testTag("consoles_scan_lan_button"),
          ) {
            Icon(Icons.Outlined.WifiFind, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Scan LAN")
          }
          OutlinedButton(
              onClick = { showAddDialog = true },
              modifier = Modifier.weight(1f).height(48.dp).testTag("consoles_add_button"),
          ) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Add Console")
          }
        }
      }

      if (consoles.isEmpty()) {
        item {
          Card(
              colors =
                  CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text("No saved Xbox 360 consoles yet", style = MaterialTheme.typography.titleMedium)
              Text(
                  text =
                      "Run Scan LAN or tap Add Console to save your RGH/JTAG Xbox 360 IP, XBDM port (730), and Aurora Nova port (9999).",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      } else {
        items(consoles, key = { it.id }) { console ->
          val isActive =
              preferences.activeConsoleId == console.id ||
                  (preferences.activeConsoleId == null && consoles.firstOrNull()?.id == console.id)
          ConsoleProfileCard(
              console = console,
              isActive = isActive,
              isDiagnosing = isDiagnosing,
              onSelect = { onSelectConsole(console.id) },
              onEdit = { editingConsole = console },
              onDelete = { onDeleteConsole(console.id) },
              onDiagnose = { onRunDiagnostics(console) },
          )
        }
      }

      item {
        Card(
            colors =
                CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
          Column(
              modifier = Modifier.fillMaxWidth().padding(16.dp),
              verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Text("Polling & Offline Enrichment", style = MaterialTheme.typography.titleMedium)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                  text = "Live Poll Interval",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(2, 4, 8, 15, 30).forEach { sec ->
                  FilterChip(
                      selected = preferences.pollingIntervalSeconds == sec,
                      onClick = { onSetPollingInterval(sec) },
                      label = { Text("${sec}s") },
                      modifier = Modifier.testTag("poll_interval_${sec}s"),
                  )
                }
              }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Auto-cache active games when online", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = "Automatically saves synopsis & box art for offline LAN use",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Switch(
                  checked = preferences.autoEnrichWhenOnline,
                  onCheckedChange = onSetAutoEnrich,
                  modifier = Modifier.testTag("auto_enrich_switch"),
              )
            }

            OutlinedButton(
                onClick = onOpenSetupGuide,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_setup_guide_button"),
            ) {
              Icon(Icons.AutoMirrored.Outlined.HelpOutline, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text("View Console Setup & Requirements")
            }
          }
        }
      }
    }
  }

  if (showAddDialog) {
    ConsoleEditorDialog(
        onSave = { name, ip, xPort, aPort, user, pass, mode ->
          onSaveConsole(0, name, ip, xPort, aPort, user, pass, mode)
          showAddDialog = false
        },
        onDismiss = { showAddDialog = false },
    )
  }

  editingConsole?.let { target ->
    ConsoleEditorDialog(
        initial = target,
        onSave = { name, ip, xPort, aPort, user, pass, mode ->
          onSaveConsole(target.id, name, ip, xPort, aPort, user, pass, mode)
          editingConsole = null
        },
        onDismiss = { editingConsole = null },
    )
  }

  if (diagnosticResult != null) {
    AlertDialog(
        onDismissRequest = onClearDiagnostics,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Port Diagnostics", style = MaterialTheme.typography.titleLarge) },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DiagnosticLine(
                title = "Aurora Nova HTTP",
                ok = diagnosticResult.auroraReachable,
                detail = diagnosticResult.auroraDetail,
            )
            DiagnosticLine(
                title = "XBDM Plugin (TCP)",
                ok = diagnosticResult.xbdmReachable,
                detail = diagnosticResult.xbdmDetail,
            )
          }
        },
        confirmButton = {
          TextButton(onClick = onClearDiagnostics) { Text("Done") }
        },
    )
  }
}

@Composable
private fun ConsoleProfileCard(
    console: ConsoleProfileEntity,
    isActive: Boolean,
    isDiagnosing: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onDiagnose: () -> Unit,
) {
  Card(
      colors =
          CardDefaults.cardColors(
              containerColor =
                  if (isActive) MaterialTheme.colorScheme.surfaceContainerHigh
                  else MaterialTheme.colorScheme.surfaceContainer
          ),
      border =
          BorderStroke(
              1.dp,
              if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
              else MaterialTheme.colorScheme.outlineVariant,
          ),
  ) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            if (isActive) {
              Icon(
                  imageVector = Icons.Outlined.CheckCircle,
                  contentDescription = "Active console",
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(18.dp),
              )
            }
            Text(text = console.name, style = MaterialTheme.typography.titleMedium)
          }
          Text(
              text =
                  "${console.ipAddress} • ${console.resolvedProtocolMode().label} (XBDM :${console.xbdmPort} / Aurora :${console.auroraPort})",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Row {
          IconButton(onClick = onEdit, modifier = Modifier.testTag("edit_console_${console.id}")) {
            Icon(Icons.Outlined.Edit, contentDescription = "Edit console")
          }
          IconButton(onClick = onDelete, modifier = Modifier.testTag("delete_console_${console.id}")) {
            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete console")
          }
        }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!isActive) {
          Button(
              onClick = onSelect,
              modifier = Modifier.weight(1f).height(44.dp).testTag("activate_console_${console.id}"),
          ) {
            Text("Set Active")
          }
        }
        OutlinedButton(
            onClick = onDiagnose,
            enabled = !isDiagnosing,
            modifier = Modifier.weight(1f).height(44.dp).testTag("diagnose_console_${console.id}"),
        ) {
          if (isDiagnosing) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          } else {
            Icon(Icons.Outlined.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
          }
          Spacer(modifier = Modifier.width(6.dp))
          Text("Test Ports")
        }
      }
    }
  }
}

@Composable
private fun DiagnosticLine(title: String, ok: Boolean, detail: String) {
  Surface(
      color =
          if (ok) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
          else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
      shape = RoundedCornerShape(10.dp),
  ) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Text(
          text = "$title: ${if (ok) "Reachable" else "Unreachable"}",
          style = MaterialTheme.typography.titleSmall,
          color =
              if (ok) MaterialTheme.colorScheme.primary
              else MaterialTheme.colorScheme.onErrorContainer,
      )
      Text(
          text = detail,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurface,
      )
    }
  }
}
