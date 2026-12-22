package com.example.input

import android.content.Context
import android.view.KeyEvent
import android.view.MotionEvent
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** User-tunable controller options, kept in private app storage . */
data class ControllerSettings(
    val layout: ControllerLayout = ControllerLayout.XBOX_360,
    val opacity: Float = 0.75f,
    val scale: Float = 1f,
    val mirrored: Boolean = false,
    val haptics: Boolean = true,
    val deadzone: Float = 0.12f,
    val port: Int = 7301,
    /** Which console player (0..3) the touch controller is. */
    val player: Int = 0,
    /** Off: every gamepad joins [player]. On: each gamepad is its own player, from player 1 up. */
    val separatePads: Boolean = false,
    /** Off hides the touch controller; gamepads alone then play. */
    val touchEnabled: Boolean = true,
    /** Gamepad descriptor -> console player (0..3) chosen by the user. Pads not in the map follow the Auto rule. */
    val padSlots: Map<String, Int> = emptyMap(),
    /** Keep the link to [keepHost] open on every screen (and in the background) so a pad works anywhere in the app. */
    val keepActive: Boolean = false,
    val keepHost: String = "",
    /** Hold the screen on while the link is open and a gamepad is connected, so input is never lost to a screen timeout. */
    val keepScreenOn: Boolean = false,
    /** User-saved layouts per controller style (the built-in Default is never stored). */
    val presets: Map<ControllerLayout, List<ControllerPreset>> = emptyMap(),
    /** Name of the active preset per style; missing means Default. */
    val activePreset: Map<ControllerLayout, String> = emptyMap(),
    /** Per gamepad (by descriptor): which Xbox control each physical button triggers. Missing = standard layout. */
    val padMaps: Map<String, Map<Int, XTarget>> = emptyMap(),
    /** Per gamepad: stick and trigger options. Missing = standard. */
    val padAnalog: Map<String, PadAnalog> = emptyMap(),
) {
  /** The preset in use for [layout]; falls back to Default if the saved one is gone. */
  fun presetFor(layout: ControllerLayout): ControllerPreset =
      presets[layout].orEmpty().firstOrNull { it.name == activePreset[layout] } ?: ControllerPreset.Default
}

class ControllerSettingsStore(context: Context) {
  private val prefs = context.getSharedPreferences("controller_settings", Context.MODE_PRIVATE)
  private val _settings = MutableStateFlow(load())
  val settings: StateFlow<ControllerSettings> = _settings.asStateFlow()

  private fun load() =
      ControllerSettings(
          layout = ControllerLayout.entries.firstOrNull { it.name == prefs.getString("layout", null) } ?: ControllerLayout.XBOX_360,
          opacity = prefs.getFloat("opacity", 0.75f).coerceIn(0.2f, 1f),
          scale = prefs.getFloat("scale", 1f).coerceIn(0.7f, 1.4f),
          mirrored = prefs.getBoolean("mirrored", false),
          haptics = prefs.getBoolean("haptics", true),
          deadzone = prefs.getFloat("deadzone", 0.12f).coerceIn(0.02f, 0.4f),
          port = prefs.getInt("port", 7301).coerceIn(1024, 65535),
          player = prefs.getInt("player", 0).coerceIn(0, 3),
          separatePads = prefs.getBoolean("separatePads", false),
          touchEnabled = prefs.getBoolean("touchEnabled", true),
          padSlots =
              (prefs.getStringSet("padSlots", emptySet()) ?: emptySet())
                  .mapNotNull { e -> e.substringBefore(':', "").toIntOrNull()?.takeIf { it in 0..3 }?.let { e.substringAfter(':') to it } }
                  .toMap(),
          keepActive = prefs.getBoolean("keepActive", false),
          keepHost = prefs.getString("keepHost", "") ?: "",
          keepScreenOn = prefs.getBoolean("keepScreenOn", false),
          presets =
              ControllerLayout.entries.associateWith {
                ControllerPresetCodec.decode(prefs.getString("presets_${it.name}", null), com.example.ui.components.controlIdsFor(it))
              },
          padMaps = PadRemap.decode(prefs.getStringSet("padMaps", emptySet())),
          padAnalog = PadAnalog.decode(prefs.getStringSet("padAnalog", emptySet())),
          activePreset =
              ControllerLayout.entries.mapNotNull { l -> prefs.getString("activePreset_${l.name}", null)?.let { l to it } }.toMap(),
      )

  fun update(transform: (ControllerSettings) -> ControllerSettings) {
    val next = transform(_settings.value)
    _settings.value = next
    prefs.edit()
        .putString("layout", next.layout.name)
        .putFloat("opacity", next.opacity)
        .putFloat("scale", next.scale)
        .putBoolean("mirrored", next.mirrored)
        .putBoolean("haptics", next.haptics)
        .putFloat("deadzone", next.deadzone)
        .putInt("port", next.port)
        .putInt("player", next.player)
        .putBoolean("separatePads", next.separatePads)
        .putBoolean("touchEnabled", next.touchEnabled)
        .putStringSet("padSlots", next.padSlots.map { (d, n) -> "$n:$d" }.toSet())
        .putBoolean("keepActive", next.keepActive)
        .putString("keepHost", next.keepHost)
        .putBoolean("keepScreenOn", next.keepScreenOn)
        .putStringSet("padMaps", PadRemap.encode(next.padMaps))
        .putStringSet("padAnalog", PadAnalog.encode(next.padAnalog))
        .apply {
          ControllerLayout.entries.forEach { l ->
            putString("presets_${l.name}", ControllerPresetCodec.encode(next.presets[l].orEmpty()))
            putString("activePreset_${l.name}", next.activePreset[l] ?: ControllerPreset.DEFAULT_NAME)
          }
        }
        .remove("presets_XBOX_SERIES")
        .remove("activePreset_XBOX_SERIES")
        .remove("showOverLock") // the lock-screen option is gone
        .remove("secret") // the custom key option is gone; clear any value an earlier version stored
        .apply()
  }

  /** Saves (or overwrites) a user preset and makes it the active one. Default can't be written. */
  fun savePreset(layout: ControllerLayout, preset: ControllerPreset) {
    if (preset.isDefault) return
    update { st ->
      val list = st.presets[layout].orEmpty().filter { !it.name.equals(preset.name, true) } + preset
      st.copy(presets = st.presets + (layout to list), activePreset = st.activePreset + (layout to preset.name))
    }
  }

  /** Deletes a user preset; Default can't be deleted. The style falls back to Default. */
  fun deletePreset(layout: ControllerLayout, name: String) {
    if (name == ControllerPreset.DEFAULT_NAME) return
    update { st ->
      st.copy(
          presets = st.presets + (layout to st.presets[layout].orEmpty().filter { it.name != name }),
          activePreset = if (st.activePreset[layout] == name) st.activePreset + (layout to ControllerPreset.DEFAULT_NAME) else st.activePreset,
      )
    }
  }

  fun setActivePreset(layout: ControllerLayout, name: String) {
    update { it.copy(activePreset = it.activePreset + (layout to name)) }
  }
}

/**
 * Owns the remote-input session: merges the on-screen pad and any physical pads into player slots
 * and streams them. Nothing is sent, and no gamepad event is consumed, unless [open] was called.
 */
class ControllerHub(context: Context, private val scope: CoroutineScope) {
  private val appContext = context.applicationContext
  val settingsStore = ControllerSettingsStore(context)
  private val client = RemoteInputClient(scope)
  val link: StateFlow<RemoteLink> = client.link

  /** A gamepad the phone can see, for the assignment list. */
  data class PadDevice(val id: Int, val descriptor: String, val name: String)

  private class Pad(val mapper: GamepadMapper, val descriptor: String, val auto: Int)

  private val rumble = Rumble(context)

  private val _devices = MutableStateFlow<List<PadDevice>>(emptyList())
  /** Gamepads currently connected to the phone. */
  val devices: StateFlow<List<PadDevice>> = _devices.asStateFlow()

  fun refreshDevices() {
    _devices.value =
        runCatching {
              android.view.InputDevice.getDeviceIds().toList().mapNotNull { id ->
                android.view.InputDevice.getDevice(id)?.takeIf { GamepadMapper.isGamepad(it) }?.let { PadDevice(id, it.descriptor, it.name) }
              }
            }
            .getOrDefault(emptyList())
  }

  /** Sets which player a gamepad is; null returns it to Auto. */
  fun setPadPlayer(descriptor: String, player: Int?) {
    settingsStore.update { st ->
      st.copy(padSlots = if (player == null) st.padSlots - descriptor else st.padSlots + (descriptor to player.coerceIn(0, 3)))
    }
  }

  // Where a pad plays: the user's choice, else (Auto) the touch controller's player, or with separate pads the next free one.
  private fun slotOf(pad: Pad, st: ControllerSettings = settingsStore.settings.value): Int =
      st.padSlots[pad.descriptor] ?: if (st.separatePads) pad.auto else st.player

  private fun onRumble(player: Int, left: Int, right: Int) {
    val st = settingsStore.settings.value
    val deviceId = synchronized(pads) { pads.entries.firstOrNull { slotOf(it.value, st) == player }?.key }
    val handled = deviceId != null && rumble.pad(deviceId, left, right)
    if (!handled && st.touchEnabled && st.haptics && player == st.player) rumble.phone(left, right)
  }

  private val guideHeld = BooleanArray(4)
  private val pads = LinkedHashMap<Int, Pad>()
  private var virtualState = ControllerState.NEUTRAL

  private val _padCount = MutableStateFlow(0)
  /** Number of physical gamepads currently feeding the session. */
  val padCount: StateFlow<Int> = _padCount.asStateFlow()

  private val _open = MutableStateFlow(false)
  /** Whether the controller link is open; the accessibility service only claims stick/D-pad input while it is. */
  val open: StateFlow<Boolean> = _open.asStateFlow()

  @Volatile var isOpen = false
    private set(value) {
      field = value
      _open.value = value
    }

  private val _serviceStatus = MutableStateFlow("No key seen by the service yet")
  /** What the accessibility service last did with a key, for the "outside the app" diagnostics. */
  val serviceStatus: StateFlow<String> = _serviceStatus.asStateFlow()

  /** Called by the accessibility service for every key it sees; returns whether the key was consumed. */
  fun onServiceKeyEvent(event: KeyEvent): Boolean {
    val when_ = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
    val pad = GamepadMapper.isGamepad(event.device)
    val result =
        when {
          !isOpen -> "ignored: controller link is off"
          !pad -> "ignored: not a gamepad"
          else -> "sent to console"
        }
    if (pad || isOpen) _serviceStatus.value = "Last key seen by the service: $when_ ($result)"
    return onKeyEvent(event)
  }

  private var linkLostJob: Job? = null

  private fun armLinkLostTimer() {
    linkLostJob?.cancel()
    linkLostJob = scope.launch {
      delay(LINK_LOST_CLEAR_MS)
      if (isOpen && client.link.value != RemoteLink.CONNECTED) {
        com.example.service.ControllerLinkService.stop(appContext)
      }
    }
  }

  /** The app came to the foreground: a service removed while the link was down may be restored (start is allowed now). */
  fun onAppForeground() {
    if (!isOpen) return
    com.example.service.ControllerLinkService.start(appContext)
    if (client.link.value != RemoteLink.CONNECTED) armLinkLostTimer()
  }

  private var screenOpen = false
  private var pinnedHost: String? = null

  // Screen wake lock: held only while the link is open, a gamepad is connected and the user asked for it.
  @Suppress("DEPRECATION")
  private val screenLock =
      (appContext.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager)
          .newWakeLock(android.os.PowerManager.SCREEN_DIM_WAKE_LOCK, "xenonpulse:controller-screen")
          .apply { setReferenceCounted(false) }

  private fun anyPadConnected(): Boolean =
      runCatching {
            android.view.InputDevice.getDeviceIds().any { id -> GamepadMapper.isGamepad(android.view.InputDevice.getDevice(id)) }
          }
          .getOrDefault(false)

  private fun updateScreenLock() {
    val want = isOpen && settingsStore.settings.value.keepScreenOn && anyPadConnected()
    runCatching { if (want && !screenLock.isHeld) screenLock.acquire() else if (!want && screenLock.isHeld) screenLock.release() }
  }

  init {
    (appContext.getSystemService(Context.INPUT_SERVICE) as? android.hardware.input.InputManager)?.registerInputDeviceListener(
        object : android.hardware.input.InputManager.InputDeviceListener {
          override fun onInputDeviceAdded(deviceId: Int) = updateScreenLock()
          override fun onInputDeviceRemoved(deviceId: Int) = updateScreenLock()
          override fun onInputDeviceChanged(deviceId: Int) = Unit
        },
        android.os.Handler(android.os.Looper.getMainLooper()),
    )
    scope.launch { _open.collect { updateScreenLock() } }
    scope.launch { settingsStore.settings.collect { updateScreenLock() } }
  }

  init {
    // A changed player or pad mode must reach the console at once, not on the next touch.
    scope.launch { settingsStore.settings.collect { if (isOpen) push() } }
    client.onRumble = ::onRumble
    // The "controller link" notification only makes sense while there is a link: remove it after a
    // minute without one, and bring it back as soon as the console answers again.
    scope.launch {
      client.link.collect { state ->
        linkLostJob?.cancel()
        if (!isOpen) return@collect
        if (state == RemoteLink.CONNECTED) {
          com.example.service.ControllerLinkService.start(appContext)
        } else {
          armLinkLostTimer()
        }
      }
    }
    val s = settingsStore.settings.value
    if (s.keepActive && s.keepHost.isNotBlank()) pin(s.keepHost)
  }

  /** The controller screen opened. */
  fun open(host: String) {
    screenOpen = true
    start(host)
    com.example.service.ControllerLinkService.start(appContext) // keeps the link up if the app is switched away briefly
  }

  /** The controller screen closed; the link stays up if it is pinned. */
  fun close() {
    screenOpen = false
    if (pinnedHost == null) {
      stop()
      com.example.service.ControllerLinkService.stop(appContext)
    }
  }

  /** Keep the link to [host] open on every screen and in the background; null releases it. */
  fun pin(host: String?) {
    pinnedHost = host?.takeIf { it.isNotBlank() }
    val h = pinnedHost
    if (h != null) {
      start(h)
      com.example.service.ControllerLinkService.start(appContext)
    } else {
      com.example.service.ControllerLinkService.stop(appContext)
      if (!screenOpen) stop()
    }
  }

  private fun start(host: String) {
    isOpen = true
    client.start(host, settingsStore.settings.value.port, ControllerPacket.DEFAULT_SECRET)
  }

  private fun stop() {
    isOpen = false
    synchronized(pads) { pads.clear() }
    _padCount.value = 0
    virtualState = ControllerState.NEUTRAL
    client.stop()
  }

  /** Called by the on-screen controller (player 1). */
  fun setVirtual(state: ControllerState) {
    virtualState = state
    push()
  }

  /** While set, the next button press on a gamepad is handed to it (descriptor, key code) instead of being played. */
  @Volatile var learnKey: ((String, Int) -> Unit)? = null

  /** Rebinds one physical button of a gamepad (see [PadRemap.assign]). */
  fun remapPadKey(descriptor: String, keyCode: Int, target: XTarget) {
    settingsStore.update { st ->
      val next = PadRemap.assign(st.padMaps[descriptor].orEmpty(), keyCode, target)
      st.copy(padMaps = if (next.isEmpty()) st.padMaps - descriptor else st.padMaps + (descriptor to next))
    }
  }

  /** Sets a gamepad's stick and trigger options. */
  fun setPadAnalog(descriptor: String, options: PadAnalog) {
    settingsStore.update { it.copy(padAnalog = if (options.isDefault) it.padAnalog - descriptor else it.padAnalog + (descriptor to options)) }
  }

  /** Puts a gamepad back on the standard layout: buttons, sticks and triggers. */
  fun resetPadMap(descriptor: String) {
    settingsStore.update { it.copy(padMaps = it.padMaps - descriptor, padAnalog = it.padAnalog - descriptor) }
  }

  fun onKeyEvent(event: KeyEvent): Boolean {
    if (!isOpen || !GamepadMapper.isGamepad(event.device)) return false
    learnKey?.let { learn ->
      // Swallow the whole press so the button being learned is never also played.
      if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
        learn(event.device?.descriptor ?: "device${event.deviceId}", event.keyCode)
      }
      return true
    }
    val pad = padFor(event.deviceId, event.device) ?: return false
    val handled = pad.mapper.onKey(event)
    if (handled) push()
    return handled
  }

  fun onMotionEvent(event: MotionEvent): Boolean {
    if (!isOpen || event.action != MotionEvent.ACTION_MOVE || !GamepadMapper.isGamepad(event.device)) return false
    val pad = padFor(event.deviceId, event.device) ?: return false
    pad.mapper.onMotion(event)
    push()
    return true
  }

  /** A disconnected pad must release everything it was holding. */
  fun onDeviceRemoved(deviceId: Int) {
    synchronized(pads) { pads.remove(deviceId) }
    _padCount.value = synchronized(pads) { pads.size }
    if (isOpen) push()
  }

  private fun padFor(deviceId: Int, device: android.view.InputDevice?): Pad? =
      synchronized(pads) {
        pads[deviceId]
            ?: run {
              val st = settingsStore.settings.value
              val descriptor = device?.descriptor ?: "device$deviceId"
              val taken = pads.values.map { slotOf(it, st) }.toSet()
              val auto = (0..3).firstOrNull { it !in taken } ?: 3
              Pad(
                  GamepadMapper(
                      deadzone = { settingsStore.settings.value.deadzone },
                      remap = { settingsStore.settings.value.padMaps[descriptor].orEmpty() },
                      analog = { settingsStore.settings.value.padAnalog[descriptor] ?: PadAnalog() },
                  ),
                  descriptor,
                  auto,
              ).also {
                pads[deviceId] = it
                _padCount.value = pads.size
              }
            }
      }

  private fun push() {
    val st = settingsStore.settings.value
    val perSlot = Array(4) { ControllerState.NEUTRAL }
    var live = if (st.touchEnabled) 1 shl st.player else 0 // the touch controller's player counts as present while untouched
    synchronized(pads) {
      pads.values.forEach {
        val slot = slotOf(it, st) // follows the settings even if they changed while the pad was connected
        perSlot[slot] = merge(perSlot[slot], it.mapper.state())
        live = live or (1 shl slot)
      }
    }
    if (st.touchEnabled) perSlot[st.player] = merge(perSlot[st.player], virtualState)
    client.setActiveSlots(live)
    for (i in 0 until 4) {
      // The Guide is a one-shot request, not pad state: send it on the press edge and keep it out of the state.
      val guide = perSlot[i].buttons and XButtons.GUIDE != 0
      if (guide && !guideHeld[i]) client.sendGuide(i)
      guideHeld[i] = guide
      client.update(i, perSlot[i].copy(buttons = perSlot[i].buttons and XButtons.GUIDE.inv()))
    }
  }


  companion object {
    /** How long the link may be down before its notification is removed. */
    const val LINK_LOST_CLEAR_MS = 60_000L

    /** OR the buttons, take the larger trigger and the stick pushed furthest. */
    fun merge(a: ControllerState, b: ControllerState): ControllerState =
        ControllerState(
            buttons = a.buttons or b.buttons,
            leftTrigger = maxOf(a.leftTrigger, b.leftTrigger),
            rightTrigger = maxOf(a.rightTrigger, b.rightTrigger),
            leftX = if (abs(a.leftX) + abs(a.leftY) >= abs(b.leftX) + abs(b.leftY)) a.leftX else b.leftX,
            leftY = if (abs(a.leftX) + abs(a.leftY) >= abs(b.leftX) + abs(b.leftY)) a.leftY else b.leftY,
            rightX = if (abs(a.rightX) + abs(a.rightY) >= abs(b.rightX) + abs(b.rightY)) a.rightX else b.rightX,
            rightY = if (abs(a.rightX) + abs(a.rightY) >= abs(b.rightX) + abs(b.rightY)) a.rightY else b.rightY,
        )
  }
}
