package com.example.data.discord

import android.util.Log
import java.net.HttpURLConnection
import java.net.URL

/**
 * Verifies artwork URLs before they reach Discord.
 *
 * Discord fetches activity images itself and draws an "unknown asset" glyph for anything that 404s
 * or is not an image, so a dead URL is worse than no image at all. Each candidate is probed with a
 * HEAD request and the verdict is memoised for the process lifetime, which keeps the per-title cost
 * to one round trip and stops failed lookups from repeating on every poll.
 */
object DiscordArtwork {
    private const val TAG = "DiscordArtwork"
    private const val TIMEOUT_MS = 1500
    private const val REQUEST_USER_AGENT = "XenonPulse/1.0"
    private const val MAX_VERDICTS = 128

    /** url -> itself when it really serves an image, "" when it is dead. */
    private val verdicts = HashMap<String, String>()

    /** First candidate that serves an image, or null. Blocking: call off the main thread. */
    @Synchronized
    fun resolve(candidates: List<String>): String? {
        for (url in candidates) {
            val cached = verdicts[url]
            if (cached != null) {
                if (cached.isNotEmpty()) return cached
                continue
            }
            val ok = probe(url)
            if (verdicts.size >= MAX_VERDICTS) verdicts.clear()
            verdicts[url] = if (ok) url else ""
            if (ok) return url
        }
        return null
    }

    private fun probe(url: String): Boolean =
        runCatching {
              val connection = URL(url).openConnection() as HttpURLConnection
              connection.requestMethod = "HEAD"
              connection.connectTimeout = TIMEOUT_MS
              connection.readTimeout = TIMEOUT_MS
              connection.instanceFollowRedirects = true
              connection.setRequestProperty("User-Agent", REQUEST_USER_AGENT)
              val code = connection.responseCode
              val type = connection.contentType.orEmpty()
              connection.disconnect()
              val ok = code in 200..299 && type.startsWith("image/")
              if (!ok) Log.w(TAG, "artwork rejected ($code $type) $url")
              ok
            }
            .onFailure { Log.w(TAG, "artwork probe failed: $url", it) }
            .getOrDefault(false)
}
