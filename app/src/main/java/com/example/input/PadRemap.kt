package com.example.input

import android.view.KeyEvent

/** What a physical gamepad button can be turned into: any Xbox control, or nothing. */
enum class XTarget(val label: String, val mask: Int = 0) {
  A("A", XButtons.A),
  B("B", XButtons.B),
  X("X", XButtons.X),
  Y("Y", XButtons.Y),
  LB("Left bumper", XButtons.LEFT_SHOULDER),
  RB("Right bumper", XButtons.RIGHT_SHOULDER),
  LT("Left trigger"),
  RT("Right trigger"),
  L3("Left stick click", XButtons.LEFT_THUMB),
  R3("Right stick click", XButtons.RIGHT_THUMB),
  START("Start", XButtons.START),
  BACK("Back", XButtons.BACK),
  GUIDE("Guide", XButtons.GUIDE),
  DPAD_UP("D-pad up", XButtons.DPAD_UP),
  DPAD_DOWN("D-pad down", XButtons.DPAD_DOWN),
  DPAD_LEFT("D-pad left", XButtons.DPAD_LEFT),
  DPAD_RIGHT("D-pad right", XButtons.DPAD_RIGHT),
  /** The button does nothing. */
  NONE("Disabled");

  val isDpad: Boolean get() = this in setOf(DPAD_UP, DPAD_DOWN, DPAD_LEFT, DPAD_RIGHT)
}

/**
 * Button remapping for physical gamepads. A pad's mapping is a sparse `keyCode -> target` map on top
 * of the standard layout; keys it doesn't mention behave as usual. Sticks and analog triggers are not
 * remapped. Pure logic, so it is unit-tested on the JVM.
 */
object PadRemap {
  /** The standard meaning of each gamepad key, in the order the remap screen lists them. */
  val defaultKeys: List<Pair<Int, XTarget>> =
      listOf(
          KeyEvent.KEYCODE_BUTTON_A to XTarget.A,
          KeyEvent.KEYCODE_BUTTON_B to XTarget.B,
          KeyEvent.KEYCODE_BUTTON_X to XTarget.X,
          KeyEvent.KEYCODE_BUTTON_Y to XTarget.Y,
          KeyEvent.KEYCODE_BUTTON_L1 to XTarget.LB,
          KeyEvent.KEYCODE_BUTTON_R1 to XTarget.RB,
          KeyEvent.KEYCODE_BUTTON_L2 to XTarget.LT,
          KeyEvent.KEYCODE_BUTTON_R2 to XTarget.RT,
          KeyEvent.KEYCODE_BUTTON_THUMBL to XTarget.L3,
          KeyEvent.KEYCODE_BUTTON_THUMBR to XTarget.R3,
          KeyEvent.KEYCODE_BUTTON_START to XTarget.START,
          KeyEvent.KEYCODE_BUTTON_SELECT to XTarget.BACK,
          KeyEvent.KEYCODE_BUTTON_MODE to XTarget.GUIDE,
          KeyEvent.KEYCODE_DPAD_UP to XTarget.DPAD_UP,
          KeyEvent.KEYCODE_DPAD_DOWN to XTarget.DPAD_DOWN,
          KeyEvent.KEYCODE_DPAD_LEFT to XTarget.DPAD_LEFT,
          KeyEvent.KEYCODE_DPAD_RIGHT to XTarget.DPAD_RIGHT,
      )

  private val defaults = defaultKeys.toMap()

  fun defaultTarget(keyCode: Int): XTarget? = defaults[keyCode]

  /** The two digital trigger keys (some pads report their triggers as buttons). */
  fun isTriggerKey(keyCode: Int): Boolean =
      keyCode == KeyEvent.KEYCODE_BUTTON_L2 || keyCode == KeyEvent.KEYCODE_BUTTON_R2

  fun isTriggerTarget(target: XTarget): Boolean = target == XTarget.LT || target == XTarget.RT

  /** Buttons only trade with buttons and triggers with triggers; nothing crosses over. */
  fun sameGroup(keyCode: Int, target: XTarget): Boolean = isTriggerKey(keyCode) == isTriggerTarget(target)

  /** What [keyCode] does now: the pad's own mapping, else the standard one, else nothing (null = not a pad key). */
  fun effectiveTarget(map: Map<Int, XTarget>, keyCode: Int): XTarget? = map[keyCode] ?: defaults[keyCode]

  /** The physical key that currently triggers [target], or null if none does. */
  fun physicalFor(map: Map<Int, XTarget>, target: XTarget): Int? {
    map.entries.firstOrNull { it.value == target }?.let { return it.key }
    return defaultKeys.firstOrNull { (key, t) -> t == target && key !in map }?.first
  }

  /**
   * Makes [keyCode] trigger [target]. If another key was triggering [target], it takes over what
   * [keyCode] used to do (a swap), so every Xbox control stays reachable.
   */
  fun assign(map: Map<Int, XTarget>, keyCode: Int, target: XTarget): Map<Int, XTarget> {
    if (!sameGroup(keyCode, target)) return map
    val previous = effectiveTarget(map, keyCode)
    val other = if (target == XTarget.NONE) null else physicalFor(map, target)?.takeIf { it != keyCode }
    val next = LinkedHashMap(map)
    next[keyCode] = target
    if (other != null) next[other] = previous ?: XTarget.NONE
    return tidy(next)
  }

  /** Drops entries that just restate the standard layout. */
  private fun tidy(map: Map<Int, XTarget>): Map<Int, XTarget> = map.filter { (k, v) -> defaults[k] != v }

  /** Short readable name for a physical key, e.g. "Button A", "Dpad Up". */
  fun keyName(keyCode: Int): String =
      KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_").replace('_', ' ').lowercase()
          .replaceFirstChar { it.uppercase() }

  fun encode(maps: Map<String, Map<Int, XTarget>>): Set<String> =
      maps.flatMap { (pad, m) -> m.map { (k, t) -> "$pad|$k|${t.name}" } }.toSet()

  fun decode(entries: Set<String>?): Map<String, Map<Int, XTarget>> {
    val out = LinkedHashMap<String, LinkedHashMap<Int, XTarget>>()
    for (e in entries.orEmpty()) {
      val t = e.substringAfterLast('|', "")
      val rest = e.substringBeforeLast('|', "")
      val key = rest.substringAfterLast('|', "").toIntOrNull() ?: continue
      val pad = rest.substringBeforeLast('|', "")
      val target = XTarget.entries.firstOrNull { it.name == t } ?: continue
      if (pad.isEmpty() || !sameGroup(key, target)) continue
      out.getOrPut(pad) { LinkedHashMap() }[key] = target
    }
    return out
  }
}

/**
 * Per-gamepad analog options. Sticks only trade with sticks and triggers with triggers; the one
 * deliberate crossover is [swapBumpersTriggers], which exchanges the bumper and trigger roles.
 */
data class PadAnalog(
    val swapSticks: Boolean = false,
    val invertLeftX: Boolean = false,
    val invertLeftY: Boolean = false,
    val invertRightX: Boolean = false,
    val invertRightY: Boolean = false,
    val swapTriggers: Boolean = false,
    val swapBumpersTriggers: Boolean = false,
) {
  val isDefault: Boolean get() = this == PadAnalog()

  /** Applies the options to a finished pad state (after remapped buttons, deadzone and axis scaling). */
  fun apply(s: ControllerState): ControllerState {
    if (isDefault) return s
    var lx = s.leftX; var ly = s.leftY; var rx = s.rightX; var ry = s.rightY
    if (swapSticks) { lx = s.rightX; ly = s.rightY; rx = s.leftX; ry = s.leftY }
    if (invertLeftX) lx = -lx
    if (invertLeftY) ly = -ly
    if (invertRightX) rx = -rx
    if (invertRightY) ry = -ry
    var lt = s.leftTrigger; var rt = s.rightTrigger
    if (swapTriggers) { lt = s.rightTrigger; rt = s.leftTrigger }
    var buttons = s.buttons
    if (swapBumpersTriggers) {
      val lb = buttons and XButtons.LEFT_SHOULDER != 0
      val rb = buttons and XButtons.RIGHT_SHOULDER != 0
      buttons = buttons and (XButtons.LEFT_SHOULDER or XButtons.RIGHT_SHOULDER).inv()
      if (lt > 127) buttons = buttons or XButtons.LEFT_SHOULDER
      if (rt > 127) buttons = buttons or XButtons.RIGHT_SHOULDER
      lt = if (lb) 255 else 0
      rt = if (rb) 255 else 0
    }
    return s.copy(buttons = buttons, leftTrigger = lt, rightTrigger = rt, leftX = lx, leftY = ly, rightX = rx, rightY = ry)
  }

  private fun flags(): String =
      listOf(swapSticks, invertLeftX, invertLeftY, invertRightX, invertRightY, swapTriggers, swapBumpersTriggers)
          .joinToString("") { if (it) "1" else "0" }

  companion object {
    private fun fromFlags(f: String): PadAnalog? {
      if ((f.length != 6 && f.length != 7) || f.any { it != '0' && it != '1' }) return null
      val b = f.map { it == '1' }
      return PadAnalog(b[0], b[1], b[2], b[3], b[4], b[5], b.getOrElse(6) { false })
    }

    fun encode(all: Map<String, PadAnalog>): Set<String> =
        all.filterValues { !it.isDefault }.map { (pad, a) -> "$pad|${a.flags()}" }.toSet()

    fun decode(entries: Set<String>?): Map<String, PadAnalog> {
      val out = LinkedHashMap<String, PadAnalog>()
      for (e in entries.orEmpty()) {
        val pad = e.substringBeforeLast('|', "")
        val a = fromFlags(e.substringAfterLast('|', "")) ?: continue
        if (pad.isNotEmpty() && !a.isDefault) out[pad] = a
      }
      return out
    }
  }
}
