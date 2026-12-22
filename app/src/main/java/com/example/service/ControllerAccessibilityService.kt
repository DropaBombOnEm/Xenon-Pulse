package com.example.service

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityEvent
import com.example.XenonPulseApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Optional: lets gamepad input reach the console while another app is on
 * screen, where Android would not deliver it to Xenon Pulse. Buttons arrive as key events; the
 * D-pad hat, sticks and triggers arrive as joystick motion events (Android 14+). It only reads
 * game controllers, and only while a controller link is open; everything else passes through
 * untouched. It never reads screen content (no accessibility events are requested).
 */
class ControllerAccessibilityService : AccessibilityService() {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

  private val hub
    get() = (applicationContext as? XenonPulseApp)?.container?.controllerHub

  override fun onServiceConnected() {
    super.onServiceConnected()
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
    val hub = hub ?: return
    // Motion sources claimed here are withheld from the rest of the system, so claim the joystick
    // only while a link is open; otherwise the pad keeps navigating the phone as usual.
    scope.launch {
      hub.open.collect { open ->
        val info = serviceInfo ?: return@collect
        info.motionEventSources = if (open) InputDevice.SOURCE_JOYSTICK else 0
        serviceInfo = info
      }
    }
  }

  override fun onDestroy() {
    scope.cancel()
    super.onDestroy()
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

  override fun onInterrupt() = Unit

  override fun onKeyEvent(event: KeyEvent): Boolean = hub?.onServiceKeyEvent(event) ?: false

  override fun onMotionEvent(event: MotionEvent) {
    hub?.onMotionEvent(event)
  }
}
