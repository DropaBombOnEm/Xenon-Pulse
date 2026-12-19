package com.example.data

import android.content.Context
import java.io.File
import java.util.Locale

/**
 * Resolves the offline screenshot/video-thumbnail files bundled in the Play Asset Delivery media
 * pack to loadable `file://` URIs.
 *
 * The pack's `media_index.tsv` says, per title id, which screenshot/video ids actually shipped, so
 * a metadata id maps straight to a local file without scanning the asset tree. The root is either
 * the installed pack's on-disk assets path, or the base APK's `assets` tree on debug/install-time
 * builds (which is what makes a plain sideloaded debug APK able to show the media too).
 */
object MediaStore {

  private data class Entry(val screenshots: Set<String>, val videos: Set<String>)

  @Volatile private var root: String? = null
  @Volatile private var entries: Map<String, Entry>? = null

  /** True when local media is available (pack installed or bundled into the base APK). */
  fun mediaAvailable(context: Context): Boolean = packRoot(context) != null

  /** File-root where media lives: `assets` (base APK) or a real on-disk pack path. */
  private fun packRoot(context: Context): String? {
    root?.let { return it }
    val loaded = loadRoot(context)
    root = loaded
    return loaded
  }

  private fun loadRoot(context: Context): String? {
    MediaAssetPack.installedRoot(context)?.let { base ->
      // Some SDK versions report the pack storage root (with ./assets inside) and others report
      // the assets directory itself. Normalise on the directory that holds media_index.tsv.
      if (File(base, "media_index.tsv").exists()) return base
      val nested = File(base, "assets")
      if (File(nested, "media_index.tsv").exists()) return nested.absolutePath
      return base
    }
    // Debug/install-time builds keep the media in the base APK under assets/.
    val inBase =
        runCatching { context.assets.list("screenshots")?.isNotEmpty() == true }.getOrDefault(false)
    return if (inBase) "assets" else null
  }

  /** A `file://` URI for a bundled screenshot, or null when it is not on disk. */
  fun localScreenshotUri(context: Context, titleId: String?, screenshotId: String?): String? =
      localUri(context, titleId, screenshotId, "screenshots") { it in screenshots }

  /** A `file://` URI for a bundled YouTube thumbnail, or null when it is not on disk. */
  fun localVideoThumbUri(context: Context, titleId: String?, videoId: String?): String? =
      localUri(context, titleId, videoId, "videos") { it in videos }

  private inline fun localUri(
      context: Context,
      titleId: String?,
      mediaId: String?,
      kind: String,
      inEntry: Entry.(String) -> Boolean,
  ): String? {
    val id = titleId?.trim()?.uppercase(Locale.US).orEmpty()
    if (id.length != 8) return null
    val fileId = mediaId?.trim().orEmpty()
    if (fileId.isEmpty() || fileId.any { !it.isLetterOrDigit() && it != '-' && it != '_' }) return null
    val entries = entries ?: loadEntries(context) ?: return null
    val entry = entries[id] ?: return null
    if (!inEntry(entry, fileId)) return null
    val relative = "$kind/$id/$fileId.jpg"
    val root = root ?: return null
    return if (root == "assets") "file:///android_asset/$relative" else "file://$root/$relative"
  }

  private fun loadEntries(context: Context): Map<String, Entry>? {
    val root = packRoot(context) ?: return null
    val text =
        runCatching {
              if (root == "assets") {
                context.assets.open("media_index.tsv").bufferedReader().use { it.readText() }
              } else {
                File(root, "media_index.tsv").readText()
              }
            }
            .getOrNull()
            ?: return null
    val map = LinkedHashMap<String, Entry>()
    for (line in text.lineSequence()) {
      if (line.startsWith("#") || line.isBlank()) continue
      val cols = line.split('\t')
      if (cols.size < 2) continue
      val id = cols[0].trim().uppercase(Locale.US)
      if (id.length != 8) continue
      map[id] =
          Entry(
              screenshots = cols.getOrNull(1).orEmpty().split(',').filter { it.isNotBlank() }.toSet(),
              videos = cols.getOrNull(2).orEmpty().split(',').filter { it.isNotBlank() }.toSet(),
          )
    }
    entries = map
    return map
  }

  /** Drops cached manifest/root state; call when the pack is installed or removed. */
  fun invalidate() {
    root = null
    entries = null
  }
}
