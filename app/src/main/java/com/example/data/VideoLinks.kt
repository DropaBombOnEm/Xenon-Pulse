package com.example.data

import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants

/**
 * The YouTube bits the video dialog needs.
 *
 * Playback is handled by the `android-youtube-player` library, which wraps Google's IFrame Player API
 * in a WebView (the approach Google now recommends, since the old Android player API is deprecated).
 * That library also supplies the client identity YouTube's embedded-player terms demand: its player
 * options carry `origin = https://<application id>`, which the WebView uses as the page's base URL.
 * Without it the player fails with "Error 153: Video player configuration error", which is why a
 * hand-rolled `youtube.com/embed` iframe is not worth maintaining.
 *
 * The strings live here, free of Android and player state, so they can be asserted in a unit test.
 */
object VideoLinks {

  /** Thumbnail for the strip. A plain image request, so it needs no client identity. */
  fun thumbnailUrl(videoId: String): String =
      "https://img.youtube.com/vi/${videoId.trim()}/hqdefault.jpg"

  /**
   * One readable line for the errors the player can report, so a video that cannot play says so
   * instead of sitting blank. A video whose owner disabled embedding only plays on youtube.com,
   * which is what the player's own YouTube button is for.
   */
  fun describeError(error: PlayerConstants.PlayerError): String =
      when (error) {
        PlayerConstants.PlayerError.VIDEO_NOT_FOUND ->
            "This video is unavailable - it was removed or made private."
        PlayerConstants.PlayerError.VIDEO_NOT_PLAYABLE_IN_EMBEDDED_PLAYER ->
            "The owner does not allow this video to be embedded here."
        PlayerConstants.PlayerError.REQUEST_MISSING_HTTP_REFERER ->
            "The player could not identify the app, so YouTube refused playback."
        PlayerConstants.PlayerError.INVALID_PARAMETER_IN_REQUEST ->
            "This video could not be loaded (bad video id)."
        PlayerConstants.PlayerError.HTML_5_PLAYER -> "This device's player cannot play this video."
        PlayerConstants.PlayerError.UNKNOWN -> "Playback failed."
      }
}


