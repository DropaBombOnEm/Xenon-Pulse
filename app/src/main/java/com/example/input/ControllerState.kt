package com.example.input

/** XInput-compatible button bits, shared with the console plugin (see docs/remote-control.md). */
object XButtons {
  const val DPAD_UP = 0x0001
  const val DPAD_DOWN = 0x0002
  const val DPAD_LEFT = 0x0004
  const val DPAD_RIGHT = 0x0008
  const val START = 0x0010
  const val BACK = 0x0020
  const val LEFT_THUMB = 0x0040
  const val RIGHT_THUMB = 0x0080
  const val LEFT_SHOULDER = 0x0100
  const val RIGHT_SHOULDER = 0x0200
  const val GUIDE = 0x0400
  const val A = 0x1000
  const val B = 0x2000
  const val X = 0x4000
  const val Y = 0x8000
}

/** One pad's state: 16 button bits, 0..255 triggers and -32768..32767 stick axes (up/right positive). */
data class ControllerState(
    val buttons: Int = 0,
    val leftTrigger: Int = 0,
    val rightTrigger: Int = 0,
    val leftX: Int = 0,
    val leftY: Int = 0,
    val rightX: Int = 0,
    val rightY: Int = 0,
) {
  fun withButton(mask: Int, pressed: Boolean): ControllerState =
      copy(buttons = if (pressed) buttons or mask else buttons and mask.inv())

  fun isNeutral(): Boolean = this == NEUTRAL

  companion object {
    val NEUTRAL = ControllerState()
  }
}

/** The on-screen layouts. Black/White on the OG pad map to LB/RB, as the 360 compat layer expects. */
enum class ControllerLayout(val label: String) {
  XBOX_360("Xbox 360"),
  OG_XBOX("Original Xbox"),
  XBOX_SERIES("Xbox Series"),
}

/** Scales a raw axis in -1..1 to the packet range after a radial deadzone. */
fun axisToShort(value: Float): Int = (value.coerceIn(-1f, 1f) * 32767f).toInt()

fun applyDeadzone(x: Float, y: Float, deadzone: Float): Pair<Float, Float> {
  val mag = kotlin.math.sqrt(x * x + y * y)
  if (mag <= deadzone) return 0f to 0f
  // Rescale so output starts at 0 right outside the deadzone instead of jumping.
  val scaled = ((mag - deadzone) / (1f - deadzone)).coerceAtMost(1f)
  return (x / mag * scaled) to (y / mag * scaled)
}
