package com.example.data.update

import com.squareup.moshi.Moshi
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** A release that is newer than the running app. [apkUrl] is null when no APK fits this phone's CPU. */
data class UpdateInfo(
    val version: String,
    val notes: String,
    val apkName: String?,
    val apkUrl: String?,
    val apkSize: Long,
    val pageUrl: String,
)

sealed interface CheckResult {
  data class UpToDate(val latest: String) : CheckResult

  data class Available(val info: UpdateInfo) : CheckResult

  /** The repository has no published release yet. */
  data object NoReleases : CheckResult
}

/** Pure parsing and comparison, kept free of Android so it can be unit-tested. */
object UpdateParser {
  /** "v1.2.3-beta" -> [1, 2, 3]; null when the text isn't a dotted number. */
  fun versionParts(raw: String): List<Int>? {
    val s = raw.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
    if (s.isEmpty()) return null
    return s.split('.').map { it.toIntOrNull() ?: return null }
  }

  fun isNewer(candidate: String, current: String): Boolean {
    val a = versionParts(candidate) ?: return false
    val b = versionParts(current) ?: return false
    for (i in 0 until maxOf(a.size, b.size)) {
      val x = a.getOrElse(i) { 0 }
      val y = b.getOrElse(i) { 0 }
      if (x != y) return x > y
    }
    return false
  }

  data class Asset(val name: String, val url: String, val size: Long)

  /** The APK built for the first of this phone's [abis] that has one; else a "universal" build; else null. */
  fun pickAsset(assets: List<Asset>, abis: List<String>): Asset? {
    val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
    for (abi in abis) apks.firstOrNull { it.name.contains(abi, ignoreCase = true) }?.let { return it }
    return apks.firstOrNull { it.name.contains("universal", ignoreCase = true) }
  }

  /** Download links must stay on GitHub; anything else in a release body is ignored. */
  fun isTrustedUrl(url: String): Boolean = url.startsWith("https://github.com/")

  /** Reads a `releases/latest` response. Returns [CheckResult.Available] only if it is newer than [currentVersion]. */
  @Suppress("UNCHECKED_CAST")
  fun parseRelease(json: String, currentVersion: String, abis: List<String>): CheckResult {
    val root =
        Moshi.Builder().build().adapter(Any::class.java).fromJson(json) as? Map<String, Any?>
            ?: throw IllegalArgumentException("Unexpected response")
    val tag = (root["tag_name"] as? String)?.trim().orEmpty()
    if (versionParts(tag) == null) throw IllegalArgumentException("Release tag \"$tag\" is not a version number")
    val version = tag.removePrefix("v").removePrefix("V")
    if (!isNewer(version, currentVersion)) return CheckResult.UpToDate(version)

    val assets =
        (root["assets"] as? List<Map<String, Any?>>).orEmpty().mapNotNull { a ->
          val name = a["name"] as? String ?: return@mapNotNull null
          val url = a["browser_download_url"] as? String ?: return@mapNotNull null
          if (!isTrustedUrl(url)) return@mapNotNull null
          Asset(name, url, (a["size"] as? Number)?.toLong() ?: 0L)
        }
    val asset = pickAsset(assets, abis)
    val page = (root["html_url"] as? String)?.takeIf { isTrustedUrl(it) } ?: RELEASES_PAGE
    return CheckResult.Available(
        UpdateInfo(
            version = version,
            notes = (root["body"] as? String).orEmpty().trim(),
            apkName = asset?.name,
            apkUrl = asset?.url,
            apkSize = asset?.size ?: 0L,
            pageUrl = page,
        )
    )
  }

  const val RELEASES_PAGE = "https://github.com/DropaBombOnEm/Xenon-Pulse/releases"
}

/** Looks for a newer GitHub release and downloads its APK. */
class UpdateChecker(
    private val currentVersion: String,
    private val abis: List<String>,
    private val client: OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build(),
) {
  suspend fun check(): CheckResult =
      withContext(Dispatchers.IO) {
        val request =
            Request.Builder()
                .url(LATEST_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "XenonPulse-Updater")
                .build()
        client.newCall(request).execute().use { response ->
          if (response.code == 404) return@withContext CheckResult.NoReleases
          if (!response.isSuccessful) throw IOException("GitHub answered ${response.code}")
          UpdateParser.parseRelease(response.body?.string().orEmpty(), currentVersion, abis)
        }
      }

  /** Streams the APK into [dir] (old downloads are removed first) and reports progress 0..1. */
  suspend fun download(info: UpdateInfo, dir: File, onProgress: (Float) -> Unit): File =
      withContext(Dispatchers.IO) {
        val url = info.apkUrl ?: throw IOException("No download for this phone")
        require(UpdateParser.isTrustedUrl(url)) { "Untrusted download address" }
        dir.mkdirs()
        dir.listFiles()?.forEach { it.delete() }
        val target = File(dir, "xenon-pulse-${info.version}.apk")
        val part = File(dir, "${target.name}.part")
        val request = Request.Builder().url(url).header("User-Agent", "XenonPulse-Updater").build()
        client.newCall(request).execute().use { response ->
          if (!response.isSuccessful) throw IOException("Download failed (${response.code})")
          val body = response.body ?: throw IOException("Empty download")
          val total = body.contentLength().takeIf { it > 0 } ?: info.apkSize
          var done = 0L
          body.byteStream().use { input ->
            part.outputStream().use { out ->
              val buf = ByteArray(64 * 1024)
              while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                done += n
                if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
              }
            }
          }
          if (info.apkSize > 0 && done != info.apkSize) {
            part.delete()
            throw IOException("Download incomplete")
          }
        }
        if (!part.renameTo(target)) throw IOException("Could not save the download")
        target
      }

  companion object {
    const val LATEST_URL = "https://api.github.com/repos/DropaBombOnEm/Xenon-Pulse/releases/latest"
  }
}
