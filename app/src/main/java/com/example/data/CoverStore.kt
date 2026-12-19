package com.example.data

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.util.Locale

/**
 * Locates the cover bundled inside the APK at `assets/covers/<TITLEID>.jpg`.
 *
 * Every catalogue title ships with a 90x128 JPEG (~10 KB each), so a card can paint a real cover
 * immediately and offline instead of waiting on an image CDN. Discord still receives the *remote*
 * IGDB URL, because a rich-presence image has to be fetchable over the internet.
 */
object CoverStore {

  @Volatile private var names: Set<String>? = null

  /** Every successful decode increments this; hits are logged 1-in-16 so a full scroll doesn't spam logcat. */
  private var decodeCount = 0L

  /**
   * Lists the bundled cover filenames once so the first Library open doesn't block the main thread
   * on `assets.list` over ~6998 entries. Called from a background scope at app start; decode calls
   * after this (or on the first real decode) read the cached set.
   */
  fun warmUp(context: Context) {
    if (names != null) return
    runCatching { context.assets.list(DIR)?.toHashSet() }.getOrNull()?.let { listed ->
      if (names == null) names = listed
    }
  }

  /** An `android_asset` URI for the bundled cover, or null when this title has none. */
  fun localCoverUri(context: Context, titleId: String?): String? {
    val id = titleId?.trim()?.uppercase(Locale.US) ?: return null
    if (id.length != 8) return null
    val known =
        names
            ?: runCatching { context.assets.list(DIR)?.toHashSet() }
                .getOrNull()
                .orEmpty()
                .also { names = it }
    if (!known.contains("$id.jpg")) return null
    return "file:///android_asset/$DIR/$id.jpg"
  }

  /**
   * Decodes the bundled cover synchronously (~5 KB 90x128 JPEG: sub-millisecond read, ~1-2 ms
   * decode) so a card paints its real cover in the same frame - no placeholder flash on scroll.
   *
   * Decoding happens from a fully-read byte array: `BitmapFactory.decodeStream` can fail on a raw
   * asset stream (no mark/reset for JPEG SOF probing), which silently sent rows back to the async
   * Coil path and re-introduced the flash. A buffered decode is kept as a second chance.
   */
  fun decodeCover(context: Context, titleId: String?): ImageBitmap? {
    val id = titleId?.trim()?.uppercase(Locale.US) ?: return null
    if (id.length != 8) return null
    val known =
        names
            ?: runCatching { context.assets.list(DIR)?.toHashSet() }
                .getOrNull()
                .orEmpty()
                .also { names = it }
    if (known.isEmpty()) {
      android.util.Log.w("Cover", "no bundled covers in assets/$DIR (list returned empty)")
    }
    if (!known.contains("$id.jpg")) return null
    val startedAt = System.nanoTime()
    val bitmap = runCatching {
      val bytes = context.assets.open("$DIR/$id.jpg").use { it.readBytes() }
      val options =
          BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
          }
      BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
          ?: BitmapFactory.decodeStream(java.io.BufferedInputStream(bytes.inputStream()))
    }.getOrNull()
    val tookMs = (System.nanoTime() - startedAt) / 1_000_000L
    if (bitmap == null || ((++decodeCount % 16) == 0L)) {
      android.util.Log.d(
          "Cover",
          "decode $id ok=${bitmap != null} ${tookMs}ms")
    }
    return bitmap?.asImageBitmap()
  }

  private const val DIR = "covers"
}
