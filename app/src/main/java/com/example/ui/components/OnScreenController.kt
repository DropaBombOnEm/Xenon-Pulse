package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import com.example.input.ControlOverride
import com.example.input.ControllerLayout
import com.example.input.ControllerState
import com.example.input.XButtons
import com.example.input.applyDeadzone
import com.example.input.axisToShort
import kotlin.math.hypot

/** A touch target. Positions are fractions of the overlay; [r] is a fraction of its height. */
internal sealed interface Ctl {
  val cx: Float
  val cy: Float
  val r: Float
  /** Clockwise rotation in degrees (from a saved layout); 0 for the default one. */
  val rot: Float
}

internal data class BtnCtl(val label: String, val mask: Int, val color: Color, override val cx: Float, override val cy: Float, override val r: Float, override val rot: Float = 0f) : Ctl
internal data class TrigCtl(val label: String, val left: Boolean, override val cx: Float, override val cy: Float, override val r: Float, override val rot: Float = 0f) : Ctl
internal data class StickCtl(val left: Boolean, override val cx: Float, override val cy: Float, override val r: Float, override val rot: Float = 0f) : Ctl
internal data class DpadCtl(override val cx: Float, override val cy: Float, override val r: Float, override val rot: Float = 0f) : Ctl

/** Stable name of a control, used as the key in saved layouts. Unique within one layout. */
internal val Ctl.id: String
  get() = when (this) {
    is BtnCtl -> label
    is TrigCtl -> label
    is StickCtl -> if (left) "LS" else "RS"
    is DpadCtl -> "DPAD"
  }

internal fun controlIdsFor(layout: ControllerLayout): Set<String> = controlsFor(layout).map { it.id }.toSet()

private fun Ctl.placed(cx: Float, cy: Float, r: Float, rot: Float): Ctl =
    when (this) {
      is BtnCtl -> copy(cx = cx, cy = cy, r = r, rot = rot)
      is TrigCtl -> copy(cx = cx, cy = cy, r = r, rot = rot)
      is StickCtl -> copy(cx = cx, cy = cy, r = r, rot = rot)
      is DpadCtl -> copy(cx = cx, cy = cy, r = r, rot = rot)
    }

/** Applies a saved layout on top of the default one; controls it doesn't mention stay where they are. */
internal fun applyOverrides(base: List<Ctl>, overrides: Map<String, ControlOverride>): List<Ctl> =
    base.map { c ->
      val o = overrides[c.id]?.clamped() ?: return@map c
      c.placed(o.cx, o.cy, c.r * o.scale, o.rotationDeg)
    }

/** Left-handed mode: flip every control across the vertical centre line (rotation flips with it). */
internal fun mirrorControls(controls: List<Ctl>): List<Ctl> =
    controls.map { it.placed(1f - it.cx, it.cy, it.r, -it.rot) }

/** The override that reproduces a control's default look; the starting point for edits. */
internal fun defaultOverrideFor(layout: ControllerLayout, id: String): ControlOverride? =
    controlsFor(layout).firstOrNull { it.id == id }?.let { ControlOverride(it.cx, it.cy) }

/** Rotates a touch offset into a control's own frame (a d-pad turned 90 degrees swaps its arms). */
internal fun rotateIntoControl(v: Offset, rotDeg: Float): Offset {
  if (rotDeg == 0f) return v
  val t = Math.toRadians(rotDeg.toDouble())
  val c = kotlin.math.cos(t).toFloat()
  val s = kotlin.math.sin(t).toFloat()
  return Offset(v.x * c + v.y * s, -v.x * s + v.y * c)
}

private val ColA = Color(0xFF52B043)
private val ColB = Color(0xFFD9392B)
private val ColX = Color(0xFF2F7FD8)
private val ColY = Color(0xFFE8B21E)
private val Neutral = Color(0xFF8A9199)

/** Control layout per console generation; also what the unit tests check for completeness. */
internal fun controlsFor(layout: ControllerLayout): List<Ctl> {
  val face = listOf(
      BtnCtl("Y", XButtons.Y, ColY, 0.86f, 0.36f, 0.085f),
      BtnCtl("X", XButtons.X, ColX, 0.78f, 0.51f, 0.085f),
      BtnCtl("B", XButtons.B, ColB, 0.94f, 0.51f, 0.085f),
      BtnCtl("A", XButtons.A, ColA, 0.86f, 0.66f, 0.085f),
  )
  return when (layout) {
    ControllerLayout.XBOX_360 ->
        face + listOf(
            StickCtl(true, 0.14f, 0.46f, 0.16f), StickCtl(false, 0.66f, 0.74f, 0.17f),
            DpadCtl(0.34f, 0.74f, 0.17f),
            TrigCtl("LT", true, 0.08f, 0.19f, 0.07f), BtnCtl("LB", XButtons.LEFT_SHOULDER, Neutral, 0.20f, 0.19f, 0.07f),
            BtnCtl("RB", XButtons.RIGHT_SHOULDER, Neutral, 0.80f, 0.19f, 0.07f), TrigCtl("RT", false, 0.92f, 0.19f, 0.07f),
            BtnCtl("BACK", XButtons.BACK, Neutral, 0.40f, 0.30f, 0.05f), BtnCtl("XB", XButtons.GUIDE, ColA, 0.50f, 0.24f, 0.06f),
            BtnCtl("START", XButtons.START, Neutral, 0.60f, 0.30f, 0.05f),
            BtnCtl("L3", XButtons.LEFT_THUMB, Neutral, 0.14f, 0.72f, 0.04f), BtnCtl("R3", XButtons.RIGHT_THUMB, Neutral, 0.54f, 0.84f, 0.04f),
        )
    // OG Xbox "S": analog face buttons, Black/White under them, Start/Back in the centre.
    ControllerLayout.OG_XBOX ->
        face.map { it.copy(cy = it.cy - 0.02f) } + listOf(
            StickCtl(true, 0.14f, 0.46f, 0.16f), StickCtl(false, 0.66f, 0.74f, 0.17f),
            DpadCtl(0.34f, 0.74f, 0.17f),
            TrigCtl("L", true, 0.08f, 0.19f, 0.07f), TrigCtl("R", false, 0.92f, 0.19f, 0.07f),
            BtnCtl("WHITE", XButtons.RIGHT_SHOULDER, Color(0xFFE6E6E6), 0.78f, 0.80f, 0.06f),
            BtnCtl("BLACK", XButtons.LEFT_SHOULDER, Color(0xFF2B2B2B), 0.92f, 0.80f, 0.06f),
            BtnCtl("BACK", XButtons.BACK, Neutral, 0.43f, 0.35f, 0.05f), BtnCtl("START", XButtons.START, Neutral, 0.57f, 0.35f, 0.05f),
            BtnCtl("L3", XButtons.LEFT_THUMB, Neutral, 0.14f, 0.72f, 0.04f), BtnCtl("R3", XButtons.RIGHT_THUMB, Neutral, 0.54f, 0.84f, 0.04f),
        )
  }
}

/** Pure mapping from what is held to a [ControllerState]; sticks come in as -1..1 (screen Y down). */
internal fun stateFor(
    held: Map<Ctl, Offset>,
    deadzone: Float,
): ControllerState {
  var s = ControllerState()
  for ((ctl, v) in held) {
    when (ctl) {
      is BtnCtl -> s = s.withButton(ctl.mask, true)
      is TrigCtl -> s = if (ctl.left) s.copy(leftTrigger = 255) else s.copy(rightTrigger = 255)
      is DpadCtl -> {
        val d = rotateIntoControl(v, ctl.rot)
        if (d.x < -0.35f) s = s.withButton(XButtons.DPAD_LEFT, true)
        if (d.x > 0.35f) s = s.withButton(XButtons.DPAD_RIGHT, true)
        if (d.y < -0.35f) s = s.withButton(XButtons.DPAD_UP, true)
        if (d.y > 0.35f) s = s.withButton(XButtons.DPAD_DOWN, true)
      }
      is StickCtl -> {
        val (x, y) = applyDeadzone(v.x, v.y, deadzone)
        s = if (ctl.left) s.copy(leftX = axisToShort(x), leftY = axisToShort(-y))
            else s.copy(rightX = axisToShort(x), rightY = axisToShort(-y))
      }
    }
  }
  return s
}

/**
 * Multitouch controller overlay. Each finger grabs the control it lands on and keeps it until lifted
 * (a stick follows the finger anywhere), so sliding off a button never leaves it stuck.
 */
@Composable
fun OnScreenController(
    layout: ControllerLayout,
    opacity: Float,
    scale: Float,
    mirrored: Boolean,
    haptics: Boolean,
    deadzone: Float,
    onState: (ControllerState) -> Unit,
    modifier: Modifier = Modifier,
    overrides: Map<String, ControlOverride> = emptyMap(),
    editing: Boolean = false,
    selectedId: String? = null,
    onSelect: (String) -> Unit = {},
    onMove: (id: String, cx: Float, cy: Float) -> Unit = { _, _, _ -> },
) {
  val controls = remember(layout, mirrored, overrides) {
    val placed = applyOverrides(controlsFor(layout), overrides)
    if (mirrored) mirrorControls(placed) else placed
  }
  val controlsNow by rememberUpdatedStateCompat(controls)
  val onSelectNow by rememberUpdatedStateCompat(onSelect)
  val onMoveNow by rememberUpdatedStateCompat(onMove)
  val mirroredNow by rememberUpdatedStateCompat(mirrored)
  var size by remember { mutableStateOf(IntSize.Zero) }
  var held by remember { mutableStateOf<Map<Ctl, Offset>>(emptyMap()) }
  androidx.compose.runtime.LaunchedEffect(editing) {
    if (editing) { held = emptyMap(); onState(ControllerState.NEUTRAL) }
  }
  val haptic = LocalHapticFeedback.current
  val measurer = rememberTextMeasurer()
  val deadzoneNow by rememberUpdatedStateCompat(deadzone)
  val hapticsNow by rememberUpdatedStateCompat(haptics)

  fun center(c: Ctl) = Offset(c.cx * size.width, c.cy * size.height)
  // Capped by width too so a narrow window can never make controls overlap.
  fun radius(c: Ctl) = c.r * minOf(size.height.toFloat(), size.width * 0.5f) * scale

  Box(
      modifier =
          modifier
              .fillMaxSize()
              .onSizeChanged { size = it }
              .then(if (!editing) Modifier else Modifier.pointerInput(Unit) {
                // Edit mode: a finger picks the control it lands on and drags it; nothing is sent to the console.
                awaitEachGesture {
                  val down = awaitFirstDown(requireUnconsumed = false)
                  val hit = controlsNow
                      .filter { hypot(down.position.x - center(it).x, down.position.y - center(it).y) <= radius(it) * 1.3f }
                      .minByOrNull { hypot(down.position.x - center(it).x, down.position.y - center(it).y) }
                  if (hit != null) {
                    onSelectNow(hit.id)
                    val grab = down.position - center(hit)
                    do {
                      val event = awaitPointerEventCompat()
                      val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                      if (ch.pressed && size.width > 0 && size.height > 0) {
                        val nx = ((ch.position.x - grab.x) / size.width).coerceIn(0f, 1f)
                        val ny = ((ch.position.y - grab.y) / size.height).coerceIn(0f, 1f)
                        // Saved positions are in the unmirrored frame.
                        onMoveNow(hit.id, if (mirroredNow) 1f - nx else nx, ny)
                        ch.consume()
                      }
                    } while (ch.pressed)
                  }
                }
              })
              .then(if (editing) Modifier else Modifier.pointerInput(controls, scale) {
                val assigned = HashMap<PointerId, Ctl>()
                awaitEachGesture {
                  assigned.clear()
                  do {
                    val event = awaitPointerEventCompat()
                    val next = HashMap<Ctl, Offset>()
                    var newlyPressed = false
                    for (change in event.changes) {
                      if (!change.pressed) { assigned.remove(change.id); continue }
                      if (change.id !in assigned) {
                        // Pick the nearest control whose circle contains the touch.
                        val hit = controls
                            .filter { hypot(change.position.x - center(it).x, change.position.y - center(it).y) <= radius(it) * 1.15f }
                            .minByOrNull { hypot(change.position.x - center(it).x, change.position.y - center(it).y) }
                        if (hit != null) { assigned[change.id] = hit; newlyPressed = true }
                      }
                      val ctl = assigned[change.id] ?: continue
                      val r = radius(ctl)
                      val d = change.position - center(ctl)
                      val len = hypot(d.x, d.y)
                      val norm = if (len > r) Offset(d.x / len, d.y / len) else Offset(d.x / r, d.y / r)
                      next[ctl] = norm
                      change.consume()
                    }
                    if (newlyPressed && hapticsNow) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    held = next
                    onState(stateFor(next, deadzoneNow))
                  } while (event.changes.any { it.pressed })
                  held = emptyMap()
                  onState(ControllerState.NEUTRAL)
                }
              })
  ) {
    Canvas(Modifier.fillMaxSize()) {
      val a = opacity
      controls.forEach { c ->
        val ctr = center(c)
        val rad = radius(c)
        val on = c in held
        rotate(c.rot, pivot = ctr) {
        when (c) {
          is StickCtl -> {
            drawCircle(Color.White.copy(alpha = 0.10f * a), rad, ctr)
            drawCircle(Color.White.copy(alpha = 0.55f * a), rad, ctr, style = Stroke(3f))
            val v = held[c] ?: Offset.Zero
            drawCircle(Color.White.copy(alpha = (if (on) 0.85f else 0.55f) * a), rad * 0.45f, ctr + v * (rad * 0.55f))
          }
          is DpadCtl -> {
            drawCircle(Color.White.copy(alpha = 0.10f * a), rad, ctr)
            val arm = rad * 0.34f
            // Four arms around a shared centre so translucent fills never double up.
            val arms = Color.White.copy(alpha = 0.45f * a)
            drawRect(arms, ctr - Offset(arm, rad * 0.9f), Size(arm * 2, rad * 0.9f - arm))
            drawRect(arms, ctr + Offset(-arm, arm), Size(arm * 2, rad * 0.9f - arm))
            drawRect(arms, ctr - Offset(rad * 0.9f, arm), Size(rad * 0.9f - arm, arm * 2))
            drawRect(arms, ctr + Offset(arm, -arm), Size(rad * 0.9f - arm, arm * 2))
            drawRect(arms, ctr - Offset(arm, arm), Size(arm * 2, arm * 2))
            val v = held[c]
            if (v != null) drawCircle(Color.White.copy(alpha = 0.9f * a), rad * 0.25f, ctr + v * (rad * 0.6f))
          }
          is BtnCtl -> {
            val fill = if (c.color == Neutral) Color.White.copy(alpha = 0.18f) else c.color.copy(alpha = 0.55f)
            drawCircle((if (on) Color.White.copy(alpha = 0.9f) else fill).copy(alpha = (if (on) 0.9f else 0.55f) * a), rad, ctr)
            drawCircle(Color.White.copy(alpha = 0.7f * a), rad, ctr, style = Stroke(2.5f))
            val tl = measurer.measure(c.label, TextStyle(color = Color.White.copy(alpha = a), fontSize = (rad / 2.6f / density).sp))
            drawText(tl, topLeft = ctr - Offset(tl.size.width / 2f, tl.size.height / 2f))
          }
          is TrigCtl -> {
            drawRoundRect(
                (if (on) Color.White.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.18f)).copy(alpha = (if (on) 0.9f else 0.35f) * a),
                topLeft = ctr - Offset(rad * 1.3f, rad * 0.8f), size = Size(rad * 2.6f, rad * 1.6f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(rad * 0.5f))
            val tl = measurer.measure(c.label, TextStyle(color = Color.White.copy(alpha = a), fontSize = (rad / 2.4f / density).sp))
            drawText(tl, topLeft = ctr - Offset(tl.size.width / 2f, tl.size.height / 2f))
          }
        }
        }
        if (editing) {
          val picked = c.id == selectedId
          drawCircle(
              if (picked) Color(0xFFFFD54F) else Color.White.copy(alpha = 0.35f),
              rad * 1.18f, ctr, style = Stroke(if (picked) 5f else 2f))
        }
      }
    }
  }
}

@Composable
private fun <T> rememberUpdatedStateCompat(value: T) =
    androidx.compose.runtime.rememberUpdatedState(value)

private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.awaitPointerEventCompat() =
    awaitPointerEvent()

/** Button masks present in a layout; exposed for tests that check each layout is complete. */
internal fun controlMasksForTest(layout: ControllerLayout): Set<Int> =
    controlsFor(layout).filterIsInstance<BtnCtl>().map { it.mask }.toSet()
