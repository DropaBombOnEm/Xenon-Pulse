package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.input.ControllerHub
import com.example.input.ControllerLayout
import com.example.input.RemoteLink
import com.example.ui.components.OnScreenController
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Full-screen remote controller. Opening it starts streaming to [consoleIp]; closing it releases
 * every input. Physical controllers plugged into the phone work while this screen is open.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ControllerScreen(
    hub: ControllerHub,
    consoleName: String,
    consoleIp: String,
    onClose: () -> Unit,
) {
  val settings by hub.settingsStore.settings.collectAsStateWithLifecycle()
  val link by hub.link.collectAsStateWithLifecycle()
  val pads by hub.padCount.collectAsStateWithLifecycle()
  val devices by hub.devices.collectAsStateWithLifecycle()
  var showSettings by remember { mutableStateOf(false) }

  // A pad that is switched off by the screen timeout is useless: keep the display on while the controller is showing.
  val view = androidx.compose.ui.platform.LocalView.current
  DisposableEffect(view) {
    view.keepScreenOn = true
    onDispose { view.keepScreenOn = false }
  }

  DisposableEffect(consoleIp, settings.port) {
    hub.open(consoleIp)
    onDispose { hub.close() }
  }

  // A plain overlay, not a Dialog: a dialog window keeps its pre-rotation size, which squeezed the
  // pad into a narrow strip when the screen turned landscape.
  androidx.activity.compose.BackHandler(onBack = onClose)
  run {
    Surface(modifier = Modifier.fillMaxSize().testTag("controller_screen"), color = Color(0xFF0B0F10)) {
      // Keep controls out from under the status bar, cutout and gesture bar.
      Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (settings.touchEnabled) OnScreenController(
            layout = settings.layout,
            opacity = settings.opacity,
            scale = settings.scale,
            mirrored = settings.mirrored,
            haptics = settings.haptics,
            deadzone = settings.deadzone,
            onState = hub::setVirtual,
        )

        if (!settings.touchEnabled) {
          Column(
              Modifier.align(Alignment.Center).widthIn(max = 460.dp).padding(16.dp).verticalScroll(rememberScrollState()),
              verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text("Touch controls are off", style = MaterialTheme.typography.titleMedium, color = Color.White)
            Text("Use your gamepads. Choose which console player each one is.", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f))
            PadAssignments(hub, settings, devices)
          }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).align(Alignment.TopCenter),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          IconButton(onClick = onClose, modifier = Modifier.testTag("controller_close")) {
            Icon(Icons.Filled.Close, contentDescription = "Close controller", tint = Color.White)
          }
          Box(Modifier.weight(1f))
          AssistChip(
              onClick = {},
              label = {
                Text(
                    maxLines = 1,
                    text =
                    when (link) {
                      RemoteLink.CONNECTED -> "$consoleName: plugin connected"
                      RemoteLink.WAITING -> "$consoleName: plugin not detected"
                      RemoteLink.IDLE -> "Idle"
                    }
                )
              },
          )
          if (pads > 0) AssistChip(onClick = {}, label = { Text("$pads gamepad${if (pads > 1) "s" else ""}") })
          Box(Modifier.weight(1f))
          IconButton(onClick = { showSettings = !showSettings }, modifier = Modifier.testTag("controller_settings")) {
            Icon(Icons.Filled.Settings, contentDescription = "Controller settings", tint = Color.White)
          }
        }

        if (showSettings) {
          Surface(
              modifier = Modifier.align(Alignment.Center).widthIn(max = 420.dp).padding(16.dp),
              shape = MaterialTheme.shapes.large,
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
          ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text("Controller", style = MaterialTheme.typography.titleMedium)
              FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ControllerLayout.entries.forEach { option ->
                  FilterChip(
                      selected = settings.layout == option,
                      onClick = { hub.settingsStore.update { it.copy(layout = option) } },
                      label = { Text(option.label) },
                      modifier = Modifier.testTag("layout_${option.name}"),
                  )
                }
              }
              LabeledSwitch("Touch controller", settings.touchEnabled) { v -> hub.settingsStore.update { it.copy(touchEnabled = v) } }
              Text("Touch controller plays as", style = MaterialTheme.typography.bodySmall)
              FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (0..3).forEach { n ->
                  FilterChip(
                      selected = settings.player == n,
                      onClick = { hub.settingsStore.update { it.copy(player = n) } },
                      label = { Text("${n + 1}") },
                      modifier = Modifier.testTag("player_$n"),
                  )
                }
              }
              Text("Gamepads", style = MaterialTheme.typography.bodySmall)
              PadAssignments(hub, settings, devices)
              LabeledSwitch("Auto: each gamepad is its own player", settings.separatePads) { v -> hub.settingsStore.update { it.copy(separatePads = v) } }
              Text(
                  "Touch controls play as the chosen player. Menus in Aurora and the dashboard follow player 1.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              LabeledSlider("Opacity", settings.opacity, 0.2f..1f) { v -> hub.settingsStore.update { it.copy(opacity = v) } }
              LabeledSlider("Size", settings.scale, 0.7f..1.4f) { v -> hub.settingsStore.update { it.copy(scale = v) } }
              LabeledSlider("Stick deadzone", settings.deadzone, 0.02f..0.4f) { v -> hub.settingsStore.update { it.copy(deadzone = v) } }
              LabeledSwitch("Left-handed (mirror)", settings.mirrored) { v -> hub.settingsStore.update { it.copy(mirrored = v) } }
              LabeledSwitch("Haptic feedback", settings.haptics) { v -> hub.settingsStore.update { it.copy(haptics = v) } }
              LabeledSwitch("Use gamepads on every screen (keeps the link running)", settings.keepActive) { v ->
                hub.settingsStore.update { it.copy(keepActive = v, keepHost = if (v) consoleIp else "") }
                hub.pin(if (v) consoleIp else null)
              }
              OutlinedTextField(
                  value = settings.port.toString(),
                  onValueChange = { t -> t.filter(Char::isDigit).toIntOrNull()?.let { p -> hub.settingsStore.update { s -> s.copy(port = p) } } },
                  label = { Text("Plugin UDP port") },
                  singleLine = true,
                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                  modifier = Modifier.fillMaxWidth(),
              )
              Text(
                  "Needs the Xenon Pulse input plugin running on the console (see docs/remote-control.md).",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    }
  }
}

/** One row per connected gamepad with Auto / 1-4 chips. A pad on Auto follows the "Auto" setting. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PadAssignments(hub: ControllerHub, settings: com.example.input.ControllerSettings, devices: List<ControllerHub.PadDevice>) {
  if (devices.isEmpty()) {
    Text("No gamepads connected. Plug one in or pair one over Bluetooth.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    return
  }
  devices.forEach { d ->
    val chosen = settings.padSlots[d.descriptor]
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Text(d.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = chosen == null, onClick = { hub.setPadPlayer(d.descriptor, null) }, label = { Text("Auto") })
        (0..3).forEach { n ->
          FilterChip(selected = chosen == n, onClick = { hub.setPadPlayer(d.descriptor, n) }, label = { Text("${n + 1}") }, modifier = Modifier.testTag("pad_${d.id}_$n"))
        }
      }
    }
  }
}

@Composable private fun Spacer8() = Box(Modifier.padding(4.dp))

@Composable
private fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
  Column {
    Text("$label: ${"%.2f".format(value)}", style = MaterialTheme.typography.bodySmall)
    Slider(value = value, onValueChange = onChange, valueRange = range)
  }
}

@Composable
private fun LabeledSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    Switch(checked = checked, onCheckedChange = onChange)
  }
}
