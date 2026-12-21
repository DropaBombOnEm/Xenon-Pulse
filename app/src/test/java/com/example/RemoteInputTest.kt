package com.example

import com.example.input.ControllerHub
import com.example.input.ControllerLayout
import com.example.input.ControllerPacket
import com.example.input.ControllerState
import com.example.input.XButtons
import com.example.input.applyDeadzone
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteInputTest {
  private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

  private val sample =
      ControllerState(buttons = XButtons.A or XButtons.DPAD_UP, leftTrigger = 200, rightTrigger = 255,
          leftX = -32768, leftY = 32767, rightX = 100, rightY = -100)

  @Test
  fun sendDecision() {
    val c = com.example.input.RemoteInputClient
    assertTrue(c.shouldSend(changed = true, repeatsLeft = 0, sinceLastMs = 0))
    assertTrue(c.shouldSend(changed = false, repeatsLeft = 2, sinceLastMs = 15))
    assertTrue(!c.shouldSend(changed = false, repeatsLeft = 0, sinceLastMs = 99))
    assertTrue(c.shouldSend(changed = false, repeatsLeft = 0, sinceLastMs = 100))
  }

  @Test
  fun encodesGoldenPacketMatchingPythonServer() {
    // Produced by tools/mock-console/xpad_mock_server.py's struct/HMAC code with secret "hunter2".
    val expected = hex("5850414401000001070000000110c8ff0080ff7f64009cff58b7e51cffbb488e")
    assertArrayEquals(expected, ControllerPacket.encode(ControllerPacket.TYPE_STATE, 0, 7, sample, "hunter2"))
  }

  @Test
  fun guidePacketMatchesPythonSender() {
    // tools/mock-console/send_guide.py's packet for player 1, seq 5, secret "hunter2".
    val expected = hex("585041440103010105000000000000000000000000000000d2ad22a0b39e9396")
    assertArrayEquals(expected, ControllerPacket.encode(ControllerPacket.TYPE_GUIDE, 1, 5, ControllerState.NEUTRAL, "hunter2"))
  }

  @Test
  fun builtInKeyMatchesPluginAndPython() {
    assertEquals("xenon-pulse-remote-v1", ControllerPacket.DEFAULT_SECRET)
    // Guide packet, player 0, seq 9, signed with the built-in key by tools/mock-console (and the plugin's default).
    val expected = hex("585041440103000109000000000000000000000000000000796eef2f632cb067")
    assertArrayEquals(expected, ControllerPacket.encode(ControllerPacket.TYPE_GUIDE, 0, 9, ControllerState.NEUTRAL, ControllerPacket.DEFAULT_SECRET))
  }

  @Test
  fun roundTripAndAuth() {
    val bytes = ControllerPacket.encode(ControllerPacket.TYPE_STATE, 2, 99, sample, "k")
    val d = ControllerPacket.decode(bytes, secret = "k")!!
    assertEquals(sample, d.state); assertEquals(2, d.player); assertEquals(99L, d.seq); assertTrue(d.authenticated)
    assertNull(ControllerPacket.decode(bytes, secret = "wrong"))
    bytes[12] = 0
    assertNull(ControllerPacket.decode(bytes, secret = "k"))
  }

  @Test
  fun rejectsGarbage() {
    assertNull(ControllerPacket.decode(ByteArray(10)))
    assertNull(ControllerPacket.decode(ByteArray(32)))
  }

  @Test
  fun deadzoneAndMerge() {
    assertEquals(0f to 0f, applyDeadzone(0.05f, 0.05f, 0.12f))
    val (x, _) = applyDeadzone(1f, 0f, 0.2f)
    assertEquals(1f, x, 0.001f)
    val m = ControllerHub.merge(
        ControllerState(buttons = XButtons.A, leftTrigger = 10, leftX = 100),
        ControllerState(buttons = XButtons.B, leftTrigger = 90, leftX = 20000))
    assertEquals(XButtons.A or XButtons.B, m.buttons); assertEquals(90, m.leftTrigger); assertEquals(20000, m.leftX)
  }

  @Test
  fun everyLayoutHasAllCoreControls() {
    for (layout in ControllerLayout.entries) {
      val masks = com.example.ui.components.controlMasksForTest(layout)
      for (m in listOf(XButtons.A, XButtons.B, XButtons.X, XButtons.Y, XButtons.START, XButtons.BACK,
          XButtons.LEFT_SHOULDER, XButtons.RIGHT_SHOULDER)) {
        assertTrue("$layout missing $m", m in masks)
      }
    }
  }

  @Test
  fun rumblePacketCarriesBothMotorSpeeds() {
    // As the plugin writes it: type 4, player 2, left 0xC000 at byte 12, right 0x8000 at byte 16, little-endian, unsigned.
    val p = ControllerPacket.encode(ControllerPacket.TYPE_RUMBLE, 2, 7, ControllerState(), "")
    p[12] = 0x00; p[13] = 0xC0.toByte()
    p[16] = 0x00; p[17] = 0x80.toByte()
    val d = ControllerPacket.decode(p, p.size, "")!!
    assertEquals(ControllerPacket.TYPE_RUMBLE, d.type)
    assertEquals(2, d.player)
    assertEquals(0xC000, d.state.buttons and 0xFFFF)
    assertEquals(0x8000, d.state.leftX and 0xFFFF)
  }

  private fun axesOf(vararg a: Int): com.example.input.PadAxes = com.example.input.PadAxes.choose { it in a.toSet() }

  @Test
  fun wiredXbox360PadKeepsRightStickOnRxRyAndTriggersOnZ() {
    val m = android.view.MotionEvent::class.java
    val p = axesOf(m.getField("AXIS_X").getInt(null), m.getField("AXIS_Y").getInt(null),
        m.getField("AXIS_Z").getInt(null), m.getField("AXIS_RZ").getInt(null), m.getField("AXIS_RX").getInt(null), m.getField("AXIS_RY").getInt(null))
    assertEquals(android.view.MotionEvent.AXIS_RX, p.rightX)
    assertEquals(android.view.MotionEvent.AXIS_RY, p.rightY)
    assertEquals(android.view.MotionEvent.AXIS_Z, p.leftTrigger)
    assertEquals(android.view.MotionEvent.AXIS_RZ, p.rightTrigger)
  }

  @Test
  fun bluetoothXboxPadKeepsRightStickOnZRzAndTriggersOnTriggerAxes() {
    val p = axesOf(android.view.MotionEvent.AXIS_X, android.view.MotionEvent.AXIS_Y, android.view.MotionEvent.AXIS_Z,
        android.view.MotionEvent.AXIS_RZ, android.view.MotionEvent.AXIS_LTRIGGER, android.view.MotionEvent.AXIS_RTRIGGER)
    assertEquals(android.view.MotionEvent.AXIS_Z, p.rightX)
    assertEquals(android.view.MotionEvent.AXIS_RZ, p.rightY)
    assertEquals(android.view.MotionEvent.AXIS_LTRIGGER, p.leftTrigger)
  }

  @Test
  fun genericPadWithBrakeAndGas() {
    val p = axesOf(android.view.MotionEvent.AXIS_X, android.view.MotionEvent.AXIS_Y, android.view.MotionEvent.AXIS_RX,
        android.view.MotionEvent.AXIS_RY, android.view.MotionEvent.AXIS_BRAKE, android.view.MotionEvent.AXIS_GAS)
    assertEquals(android.view.MotionEvent.AXIS_RX, p.rightX)
    assertEquals(android.view.MotionEvent.AXIS_BRAKE, p.leftTrigger)
    assertEquals(android.view.MotionEvent.AXIS_GAS, p.rightTrigger)
  }
}
