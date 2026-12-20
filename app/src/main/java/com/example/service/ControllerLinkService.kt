package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

/**
 * Keeps the remote-input link to the console alive while Xenon Pulse is not on screen (see
 * ControllerHub.pin). A foreground service keeps the process out of the freezer; the Wi-Fi lock stops
 * the radio napping between packets.
 */
class ControllerLinkService : Service() {
  private var wifiLock: WifiManager.WifiLock? = null

  override fun onCreate() {
    super.onCreate()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val channel = NotificationChannel(CHANNEL_ID, "Controller link", NotificationManager.IMPORTANCE_LOW)
          .apply {
            description = "Keeps the connection to your console's input plugin open."
            setShowBadge(false)
          }
      getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }
    val type =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
    ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
    wifiLock =
        runCatching {
              val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
              wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "XenonPulse:controller").apply {
                setReferenceCounted(false)
                acquire()
              }
            }
            .getOrNull()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

  override fun onDestroy() {
    runCatching { wifiLock?.release() }
    wifiLock = null
    super.onDestroy()
  }

  override fun onBind(intent: Intent?): IBinder? = null

  private fun notification(): Notification =
      NotificationCompat.Builder(this, CHANNEL_ID)
          .setSmallIcon(R.drawable.ic_xbox_logo)
          .setContentTitle(getString(R.string.app_name))
          .setContentText("Controller link active")
          .setOngoing(true)
          .setSilent(true)
          .setPriority(NotificationCompat.PRIORITY_LOW)
          .setContentIntent(
              PendingIntent.getActivity(
                  this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE))
          .build()

  companion object {
    private const val CHANNEL_ID = "controller_link"
    private const val NOTIFICATION_ID = 43

    fun start(context: Context) {
      runCatching { ContextCompat.startForegroundService(context, Intent(context, ControllerLinkService::class.java)) }
    }

    fun stop(context: Context) {
      runCatching { context.stopService(Intent(context, ControllerLinkService::class.java)) }
    }
  }
}
