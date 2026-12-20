package com.example.data.discord

import android.app.Activity
import android.util.Log
import com.example.data.ArtworkResolver
import com.example.data.local.DiscordCardText
import com.example.data.local.DiscordImageMode
import com.example.data.local.DiscordSettings
import com.example.model.GamePlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the app publishes to Discord, and when.
 *
 * Discord renders the elapsed bar from the timestamps it is given, so a session only needs to be
 * sent once per title. A title must stay put for [STABLE_MS] before it is announced, and identical
 * state is never re-sent. The worker is only (re)started when a *complete* application id changes,
 * so typing an id digit by digit cannot thrash it.
 */
object DiscordPresence {
    private const val STABLE_MS = 5_000L
    private const val HEARTBEAT_MS = 90_000L
    private const val TAG = "DiscordPresence"

    @Volatile private var settings = DiscordSettings()
    @Volatile private var started = false
    @Volatile private var runningAppId = 0L
    @Volatile private var runningTarget = ""
    @Volatile private var sessionStartMs = 0L
    @Volatile private var timerTitleId: String? = null
    @Volatile private var pendingKey: String? = null
    @Volatile private var pendingSinceMs = 0L
    @Volatile private var sentKey: String? = null
    @Volatile private var sentAtMs = 0L

    fun attach(activity: Activity) {
        DiscordNative.attach(activity)
        Log.i(
            TAG,
            "attach: available=${DiscordNative.isAvailable} configured=${settings.isConfigured} " +
                "appIdLen=${settings.applicationId.length}",
        )
        // Settings may have arrived before the Activity existed; start once the SDK is loadable.
        if (settings.isConfigured) applySettings(settings)
    }

    /**
     * Re-applies the last known settings. Called when the app returns to the foreground: the SDK can
     * only start once an Activity is attached, and a process that was killed in the background comes
     * back with `started = false` even though the settings are still valid.
     */
    fun retryStart() {
        if (settings.isConfigured) applySettings(settings)
    }

    /** Called whenever settings change: starts, restarts or tears down the worker. */
    @Synchronized
    fun applySettings(next: DiscordSettings) {
        settings = next

        if (!next.enabled || !next.hasValidApplicationId) {
            if (started) {
                runCatching { DiscordNative.nativeClear() }
                runCatching { DiscordNative.nativeStop() }
            }
            started = false
            runningAppId = 0L
            pendingKey = null
            sentKey = null
            sentAtMs = 0L
            DiscordNative.report(DiscordStatus.Off)
            return
        }

        // The JNI library only exists once an Activity has attached; report and wait otherwise.
        if (!DiscordNative.isAvailable) {
            Log.i(TAG, "SDK not available yet; waiting for attach()")
            DiscordNative.report(DiscordStatus.Unavailable)
            return
        }

        val id = next.effectiveApplicationId.toLongOrNull() ?: return
        // Point the SDK at the chosen client before it connects: the choice is cached on connect.
        val target = next.clientPackage.trim()
        if (target.isNotEmpty() && DiscordClients.applyTarget(target)) {
            Log.i(TAG, "target client package='$target'")
        }
        if (!started || runningAppId != id || runningTarget != target) {
            DiscordNative.nativeStart(id)
            started = true
            runningAppId = id
            runningTarget = target
            pendingKey = null
            sentKey = null
            sentAtMs = 0L
            sessionStartMs = System.currentTimeMillis()
            DiscordNative.report(DiscordStatus.Ready)
        }
    }

    /**
     * A game is running. [boxartUrl] is handed to Discord, which fetches it itself (no upload,
     * no proxy).
     */
    suspend fun onGamePlaying(
        titleId: String,
        title: String,
        platform: GamePlatform,
        consoleIp: String,
        protocolLabel: String,
        boxartUrl: String?,
        igdbUrl: String? = null,
        gamertag: String? = null,
        gamerscore: Int? = null,
        viaXeFu: Boolean = false,
    ) {
        val current = settings
        if (!current.isConfigured || !started) return

        // Resolve artwork before taking the lock: verification is network IO and must never block
        // the idle/teardown paths. A URL that fails the probe is dropped instead of published,
        // because Discord renders its "?" glyph for anything it cannot fetch.
        val plan = DiscordCardText.imagePlan(boxartUrl, titleId, title, platform, current)
        val (image, smallImage) =
            withContext(Dispatchers.IO) {
                val large = ArtworkResolver.resolve(plan.large).orEmpty()
                // Never show the same picture in both slots.
                large to ArtworkResolver.resolve(plan.small.filter { it != large }).orEmpty()
            }
        publishLocked(titleId, title, platform, consoleIp, protocolLabel, image, smallImage, igdbUrl, gamertag, gamerscore, viaXeFu)
    }

    @Synchronized
    private fun publishLocked(
        titleId: String,
        title: String,
        platform: GamePlatform,
        consoleIp: String,
        protocolLabel: String,
        image: String,
        smallImage: String,
        igdbUrl: String?,
        gamertag: String?,
        gamerscore: Int?,
        viaXeFu: Boolean,
    ) {
        val current = settings
        if (!current.isConfigured || !started) return

        val key = "$titleId|$title|$image|$smallImage|$consoleIp|$protocolLabel|$current"
        // A dropped client connection (app backgrounded, Discord restarted) clears the card while our
        // dedupe still thinks it was sent, so identical state is re-sent on a slow heartbeat.
        val stale = sentKey != null && System.currentTimeMillis() - sentAtMs > HEARTBEAT_MS
        if (key == sentKey && !stale) return

        val now = System.currentTimeMillis()
        // Nothing published yet (fresh start or after idle): announce immediately. Only churn
        // between titles is debounced, which is what the stability window is for.
        if (sentKey != null) {
            if (key != pendingKey) {
                pendingKey = key
                pendingSinceMs = now
                return
            }
            if (now - pendingSinceMs < STABLE_MS) return
        }

        if (current.resetTimerOnChange && titleId != timerTitleId) sessionStartMs = now
        timerTitleId = titleId

        val platformLabel =
            if (viaXeFu && platform == GamePlatform.OG_XBOX) "OG Xbox (via backwards compatibility)"
            else platform.badgeLabel
        val values =
            mapOf(
                "game" to title,
                "platform" to platformLabel,
                "gamertag" to gamertag.orEmpty(),
                "gamerscore" to gamerscore?.toString().orEmpty(),
            )
        val name = DiscordCardText.render(current.nameTemplate, values)
        val details = DiscordCardText.render(current.detailsTemplate, values)
        val state = DiscordCardText.render(current.stateTemplate, values)
        val caption = DiscordCardText.render("{platform}", values).ifBlank { "Xenon Pulse" }
        val buttons = DiscordCardText.buttons(current, igdbUrl)

        DiscordNative.nativeSetPresence(
            /* type = */ 0,
            /* name = */ name,
            details,
            state,
            /* startMs = */ if (current.showTimer) sessionStartMs else 0L,
            /* endMs = */ 0L,
            image,
            caption,
            smallImage,
            /* smallText = */ if (smallImage.isEmpty()) "" else if (current.imageMode == DiscordImageMode.BOX_ART_LARGE_ICON_SMALL) "Icon" else "Box Art",
            buttons.map { it.first }.toTypedArray(),
            buttons.map { it.second }.toTypedArray(),
            /* urgent = */ false,
        )
        Log.i(TAG, "publish name='$name' details='$details' state='$state' image='$image' buttons=${buttons.size}")
        sentKey = key
        sentAtMs = System.currentTimeMillis()
    }

    /** Console went idle or polling stopped: clear the card once. */
    @Synchronized
    fun onIdle() {
        timerTitleId = null
        pendingKey = null
        sentAtMs = 0L
        if (sentKey == null) return
        sentKey = null
        Log.i(TAG, "clear (console idle)")
        if (started) runCatching { DiscordNative.nativeClear() }
    }

    @Synchronized
    fun shutdown() {
        pendingKey = null
        sentKey = null
        sentAtMs = 0L
        if (started) {
            runCatching { DiscordNative.nativeClear() }
            runCatching { DiscordNative.nativeStop() }
        }
        started = false
        runningAppId = 0L
        runningTarget = ""
    }
}