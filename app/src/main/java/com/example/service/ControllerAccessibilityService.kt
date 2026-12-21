package com.example.service

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.example.XenonPulseApp

/**
 * Optional: lets gamepad buttons reach the console while another app (or the lock screen) is on
 * screen, where Android would not deliver them to Xenon Pulse. It only reads key events from game
 * controllers, and only while a controller link is open; everything else passes through untouched.
 * It never reads screen content (no accessibility events are requested).
 */
class ControllerAccessibilityService : AccessibilityService() {
  override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

  override fun onInterrupt() = Unit

  override fun onKeyEvent(event: KeyEvent): Boolean {
    val hub = (applicationContext as? XenonPulseApp)?.container?.controllerHub ?: return false
    return hub.onServiceKeyEvent(event)
  }
}
