package com.example.data

import android.util.Log
import java.net.HttpURLConnection
import java.net.URL

/**
 * Verifies artwork URLs before anything displays or publishes them.
 *
 * Discord fetches activity images itself and draws an "unknown asset" glyph for anything that 404s,
 * and Coil happily renders an error state for a dead URL, so a candidate list is probed with a HEAD
 * request first. Verdicts are memoised for the process lifetime, which keeps the cost to one round
 * trip per URL instead of one per poll.
 */
object ArtworkResolver {
    private const val TAG = "ArtworkResolver"
    private const val TIMEOUT_MS = 1500
    private const val REQUEST_USER_AGENT = "XenonPulse/1.0"
    private const val MAX_VERDICTS = 256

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

    private fun probe(url: String): Boolean = probeHead(url) || probeRangeGet(url)

    private fun probeHead(url: String): Boolean =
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
              code in 200..299 && type.startsWith("image/")
            }
            .getOrDefault(false)

    /**
     * Some CDNs (IGDB's included) answer HEAD inconsistently from mobile networks, so a one-byte
     * ranged GET is tried before a URL is written off.
     */
    private fun probeRangeGet(url: String): Boolean =
        runCatching {
              val connection = URL(url).openConnection() as HttpURLConnection
              connection.requestMethod = "GET"
              connection.setRequestProperty("Range", "bytes=0-0")
              connection.setRequestProperty("User-Agent", REQUEST_USER_AGENT)
              connection.connectTimeout = TIMEOUT_MS
              connection.readTimeout = TIMEOUT_MS
              connection.instanceFollowRedirects = true
              val code = connection.responseCode
              val type = connection.contentType.orEmpty()
              connection.disconnect()
              val ok = (code in 200..299 || code == 206) && type.startsWith("image/")
              if (!ok) Log.w(TAG, "artwork rejected ($code $type) $url")
              ok
            }
            .onFailure { Log.w(TAG, "artwork probe failed: $url", it) }
            .getOrDefault(false)
}
