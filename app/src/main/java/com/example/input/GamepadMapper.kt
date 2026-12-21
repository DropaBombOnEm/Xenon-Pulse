package com.example.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent

/**
 * Turns Android gamepad events (Xbox 360 wired, Xbox One/Series over Bluetooth or USB, and most
 * other pads) into [ControllerState]. One instance per physical device.
 */
class GamepadMapper(
    private val deadzone: () -> Float,
    /** This pad's button remapping (key code to Xbox control); empty means the standard layout. */
    private val remap: () -> Map<Int, XTarget> = { emptyMap() },
    /** This pad's stick/trigger options (swap, invert, bumpers and triggers). */
    private val analog: () -> PadAnalog = { PadAnalog() },
) {
  private var buttons = 0
  private var lt = 0
  private var rt = 0
  private var lx = 0f
  private var ly = 0f
  private var rx = 0f
  private var ry = 0f
  private var hatX = 0
  private var hatY = 0
  private var dpadKeys = 0

  fun state(): ControllerState {
    val (lxd, lyd) = applyDeadzone(lx, ly, deadzone())
    val (rxd, ryd) = applyDeadzone(rx, ry, deadzone())
    var b = (buttons and DPAD_MASK.inv()) or dpadKeys
    if (hatX < 0) b = b or XButtons.DPAD_LEFT
    if (hatX > 0) b = b or XButtons.DPAD_RIGHT
    if (hatY < 0) b = b or XButtons.DPAD_UP
    if (hatY > 0) b = b or XButtons.DPAD_DOWN
    return analog().apply(ControllerState(
        buttons = b,
        leftTrigger = lt,
        rightTrigger = rt,
        leftX = axisToShort(lxd),
        // Android's Y axis grows downward; XInput's grows upward.
        leftY = axisToShort(-lyd),
        rightX = axisToShort(rxd),
        rightY = axisToShort(-ryd),
    ))
  }

  /** Returns true when the key was a gamepad control and has been absorbed. */
  fun onKey(event: KeyEvent): Boolean {
    val down = event.action == KeyEvent.ACTION_DOWN
    val target = PadRemap.effectiveTarget(remap(), event.keyCode) ?: return false
    when (target) {
      XTarget.NONE -> return true
      XTarget.LT -> { lt = if (down) 255 else 0; return true }
      XTarget.RT -> { rt = if (down) 255 else 0; return true }
      else -> Unit
    }
    val mask = target.mask
    if (mask and DPAD_MASK != 0) {
      dpadKeys = if (down) dpadKeys or mask else dpadKeys and mask.inv()
    } else {
      buttons = if (down) buttons or mask else buttons and mask.inv()
    }
    return true
  }

  private var axes: PadAxes? = null

  fun onMotion(event: MotionEvent) {
    val device = event.device ?: return
    fun range(a: Int) = device.getMotionRange(a, event.source)
    fun has(a: Int) = range(a) != null
    fun axis(a: Int): Float = if (has(a)) event.getAxisValue(a) else 0f
    // 0..1 whatever the axis' own range: a trigger that rests at -1 must read 0, not 50%.
    fun trigger(a: Int): Float {
      val r = range(a) ?: return 0f
      val span = r.max - r.min
      return if (span <= 0f) 0f else ((event.getAxisValue(a) - r.min) / span).coerceIn(0f, 1f)
    }
    val layout = axes ?: PadAxes.choose(::has).also { axes = it }

    lx = axis(MotionEvent.AXIS_X)
    ly = axis(MotionEvent.AXIS_Y)
    rx = axis(layout.rightX)
    ry = axis(layout.rightY)
    layout.leftTrigger?.let { lt = (trigger(it) * 255).toInt() }
    layout.rightTrigger?.let { rt = (trigger(it) * 255).toInt() }
    hatX = axis(MotionEvent.AXIS_HAT_X).let { if (it < -0.5f) -1 else if (it > 0.5f) 1 else 0 }
    hatY = axis(MotionEvent.AXIS_HAT_Y).let { if (it < -0.5f) -1 else if (it > 0.5f) 1 else 0 }
  }

  companion object {
    private const val DPAD_MASK =
        XButtons.DPAD_UP or XButtons.DPAD_DOWN or XButtons.DPAD_LEFT or XButtons.DPAD_RIGHT

    fun keyMask(keyCode: Int): Int =
        when (keyCode) {
          KeyEvent.KEYCODE_BUTTON_A -> XButtons.A
          KeyEvent.KEYCODE_BUTTON_B -> XButtons.B
          KeyEvent.KEYCODE_BUTTON_X -> XButtons.X
          KeyEvent.KEYCODE_BUTTON_Y -> XButtons.Y
          KeyEvent.KEYCODE_BUTTON_L1 -> XButtons.LEFT_SHOULDER
          KeyEvent.KEYCODE_BUTTON_R1 -> XButtons.RIGHT_SHOULDER
          KeyEvent.KEYCODE_BUTTON_THUMBL -> XButtons.LEFT_THUMB
          KeyEvent.KEYCODE_BUTTON_THUMBR -> XButtons.RIGHT_THUMB
          KeyEvent.KEYCODE_BUTTON_START -> XButtons.START
          KeyEvent.KEYCODE_BUTTON_SELECT -> XButtons.BACK
          KeyEvent.KEYCODE_BUTTON_MODE -> XButtons.GUIDE
          KeyEvent.KEYCODE_DPAD_UP -> XButtons.DPAD_UP
          KeyEvent.KEYCODE_DPAD_DOWN -> XButtons.DPAD_DOWN
          KeyEvent.KEYCODE_DPAD_LEFT -> XButtons.DPAD_LEFT
          KeyEvent.KEYCODE_DPAD_RIGHT -> XButtons.DPAD_RIGHT
          else -> 0
        }

    /** True for events that come from a gamepad/joystick rather than a touchscreen or keyboard. */
    fun isGamepad(device: InputDevice?): Boolean {
      if (device == null) return false
      val s = device.sources
      return (s and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
          (s and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
    }
  }
}

/**
 * Which Android axes carry a pad's right stick and triggers. Pads disagree: Xbox One/Series over Bluetooth put the right stick on
 * Z/RZ and the triggers on LTRIGGER/RTRIGGER; wired Xbox 360 pads (and many others) put the triggers on Z/RZ and the right stick
 * on RX/RY. Treating Z/RZ as the right stick whenever it exists made those pads' triggers steer the camera and left their real
 * right stick dead.
 */
data class PadAxes(val rightX: Int, val rightY: Int, val leftTrigger: Int?, val rightTrigger: Int?) {
  companion object {
    fun choose(has: (Int) -> Boolean): PadAxes {
      val lt = when { has(MotionEvent.AXIS_LTRIGGER) -> MotionEvent.AXIS_LTRIGGER; has(MotionEvent.AXIS_BRAKE) -> MotionEvent.AXIS_BRAKE; else -> null }
      val rt = when { has(MotionEvent.AXIS_RTRIGGER) -> MotionEvent.AXIS_RTRIGGER; has(MotionEvent.AXIS_GAS) -> MotionEvent.AXIS_GAS; else -> null }
      val zPair = has(MotionEvent.AXIS_Z) && has(MotionEvent.AXIS_RZ)
      val rxPair = has(MotionEvent.AXIS_RX) && has(MotionEvent.AXIS_RY)
      return when {
        // Dedicated trigger axes exist: Z/RZ (if present) is the right stick, else RX/RY.
        lt != null || rt != null ->
            if (zPair && !rxPair) PadAxes(MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ, lt, rt)
            else if (rxPair) PadAxes(MotionEvent.AXIS_RX, MotionEvent.AXIS_RY, lt, rt)
            else PadAxes(MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ, lt, rt)
        // No trigger axes: Z/RZ are the triggers when the right stick is on RX/RY.
        rxPair && zPair -> PadAxes(MotionEvent.AXIS_RX, MotionEvent.AXIS_RY, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ)
        rxPair -> PadAxes(MotionEvent.AXIS_RX, MotionEvent.AXIS_RY, null, null)
        else -> PadAxes(MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ, null, null)
      }
    }
  }
}
