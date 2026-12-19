package com.example.data

import android.content.Context
import android.util.Log
import com.google.android.play.core.assetpacks.AssetPackLocation
import com.google.android.play.core.assetpacks.AssetPackManagerFactory
import com.google.android.play.core.assetpacks.AssetPackState
import com.google.android.play.core.assetpacks.AssetPackStateUpdateListener
import com.google.android.gms.tasks.Task
import com.google.android.play.core.assetpacks.model.AssetPackStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Play Asset Delivery pack that ships every IGDB screenshot and YouTube video thumbnail offline.
 *
 * The pack is on-demand in release (a ~570 MB download from Settings), and the whole flow is local
 * to the device - no cloud involved once the pack is on disk. [MediaStore] resolves the pack's
 * files to `file://` URIs the UI can feed straight into Coil.
 */
object MediaAssetPack {

  private const val TAG = "MediaPack"
  private const val PACK_NAME = "media_asset_pack"

  sealed interface UiState {
    /** Pack not downloaded yet. */
    data object NotInstalled : UiState

    /** `fetch()` has been requested; the pack is downloading/transferring. */
    data object Downloading : UiState

    /** Files are on disk and loadable. */
    data object Installed : UiState

    data class Error(val message: String) : UiState
  }

  private val mutableState = MutableStateFlow<UiState>(UiState.NotInstalled)
  val state: StateFlow<UiState> = mutableState.asStateFlow()

  @Volatile private var locationCache: AssetPackLocation? = null

  /** Where the pack's assets live on disk, if installed. */
  fun installedRoot(context: Context): String? = location(context)?.assetsPath()

  fun location(context: Context): AssetPackLocation? {
    locationCache?.let { return it }
    val manager = AssetPackManagerFactory.getInstance(context)
    val loc = runCatching { manager.getPackLocation(PACK_NAME) }.getOrNull()
    if (loc != null && !loc.assetsPath().isNullOrEmpty()) {
      locationCache = loc
      mutableState.value = UiState.Installed
    }
    return locationCache
  }

  val isInstalled: Boolean get() = locationCache != null

  /** Downloads (or resumes) the pack and returns its on-disk location, or null on failure. */
  suspend fun install(context: Context): AssetPackLocation? {
    location(context)?.let { return it }
    mutableState.value = UiState.Downloading
    val manager = AssetPackManagerFactory.getInstance(context)
    val listener =
        AssetPackStateUpdateListener { state ->
          if (state.name() == PACK_NAME) {
            Log.d(
                TAG,
                "state=${state.status()} downloaded=${state.bytesDownloaded()} " +
                  "of=${state.totalBytesToDownload()}",
            )
          }
        }
    manager.registerListener(listener)
    try {
      return withContext(Dispatchers.IO) {
        try {
          manager.fetch(listOf(PACK_NAME)).await()
        } catch (exc: Exception) {
          // The fetch task itself failed (pack already queued, no network, etc.).
          mutableState.value =
              UiState.Error(exc.message?.take(160) ?: "Could not start the media download.")
          return@withContext null
        }
        var attempts = 0
        while (attempts++ < 4 * 60 * 12) { // ~12 minutes of 250 ms polls
          val loc = manager.getPackLocation(PACK_NAME)
          if (loc != null && !loc.assetsPath().isNullOrEmpty()) {
            locationCache = loc
            MediaStore.invalidate()
            mutableState.value = UiState.Installed
            return@withContext loc
          }
          if (loc != null) {
            // AssetPackLocation exists during transfer too; fail fast only on explicit failures
            // reported through the listener above (logged), and keep polling otherwise.
            Log.d(TAG, "pack present but not ready yet")
          }
          delay(250)
        }
        mutableState.value = UiState.Error("The media download timed out.")
        null
      }
    } finally {
      manager.unregisterListener(listener)
    }
  }

  /** Clears the cached pack/root state (e.g. after Settings deletes the pack). */
  fun invalidate() {
    locationCache = null
    mutableState.value = UiState.NotInstalled
  }

  /** Small `Task` bridge so the Play core API fits into coroutines. */
  private suspend fun <T> Task<T>.await(): T? =
      suspendCancellableCoroutine { continuation ->
        addOnCompleteListener { task ->
          when {
            task.isSuccessful -> continuation.resume(task.result)
            else -> continuation.resumeWithException(task.exception ?: RuntimeException("task failed"))
          }
        }
      }
}
