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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.delay
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.example.input.ControlOverride
import com.example.input.ControllerHub
import com.example.input.ControllerPreset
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
  val context = LocalContext.current

  // Layout editing: null = playing, otherwise the unsaved working copy of the active preset.
  val layout = settings.layout
  val preset = settings.presetFor(layout)
  var working by remember { mutableStateOf<Map<String, ControlOverride>?>(null) }
  var selectedId by remember { mutableStateOf<String?>(null) }
  var showSaveAs by remember { mutableStateOf(false) }
  var remapPad by remember { mutableStateOf<ControllerHub.PadDevice?>(null) }
  var showDelete by remember { mutableStateOf(false) }
  val editing = working != null
  var dockOnTop by remember { mutableStateOf(false) }

  // A pad that is switched off by the screen timeout is useless: keep the display on while the controller is showing.
  val view = androidx.compose.ui.platform.LocalView.current
  DisposableEffect(view) {
    view.keepScreenOn = true
    onDispose { view.keepScreenOn = false }
  }

  // Screen-saver: with the touch controller off nothing needs the display, so after a minute without a touch it goes
  // black at the lowest brightness (saves battery, avoids burn-in) until touched.
  val activity = context as? android.app.Activity
  var saverOn by remember { mutableStateOf(false) }
  var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
  LaunchedEffect(settings.touchEnabled, lastTouch, showSettings, editing, saverOn) {
    if (settings.touchEnabled) {
      saverOn = false
    } else if (!showSettings && !editing && !saverOn) {
      delay(SAVER_DELAY_MS)
      saverOn = true
    }
  }
  DisposableEffect(activity, saverOn) {
    val window = activity?.window
    if (window != null && saverOn) {
      window.attributes = window.attributes.also { it.screenBrightness = 0.01f }
      WindowCompat.getInsetsController(window, view).hide(WindowInsetsCompat.Type.systemBars())
    }
    onDispose {
      if (window != null && saverOn) {
        window.attributes = window.attributes.also { it.screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        WindowCompat.getInsetsController(window, view).show(WindowInsetsCompat.Type.systemBars())
      }
    }
  }

  DisposableEffect(consoleIp, settings.port) {
    hub.open(consoleIp)
    onDispose { hub.close() }
  }

  // A plain overlay, not a Dialog: a dialog window keeps its pre-rotation size, which squeezed the
  // pad into a narrow strip when the screen turned landscape.
  androidx.activity.compose.BackHandler(enabled = saverOn) { saverOn = false; lastTouch = System.currentTimeMillis() }
  androidx.activity.compose.BackHandler(enabled = editing) { working = null; selectedId = null }
  androidx.activity.compose.BackHandler(enabled = showSettings && !editing) { showSettings = false }
  androidx.activity.compose.BackHandler(enabled = !showSettings && !editing, onBack = onClose)
  run {
    Surface(
        modifier =
            Modifier.fillMaxSize().testTag("controller_screen").pointerInput(Unit) {
              // Note every touch for the screen-saver timer without consuming it.
              awaitPointerEventScope {
                while (true) {
                  awaitPointerEvent(PointerEventPass.Initial)
                  lastTouch = System.currentTimeMillis()
                }
              }
            },
        color = Color(0xFF0B0F10),
    ) {
      // Keep controls out from under the status bar, cutout and gesture bar.
      Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (settings.touchEnabled) OnScreenController(
            layout = layout,
            opacity = settings.opacity,
            scale = settings.scale,
            mirrored = settings.mirrored,
            haptics = settings.haptics,
            deadzone = settings.deadzone,
            onState = hub::setVirtual,
            overrides = working ?: preset.overrides,
            editing = editing,
            selectedId = selectedId,
            onSelect = { selectedId = it },
            onMove = { id, cx, cy ->
              working = working?.let { w ->
                val base = w[id] ?: com.example.ui.components.defaultOverrideFor(layout, id) ?: ControlOverride(cx, cy)
                w + (id to base.copy(cx = cx, cy = cy).clamped())
              }
            },
        )

        if (!settings.touchEnabled) {
          Column(
              Modifier.align(Alignment.Center).widthIn(max = 460.dp).padding(16.dp).verticalScroll(rememberScrollState()),
              verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text("On-screen controller is off", style = MaterialTheme.typography.titleMedium, color = Color.White)
            Text("Use your gamepads. Choose which console player each one is.", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f))
            Text(
                "To save battery and avoid burn-in, the screen goes black after 1 minute without a touch. Touch it to wake.",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.7f),
            )
            PadAssignments(hub, settings, devices) { remapPad = it }
          }
        }

        if (editing) {
          LayoutEditorBar(
              modifier = Modifier.align(if (dockOnTop) Alignment.TopCenter else Alignment.BottomCenter),
              onTop = dockOnTop,
              onToggleDock = { dockOnTop = !dockOnTop },
              layout = layout,
              preset = preset,
              working = working.orEmpty(),
              selectedId = selectedId,
              dirty = working != preset.overrides,
              onChange = { id, o -> working = working?.plus(id to o.clamped()) },
              onResetControl = { id -> working = working?.minus(id) },
              onSave = { hub.settingsStore.savePreset(layout, ControllerPreset(preset.name, working.orEmpty())); working = null; selectedId = null },
              onSaveAs = { showSaveAs = true },
              onDelete = { showDelete = true },
              onDone = { working = null; selectedId = null },
          )
        } else {
          Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).align(Alignment.TopCenter),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            IconButton(onClick = { showSettings = !showSettings }, modifier = Modifier.testTag("controller_settings")) {
              Icon(Icons.Filled.Settings, contentDescription = "Controller settings", tint = Color.White)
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
            IconButton(onClick = onClose, modifier = Modifier.testTag("controller_close")) {
              Icon(Icons.Filled.Close, contentDescription = "Close controller", tint = Color.White)
            }
          }
        }

        if (showSettings && !editing) {
          Surface(
              modifier = Modifier.align(Alignment.Center).widthIn(max = 420.dp).padding(16.dp),
              shape = MaterialTheme.shapes.large,
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
          ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Controller settings (Experimental)", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { showSettings = false }, modifier = Modifier.testTag("controller_settings_close")) {
                  Icon(Icons.Filled.Close, contentDescription = "Close settings")
                }
              }

              SectionTitle("On-screen controller")
              LabeledSwitch("Show on-screen controller", settings.touchEnabled) { v -> hub.settingsStore.update { it.copy(touchEnabled = v) } }
              Text("Controller style", style = MaterialTheme.typography.bodySmall)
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
              Text("Layout preset", style = MaterialTheme.typography.bodySmall)
              FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOf(ControllerPreset.Default) + settings.presets[layout].orEmpty()).forEach { option ->
                  FilterChip(
                      selected = option.name == preset.name,
                      onClick = { hub.settingsStore.setActivePreset(layout, option.name) },
                      label = { Text(option.name) },
                      modifier = Modifier.testTag("preset_${option.name}"),
                  )
                }
              }
              OutlinedButton(
                  onClick = { working = preset.overrides; selectedId = null; showSettings = false },
                  enabled = settings.touchEnabled,
                  modifier = Modifier.fillMaxWidth().testTag("edit_layout_button"),
              ) { Text("Edit layout") }
              LabeledSlider("Overall size", settings.scale, 0.7f..1.4f) { v -> hub.settingsStore.update { it.copy(scale = v) } }
              LabeledSlider("Opacity", settings.opacity, 0.2f..1f) { v -> hub.settingsStore.update { it.copy(opacity = v) } }
              LabeledSwitch("Left-handed layout", settings.mirrored) { v -> hub.settingsStore.update { it.copy(mirrored = v) } }
              LabeledSwitch("Haptic feedback", settings.haptics) { v -> hub.settingsStore.update { it.copy(haptics = v) } }
              LabeledSlider("Stick deadzone", settings.deadzone, 0.02f..0.4f) { v -> hub.settingsStore.update { it.copy(deadzone = v) } }

              SectionTitle("Players")
              Text("On-screen controller plays as player", style = MaterialTheme.typography.bodySmall)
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
              PadAssignments(hub, settings, devices) { remapPad = it }
              LabeledSwitch("Give each gamepad its own player", settings.separatePads) { v -> hub.settingsStore.update { it.copy(separatePads = v) } }
              Text(
                  "The on-screen controller plays as the chosen player. Menus in Aurora and the dashboard follow player 1.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
              )

              SectionTitle("Connection")
              LabeledSwitch(
                  "Keep Controller Link Active",
                  settings.keepActive,
                  subtext = "Keeps link active while off this screen",
              ) { v ->
                hub.settingsStore.update { it.copy(keepActive = v, keepHost = if (v) consoleIp else "") }
                hub.pin(if (v) consoleIp else null)
              }
              LabeledSwitch(
                  "Keep screen on while a gamepad is connected",
                  settings.keepScreenOn,
                  subtext = "Stops the screen timing out so input isn't lost. Uses more battery",
              ) { v -> hub.settingsStore.update { it.copy(keepScreenOn = v) } }
              OutsideAppBlock(hub)
              OutlinedTextField(
                  value = settings.port.toString(),
                  onValueChange = { t -> t.filter(Char::isDigit).toIntOrNull()?.let { p -> hub.settingsStore.update { s -> s.copy(port = p) } } },
                  label = { Text("Console plugin port (UDP)") },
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
      if (saverOn) {
        // Black over everything, bars included; the first touch only wakes the screen.
        Box(
            Modifier.fillMaxSize().background(Color.Black).testTag("controller_saver").pointerInput(Unit) {
              awaitPointerEventScope {
                while (true) {
                  val event = awaitPointerEvent()
                  event.changes.forEach { it.consume() }
                  if (event.changes.any { it.pressed }) {
                    saverOn = false
                    lastTouch = System.currentTimeMillis()
                  }
                }
              }
            }
        )
      }
    }
  }

  remapPad?.let { pad ->
    val live = devices.firstOrNull { it.descriptor == pad.descriptor }
    if (live == null) remapPad = null else RemapDialog(hub, settings, live, onDismiss = { remapPad = null })
  }

  if (showSaveAs) {
    var name by remember { mutableStateOf("") }
    val existing = settings.presets[layout].orEmpty().map { it.name }
    val problem = if (name.isEmpty()) null else ControllerPreset.nameProblem(name, existing)
    AlertDialog(
        onDismissRequest = { showSaveAs = false },
        title = { Text("Save as new preset") },
        text = {
          OutlinedTextField(
              value = name,
              onValueChange = { name = it.take(ControllerPreset.MAX_NAME) },
              label = { Text("Preset name") },
              singleLine = true,
              isError = problem != null,
              supportingText = { if (problem != null) Text(problem) },
              modifier = Modifier.testTag("preset_name_field"),
          )
        },
        confirmButton = {
          TextButton(
              enabled = name.isNotEmpty() && ControllerPreset.nameProblem(name, existing) == null,
              onClick = {
                hub.settingsStore.savePreset(layout, ControllerPreset(name.trim(), working.orEmpty()))
                showSaveAs = false; working = null; selectedId = null
              },
          ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = { showSaveAs = false }) { Text("Cancel") } },
    )
  }

  if (showDelete) {
    AlertDialog(
        onDismissRequest = { showDelete = false },
        title = { Text("Delete \"${preset.name}\"?") },
        text = { Text("This preset will be removed. The Default layout is not affected.") },
        confirmButton = {
          TextButton(onClick = {
            hub.settingsStore.deletePreset(layout, preset.name)
            showDelete = false; working = null; selectedId = null
          }) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = { showDelete = false }) { Text("Cancel") } },
    )
  }
}

/** With the touch controller off, the screen goes black after this long without a touch. */
private const val SAVER_DELAY_MS = 60_000L

@Composable
private fun SectionTitle(text: String) {
  Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
}

/** Toolbar shown while editing the layout: size/rotation for the selected control plus preset actions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LayoutEditorBar(
    modifier: Modifier,
    onTop: Boolean,
    onToggleDock: () -> Unit,
    layout: ControllerLayout,
    preset: ControllerPreset,
    working: Map<String, ControlOverride>,
    selectedId: String?,
    dirty: Boolean,
    onChange: (String, ControlOverride) -> Unit,
    onResetControl: (String) -> Unit,
    onSave: () -> Unit,
    onSaveAs: () -> Unit,
    onDelete: () -> Unit,
    onDone: () -> Unit,
) {
  val current: ControlOverride? =
      selectedId?.let { id -> working[id] ?: com.example.ui.components.defaultOverrideFor(layout, id) }
  Surface(
      modifier = modifier.fillMaxWidth().padding(8.dp).testTag("layout_editor"),
      shape = MaterialTheme.shapes.large,
      color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
  ) {
    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (selectedId == null) "Editing \"${preset.name}\": tap a control, then drag it" else "$selectedId  (drag to move)",
            Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
        if (selectedId != null) TextButton(onClick = { onResetControl(selectedId) }) { Text("Reset control") }
        TextButton(onClick = onToggleDock, modifier = Modifier.testTag("layout_dock_toggle")) { Text(if (onTop) "Move to Bottom" else "Move to Top") }
      }
      if (selectedId != null && current != null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Size ${"%.2f".format(current.scale)}", Modifier.widthIn(min = 72.dp), style = MaterialTheme.typography.bodySmall)
          Slider(
              value = current.scale,
              onValueChange = { onChange(selectedId, current.copy(scale = it)) },
              valueRange = ControlOverride.MIN_SCALE..ControlOverride.MAX_SCALE,
              modifier = Modifier.weight(1f),
          )
          Text("Rotation ${current.rotationDeg.toInt()}\u00B0", Modifier.widthIn(min = 92.dp), style = MaterialTheme.typography.bodySmall)
          Slider(
              value = current.rotationDeg,
              onValueChange = { onChange(selectedId, current.copy(rotationDeg = (Math.round(it / 15f) * 15f))) },
              valueRange = -180f..180f,
              modifier = Modifier.weight(1f),
          )
        }
      }
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onSave, enabled = !preset.isDefault && dirty, modifier = Modifier.testTag("preset_save")) { Text("Save") }
        OutlinedButton(onClick = onSaveAs, modifier = Modifier.testTag("preset_save_as")) { Text("Save as new\u2026") }
        if (!preset.isDefault) OutlinedButton(onClick = onDelete, modifier = Modifier.testTag("preset_delete")) { Text("Delete") }
        TextButton(onClick = onDone, modifier = Modifier.testTag("layout_edit_done")) { Text(if (dirty) "Discard" else "Done") }
      }
      if (preset.isDefault) {
        Text(
            "Default can't be changed. Use \"Save as new\u2026\" to keep your edits.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

/** Explains and links to the optional accessibility service that carries pad buttons into other apps. */
@Composable
private fun OutsideAppBlock(hub: ControllerHub) {
  val context = LocalContext.current
  val serviceStatus by hub.serviceStatus.collectAsStateWithLifecycle()
  val enabled = remember(context) { isControllerServiceEnabled(context) }
  var shownEnabled by remember { mutableStateOf(enabled) }
  androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
    shownEnabled = isControllerServiceEnabled(context)
    onPauseOrDispose {}
  }
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text("Use controller outside the app", style = MaterialTheme.typography.bodyMedium)
    Text(
        if (shownEnabled) "Accessibility service is on." else "Accessibility service is off.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (shownEnabled) {
      Text(
          "Link: " + (if (hub.isOpen) "active" else "off. Turn on Keep Controller Link Active for this to work"),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Text(serviceStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    OutlinedButton(
        onClick = {
          runCatching {
            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
          }
        },
        modifier = Modifier.fillMaxWidth().testTag("open_accessibility_settings"),
    ) { Text("Open accessibility settings") }
    Text(
        "Android only sends gamepad input to the app on screen. Turning on the Xenon Pulse controller service in Accessibility lets your gamepad's buttons, D-pad and bumpers reach the console while you are in another app. " +
            "Limits: the D-pad, sticks and triggers need Android 14 or newer; it only applies while the controller link is active, so your gamepad won't control the phone itself meanwhile; the on-screen controller can't be used in other apps; and input stops when the screen turns off.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

private fun isControllerServiceEnabled(context: android.content.Context): Boolean {
  val enabled =
      runCatching {
            android.provider.Settings.Secure.getString(context.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
          }
          .getOrNull()
          .orEmpty()
  val name = android.content.ComponentName(context, com.example.service.ControllerAccessibilityService::class.java).flattenToString()
  return enabled.split(':').any { it.equals(name, ignoreCase = true) }
}

/** One row per connected gamepad with Auto / 1-4 chips. A pad on Auto follows the "Auto" setting. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PadAssignments(
    hub: ControllerHub,
    settings: com.example.input.ControllerSettings,
    devices: List<ControllerHub.PadDevice>,
    onRemap: (ControllerHub.PadDevice) -> Unit,
) {
  if (devices.isEmpty()) {
    Text("No gamepads connected. Plug one in or pair one over Bluetooth.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    return
  }
  devices.forEach { d ->
    val chosen = settings.padSlots[d.descriptor]
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(d.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        TextButton(onClick = { onRemap(d) }, modifier = Modifier.testTag("remap_${d.id}")) {
          Text(if (settings.padMaps[d.descriptor].isNullOrEmpty() && settings.padAnalog[d.descriptor] == null) "Remap Controller" else "Remap Controller \u2022 custom")
        }
      }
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
private fun LabeledSwitch(label: String, checked: Boolean, subtext: String? = null, onChange: (Boolean) -> Unit) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
      Text(label, style = MaterialTheme.typography.bodyMedium)
      if (subtext != null) {
        Text(subtext, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
    Switch(checked = checked, onCheckedChange = onChange)
  }
}

/** Rebind a gamepad: buttons (pick an Xbox control, press the physical button), plus stick and trigger options. */
@Composable
private fun RemapDialog(
    hub: ControllerHub,
    settings: com.example.input.ControllerSettings,
    pad: ControllerHub.PadDevice,
    onDismiss: () -> Unit,
) {
  val map = settings.padMaps[pad.descriptor].orEmpty()
  val analog = settings.padAnalog[pad.descriptor] ?: com.example.input.PadAnalog()
  var listening by remember { mutableStateOf<com.example.input.XTarget?>(null) }
  var wrongKind by remember { mutableStateOf<String?>(null) }
  DisposableEffect(listening, pad.descriptor) {
    val target = listening
    wrongKind = null
    if (target != null) {
      hub.learnKey = { descriptor, keyCode ->
        if (descriptor == pad.descriptor) {
          if (com.example.input.PadRemap.sameGroup(keyCode, target)) {
            hub.remapPadKey(descriptor, keyCode, target)
            listening = null
          } else {
            // Buttons only trade with buttons and triggers with triggers.
            wrongKind =
                if (com.example.input.PadRemap.isTriggerKey(keyCode)) "That's a trigger. Press a button."
                else "That's a button. Press a trigger."
          }
        }
      }
    }
    onDispose { hub.learnKey = null }
  }
  val disabled = map.filterValues { it == com.example.input.XTarget.NONE }.keys
  val buttonTargets = com.example.input.XTarget.entries.filter { it != com.example.input.XTarget.NONE && !com.example.input.PadRemap.isTriggerTarget(it) }
  val triggerTargets = listOf(com.example.input.XTarget.LT, com.example.input.XTarget.RT)

  @Composable
  fun TargetRow(target: com.example.input.XTarget) {
    val key = com.example.input.PadRemap.physicalFor(map, target)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f)) {
        Text(target.label, style = MaterialTheme.typography.bodyMedium)
        Text(
            if (listening == target) (wrongKind ?: "Press a button on your gamepad\u2026") else key?.let { com.example.input.PadRemap.keyName(it) } ?: "Not assigned",
            style = MaterialTheme.typography.bodySmall,
            color = if (listening == target) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      TextButton(
          onClick = { listening = if (listening == target) null else target },
          modifier = Modifier.testTag("remap_set_${target.name}"),
      ) { Text(if (listening == target) "Cancel" else "Set") }
    }
  }

  AlertDialog(
      onDismissRequest = onDismiss,
      title = { Text("Remap Controller") },
      text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(pad.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
          Text(
              "Tap Set next to an Xbox control, then press the gamepad button that should trigger it. Buttons only trade with buttons, triggers with triggers and sticks with sticks.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          SectionTitle("Buttons")
          buttonTargets.forEach { TargetRow(it) }
          if (disabled.isNotEmpty()) {
            Text(
                "Disabled buttons: " + disabled.joinToString { com.example.input.PadRemap.keyName(it) },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          SectionTitle("Triggers (pads that report triggers as buttons)")
          triggerTargets.forEach { TargetRow(it) }
          SectionTitle("Sticks and triggers")
          fun update(t: (com.example.input.PadAnalog) -> com.example.input.PadAnalog) = hub.setPadAnalog(pad.descriptor, t(analog))
          LabeledSwitch("Swap left and right sticks", analog.swapSticks) { v -> update { it.copy(swapSticks = v) } }
          LabeledSwitch("Invert left stick vertical", analog.invertLeftY) { v -> update { it.copy(invertLeftY = v) } }
          LabeledSwitch("Invert left stick horizontal", analog.invertLeftX) { v -> update { it.copy(invertLeftX = v) } }
          LabeledSwitch("Invert right stick vertical", analog.invertRightY) { v -> update { it.copy(invertRightY = v) } }
          LabeledSwitch("Invert right stick horizontal", analog.invertRightX) { v -> update { it.copy(invertRightX = v) } }
          LabeledSwitch("Swap left and right triggers", analog.swapTriggers) { v -> update { it.copy(swapTriggers = v) } }
          LabeledSwitch(
              "Swap bumpers & triggers",
              analog.swapBumpersTriggers,
              subtext = "Bumpers act as triggers and triggers act as bumpers",
          ) { v -> update { it.copy(swapBumpersTriggers = v) } }
        }
      },
      confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
      dismissButton = {
        TextButton(
            onClick = { listening = null; hub.resetPadMap(pad.descriptor) },
            enabled = map.isNotEmpty() || !analog.isDefault,
            modifier = Modifier.testTag("remap_reset"),
        ) { Text("Reset to default") }
      },
  )
}
