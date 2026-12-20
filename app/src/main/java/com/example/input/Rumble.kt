package com.example.input

import android.content.Context
import android.os.Build
import android.os.CombinedVibration
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.InputDevice

/**
 * Plays the console's rumble on the phone: on the gamepad assigned to that player when it has motors, otherwise (for the
 * touch controller's player) on the phone itself. Speeds are the Xbox 360's 0..65535 per motor. The console resends every
 * 200 ms while a motor runs, so each call plays a short effect that the next one replaces.
 */
class Rumble(context: Context) {
  private val appContext = context.applicationContext

  private fun amp(speed: Int): Int = (speed.coerceIn(0, 65535) * 255 / 65535)

  private fun effect(amplitude: Int): VibrationEffect? =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) VibrationEffect.createOneShot(EFFECT_MS, amplitude.coerceIn(1, 255)) else null

  /** Returns true if the device has motors (whether or not they were started). */
  fun pad(deviceId: Int, left: Int, right: Int): Boolean {
    val dev = InputDevice.getDevice(deviceId) ?: return false
    return runCatching {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = dev.vibratorManager
            val ids = vm.vibratorIds
            if (ids.isEmpty()) return@runCatching false
            val l = amp(left)
            val r = amp(right)
            if (l == 0 && r == 0) {
              vm.cancel()
              return@runCatching true
            }
            val combined = CombinedVibration.startParallel()
            if (ids.size >= 2) {
              if (l > 0) effect(l)?.let { combined.addVibrator(ids[0], it) }
              if (r > 0) effect(r)?.let { combined.addVibrator(ids[1], it) }
            } else {
              effect(maxOf(l, r))?.let { combined.addVibrator(ids[0], it) }
            }
            vm.vibrate(combined.combine())
            true
          } else {
            @Suppress("DEPRECATION") val v = dev.vibrator
            if (!v.hasVibrator()) return@runCatching false
            play(v, maxOf(amp(left), amp(right)))
            true
          }
        }
        .getOrDefault(false)
  }

  fun phone(left: Int, right: Int) {
    runCatching {
      val v: Vibrator =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) appContext.getSystemService(VibratorManager::class.java).defaultVibrator
          else @Suppress("DEPRECATION") (appContext.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
      play(v, maxOf(amp(left), amp(right)))
    }
  }

  private fun play(v: Vibrator, amplitude: Int) {
    if (amplitude == 0) {
      v.cancel()
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      v.vibrate(effect(amplitude))
    } else {
      @Suppress("DEPRECATION") v.vibrate(EFFECT_MS)
    }
  }

  private companion object {
    const val EFFECT_MS = 400L
  }
}
