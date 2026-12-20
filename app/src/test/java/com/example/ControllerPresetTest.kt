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
