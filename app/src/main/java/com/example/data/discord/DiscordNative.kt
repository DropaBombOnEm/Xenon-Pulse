package com.example.data.discord

import android.app.Activity
import android.util.Log
import com.discord.socialsdk.DiscordSocialSdkInit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where Discord presence stands, so the settings card can say it out loud. */
sealed interface DiscordStatus {
    /** Library missing on this device/ABI — presence cannot work here. */
    data object Unavailable : DiscordStatus

    /** Switched off, nothing attempted. */
    data object Off : DiscordStatus

    /** Worker is running; nothing sent yet. */
    data object Ready : DiscordStatus

    /** Discord accepted the last activity. */
    data object Sharing : DiscordStatus

    data class Error(val message: String) : DiscordStatus
}

/**
 * The Discord Social SDK behind a JNI bridge (app/src/main/cpp/discord/discord_jni.cpp).
 *
 * Presence is local IPC, not a web integration: the SDK asks the Discord app installed on this
 * device to publish the activity, so there is no token, no OAuth and no bot. Conversely the
 * Discord app must be installed and signed in for any of this to work.
 */
object DiscordNative {
    private const val TAG = "DiscordNative"
    private const val LIBRARY = "xenonpulse_discord_jni"

    private val mutableStatus = MutableStateFlow<DiscordStatus>(DiscordStatus.Off)
    val status: StateFlow<DiscordStatus> = mutableStatus.asStateFlow()

    @Volatile private var loaded = false

    /** The SDK takes its engine context from an Activity, and the library loads on first use. */
    @Synchronized
    fun attach(activity: Activity) {
        // The engine activity must be refreshed for every new Activity (rotation, recreated task);
        // the library itself is only loaded once.
        runCatching { DiscordSocialSdkInit.setEngineActivity(activity) }
            .onFailure { Log.w(TAG, "Could not set the SDK engine activity", it) }
        if (loaded) return
        runCatching {
            System.loadLibrary(LIBRARY)
            loaded = true
        }.onFailure {
            Log.e(TAG, "Discord SDK unavailable on this device", it)
            mutableStatus.value = DiscordStatus.Unavailable
        }
    }

    val isAvailable: Boolean get() = loaded

    fun report(status: DiscordStatus) {
        mutableStatus.value = status
    }

    /** Called from native for every result: success, or the SDK's own reason for a failure. */
    @JvmStatic
    fun onStatus(ok: Boolean, message: String?) {
        if (ok) {
            // A clear is a success too, but nothing is being shared afterwards.
            mutableStatus.value =
                if (message.equals("cleared", ignoreCase = true)) DiscordStatus.Ready
                else DiscordStatus.Sharing
            return
        }
        val raw = message.orEmpty()
        if (raw.isNotBlank()) Log.w(TAG, "Presence update failed: $raw")
        mutableStatus.value = DiscordStatus.Error(friendlyDiscordError(raw))
    }

    @JvmStatic external fun nativeStart(applicationId: Long)

    @JvmStatic external fun nativeStop()

    @JvmStatic external fun nativeClear()

    @JvmStatic
    external fun nativeSetPresence(
        type: Int,
        name: String,
        details: String,
        state: String,
        startMs: Long,
        endMs: Long,
        largeImage: String,
        largeText: String,
        smallImage: String,
        smallText: String,
        buttonLabels: Array<String>,
        buttonUrls: Array<String>,
        urgent: Boolean,
    )
}

/** The SDK's messages name internals that move between versions: log those, show a sentence. */
fun friendlyDiscordError(raw: String?): String {
    val text = raw.orEmpty().lowercase()
    if (text.isBlank()) return "Couldn't update your Discord presence."
    return when {
        text.contains("rate") && text.contains("limit") ->
            "Discord is rate limiting updates. It will catch up in a moment."
        listOf("not connected", "disconnected", "socket", "pipe", "ipc", "no client").any(text::contains) ->
            "Discord isn't running. Open the Discord app and try again."
        listOf("unauthorized", "unauthenticated", "not logged in", "login required").any(text::contains) ->
            "Discord isn't signed in on this device."
        listOf("timeout", "timed out").any(text::contains) ->
            "Discord didn't answer. Try again in a moment."
        else -> "Couldn't update your Discord presence."
    }
}
