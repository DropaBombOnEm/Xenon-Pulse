package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.pm.ServiceInfo
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

/**
 * Keeps the polling loop alive when Xenon Pulse is not on screen.
 *
 * A backgrounded app is a *cached* process: Android is free to freeze it and Doze suspends its
 * network, so a plain ViewModel loop stops answering within a minute of the screen going off and the
 * next poll surfaces as "disconnected". A foreground service keeps the process out of the freezer and
 * a high-performance Wi-Fi lock stops the radio from napping between polls.
 */
class MonitorService : Service() {

  private var wifiLock: WifiManager.WifiLock? = null

  override fun onCreate() {
    super.onCreate()
    createChannel()
    val type =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
          ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
          0
        }
    ServiceCompat.startForeground(
        this,
        NOTIFICATION_ID,
        notification(getString(R.string.app_name)),
        type,
    )
    wifiLock =
        runCatching {
              val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
              wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, LOCK_TAG).apply {
                setReferenceCounted(false)
                acquire()
              }
            }
            .getOrNull()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    intent?.getStringExtra(EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let { text ->
      runCatching { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification(text)) }
    }
    return START_STICKY
  }

  override fun onDestroy() {
    runCatching { wifiLock?.release() }
    wifiLock = null
    super.onDestroy()
  }

  override fun onBind(intent: Intent?): IBinder? = null

  private fun createChannel() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val channel =
        NotificationChannel(CHANNEL_ID, "Console monitoring", NotificationManager.IMPORTANCE_LOW)
            .apply {
              description = "Keeps polling your console while Xenon Pulse is in the background."
              setShowBadge(false)
            }
    getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
  }

  private fun notification(text: String): Notification {
    val builder =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_xbox_logo)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent())
    // OEM battery managers (ColorOS, MIUI) still kill services unless the app is exempt.
    batterySettingsIntent()?.let { builder.addAction(0, "Allow background", it) }
    return builder.build()
  }

  private fun openAppIntent(): PendingIntent =
      PendingIntent.getActivity(
          this,
          0,
          Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
          PendingIntent.FLAG_IMMUTABLE,
      )

  private fun batterySettingsIntent(): PendingIntent? {
    val power = getSystemService(PowerManager::class.java) ?: return null
    if (power.isIgnoringBatteryOptimizations(packageName)) return null
    val intent =
        Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName"),
        )
    return PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_IMMUTABLE)
  }

  companion object {
    private const val CHANNEL_ID = "console_monitor"
    private const val NOTIFICATION_ID = 42
    private const val LOCK_TAG = "XenonPulse:monitor"
    private const val EXTRA_TEXT = "extra_text"

    fun start(context: Context, text: String) {
      val intent = Intent(context, MonitorService::class.java).putExtra(EXTRA_TEXT, text)
      runCatching { ContextCompat.startForegroundService(context, intent) }
    }

    fun stop(context: Context) {
      runCatching { context.stopService(Intent(context, MonitorService::class.java)) }
    }
  }
}
