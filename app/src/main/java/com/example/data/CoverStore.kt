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

  private var names: Set<String>? = null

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
   * Decodes the bundled cover synchronously (~5 KB 90x128 JPEG, sub-millisecond read, ~1-2 ms
   * decode) so a card paints its real cover in the same frame - no placeholder flash on scroll.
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
    if (!known.contains("$id.jpg")) return null
    return runCatching {
      context.assets.open("$DIR/$id.jpg").use { stream ->
        BitmapFactory.decodeStream(stream)?.asImageBitmap()
      }
    }.getOrNull()
  }

  private const val DIR = "covers"
}
