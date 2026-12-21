package com.example

import androidx.compose.ui.geometry.Offset
import com.example.input.ControlOverride
import com.example.input.ControllerLayout
import com.example.input.ControllerPreset
import com.example.input.ControllerPresetCodec
import com.example.input.XButtons
import com.example.ui.components.DpadCtl
import com.example.ui.components.applyOverrides
import com.example.ui.components.controlIdsFor
import com.example.ui.components.controlsFor
import com.example.ui.components.id
import com.example.ui.components.mirrorControls
import com.example.ui.components.stateFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllerPresetTest {
  private val layout = ControllerLayout.XBOX_360

  @Test
  fun controlIdsAreUniquePerLayout() {
    for (l in ControllerLayout.entries) {
      val ids = controlsFor(l).map { it.id }
      assertEquals("$l has duplicate ids", ids.size, ids.toSet().size)
    }
  }

  @Test
  fun overridesMoveScaleAndRotate() {
    val base = controlsFor(layout)
    val a = base.first { it.id == "A" }
    val placed = applyOverrides(base, mapOf("A" to ControlOverride(0.3f, 0.4f, 2f, 45f))).first { it.id == "A" }
    assertEquals(0.3f, placed.cx, 0.0001f)
    assertEquals(0.4f, placed.cy, 0.0001f)
    assertEquals(a.r * 2f, placed.r, 0.0001f)
    assertEquals(45f, placed.rot, 0.0001f)
    // Controls without an override are untouched.
    assertEquals(base.first { it.id == "B" }, applyOverrides(base, mapOf("A" to ControlOverride(0.3f, 0.4f))).first { it.id == "B" })
  }

  @Test
  fun mirroringFlipsPositionAndRotation() {
    val m = mirrorControls(applyOverrides(controlsFor(layout), mapOf("A" to ControlOverride(0.25f, 0.5f, 1f, 30f)))).first { it.id == "A" }
    assertEquals(0.75f, m.cx, 0.0001f)
    assertEquals(-30f, m.rot, 0.0001f)
  }

  @Test
  fun codecRoundTripsClampsAndDropsUnknownIds() {
    val ids = controlIdsFor(layout)
    val text = ControllerPresetCodec.encode(listOf(ControllerPreset("Mine", mapOf("A" to ControlOverride(0.1f, 0.2f, 1.5f, 90f)))))
    assertEquals(ControllerPreset("Mine", mapOf("A" to ControlOverride(0.1f, 0.2f, 1.5f, 90f))), ControllerPresetCodec.decode(text, ids).single())

    val bad = "Wild\tA=5,-3,9,400\tNOPE=0.5,0.5,1,0\tB=oops\nDefault\tA=0.5,0.5,1,0\n\n"
    val decoded = ControllerPresetCodec.decode(bad, ids).single()
    assertEquals("Wild", decoded.name)
    assertEquals(setOf("A"), decoded.overrides.keys)
    assertEquals(ControlOverride(1f, 0f, 2f, 180f), decoded.overrides.getValue("A"))
  }

  @Test
  fun defaultPresetIsNeverStored() {
    assertEquals("", ControllerPresetCodec.encode(listOf(ControllerPreset.Default)))
    assertTrue(ControllerPreset.Default.isDefault)
  }

  @Test
  fun nameValidation() {
    assertNull(ControllerPreset.nameProblem("Thumbs", listOf("Other")))
    assertNotNull(ControllerPreset.nameProblem("  ", emptyList()))
    assertNotNull(ControllerPreset.nameProblem("default", emptyList()))
    assertNotNull(ControllerPreset.nameProblem("thumbs", listOf("Thumbs")))
    assertNotNull(ControllerPreset.nameProblem("x".repeat(25), emptyList()))
  }

  @Test
  fun rotatedDpadStillMapsDirections() {
    // Turned 90 degrees clockwise, the control's "up" arm points to the screen's right.
    val dpad = DpadCtl(0.5f, 0.5f, 0.1f, rot = 90f)
    val right = stateFor(mapOf(dpad to Offset(1f, 0f)), 0.1f)
    assertTrue(right.buttons and XButtons.DPAD_UP != 0)
    assertEquals(0, right.buttons and XButtons.DPAD_RIGHT)
    val plain = stateFor(mapOf(DpadCtl(0.5f, 0.5f, 0.1f) to Offset(1f, 0f)), 0.1f)
    assertTrue(plain.buttons and XButtons.DPAD_RIGHT != 0)
  }
}

class PadRemapTest {
  private val a = android.view.KeyEvent.KEYCODE_BUTTON_A
  private val b = android.view.KeyEvent.KEYCODE_BUTTON_B

  @Test
  fun standardLayoutWhenNothingIsMapped() {
    assertEquals(com.example.input.XTarget.A, com.example.input.PadRemap.effectiveTarget(emptyMap(), a))
    assertNull(com.example.input.PadRemap.effectiveTarget(emptyMap(), android.view.KeyEvent.KEYCODE_BUTTON_C))
    assertEquals(a, com.example.input.PadRemap.physicalFor(emptyMap(), com.example.input.XTarget.A))
  }

  @Test
  fun assigningSwapsSoEveryControlStaysReachable() {
    val m = com.example.input.PadRemap.assign(emptyMap(), b, com.example.input.XTarget.A)
    assertEquals(com.example.input.XTarget.A, com.example.input.PadRemap.effectiveTarget(m, b))
    assertEquals(com.example.input.XTarget.B, com.example.input.PadRemap.effectiveTarget(m, a))
    assertEquals(b, com.example.input.PadRemap.physicalFor(m, com.example.input.XTarget.A))
    // Assigning back to the standard layout leaves no stored overrides.
    assertTrue(com.example.input.PadRemap.assign(m, b, com.example.input.XTarget.B).isEmpty())
  }

  @Test
  fun anExtraKeyCanBeBoundAndDisabled() {
    val c = android.view.KeyEvent.KEYCODE_BUTTON_C
    val m = com.example.input.PadRemap.assign(emptyMap(), c, com.example.input.XTarget.Y)
    assertEquals(com.example.input.XTarget.Y, com.example.input.PadRemap.effectiveTarget(m, c))
    val off = com.example.input.PadRemap.assign(emptyMap(), a, com.example.input.XTarget.NONE)
    assertEquals(com.example.input.XTarget.NONE, com.example.input.PadRemap.effectiveTarget(off, a))
  }

  @Test
  fun storageRoundTrips() {
    val maps = mapOf("pad|1" to mapOf(b to com.example.input.XTarget.A, a to com.example.input.XTarget.B))
    assertEquals(maps, com.example.input.PadRemap.decode(com.example.input.PadRemap.encode(maps)))
    assertTrue(com.example.input.PadRemap.decode(setOf("garbage", "p|x|A", "p|1|NOPE")).isEmpty())
  }

  @Test
  fun buttonsAndTriggersNeverCrossOver() {
    val l2 = android.view.KeyEvent.KEYCODE_BUTTON_L2
    val r2 = android.view.KeyEvent.KEYCODE_BUTTON_R2
    assertTrue(com.example.input.PadRemap.assign(emptyMap(), a, com.example.input.XTarget.LT).isEmpty())
    assertTrue(com.example.input.PadRemap.assign(emptyMap(), l2, com.example.input.XTarget.A).isEmpty())
    val swapped = com.example.input.PadRemap.assign(emptyMap(), l2, com.example.input.XTarget.RT)
    assertEquals(com.example.input.XTarget.RT, com.example.input.PadRemap.effectiveTarget(swapped, l2))
    assertEquals(com.example.input.XTarget.LT, com.example.input.PadRemap.effectiveTarget(swapped, r2))
    // Entries saved by an earlier version that crossed over are dropped.
    assertTrue(com.example.input.PadRemap.decode(setOf("p|$a|LT", "p|$l2|A")).isEmpty())
  }

  @Test
  fun bumpersSwapWithOtherButtons() {
    val l1 = android.view.KeyEvent.KEYCODE_BUTTON_L1
    val m = com.example.input.PadRemap.assign(emptyMap(), a, com.example.input.XTarget.LB)
    assertEquals(com.example.input.XTarget.LB, com.example.input.PadRemap.effectiveTarget(m, a))
    assertEquals(com.example.input.XTarget.A, com.example.input.PadRemap.effectiveTarget(m, l1))
  }

  private fun st(buttons: Int = 0, lt: Int = 0, rt: Int = 0, lx: Int = 0, ly: Int = 0, rx: Int = 0, ry: Int = 0) =
      com.example.input.ControllerState(buttons, lt, rt, lx, ly, rx, ry)

  @Test
  fun analogOptionsSwapAndInvert() {
    val s = st(lx = 100, ly = 200, rx = 300, ry = 400, lt = 10, rt = 20)
    val swapped = com.example.input.PadAnalog(swapSticks = true, swapTriggers = true).apply(s)
    assertEquals(listOf(300, 400, 100, 200), listOf(swapped.leftX, swapped.leftY, swapped.rightX, swapped.rightY))
    assertEquals(20 to 10, swapped.leftTrigger to swapped.rightTrigger)
    val inv = com.example.input.PadAnalog(invertLeftY = true, invertRightX = true).apply(s)
    assertEquals(listOf(100, -200, -300, 400), listOf(inv.leftX, inv.leftY, inv.rightX, inv.rightY))
    assertEquals(s, com.example.input.PadAnalog().apply(s))
  }

  @Test
  fun bumpersAndTriggersTradeRoles() {
    val lb = com.example.input.XButtons.LEFT_SHOULDER
    val rb = com.example.input.XButtons.RIGHT_SHOULDER
    val o = com.example.input.PadAnalog(swapBumpersTriggers = true)
    val r = o.apply(st(buttons = lb, rt = 255))
    assertEquals(255, r.leftTrigger)
    assertEquals(0, r.rightTrigger)
    assertEquals(rb, r.buttons and (lb or rb))
    // A light trigger pull doesn't count as a bumper.
    assertEquals(0, o.apply(st(lt = 100)).buttons and lb)
    // Triggers are exchanged first, then bumpers and triggers trade.
    val both = com.example.input.PadAnalog(swapTriggers = true, swapBumpersTriggers = true).apply(st(rt = 255))
    assertEquals(lb, both.buttons and (lb or rb))
  }

  @Test
  fun analogStorageRoundTrips() {
    val all = mapOf("pad|1" to com.example.input.PadAnalog(swapSticks = true, swapBumpersTriggers = true), "default" to com.example.input.PadAnalog())
    val back = com.example.input.PadAnalog.decode(com.example.input.PadAnalog.encode(all))
    assertEquals(mapOf("pad|1" to com.example.input.PadAnalog(swapSticks = true, swapBumpersTriggers = true)), back)
    // Older six-flag entries still load; garbage doesn't.
    assertEquals(com.example.input.PadAnalog(swapSticks = true), com.example.input.PadAnalog.decode(setOf("p|100000"))["p"])
    assertTrue(com.example.input.PadAnalog.decode(setOf("p|12", "|1000000", "p|1010")).isEmpty())
  }
}
