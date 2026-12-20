package com.example

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.data.ConsoleConnectionRepository
import com.example.data.CoverStore
import com.example.data.GameCatalogRepository
import com.example.data.MediaAssetPack
import com.example.data.MediaStore
import com.example.data.discord.DiscordPresence
import com.example.data.local.AppDatabase
import com.example.data.local.PreferencesStore
import com.example.network.AuroraNovaClient
import com.example.network.LanScanner
import com.example.network.XbdmClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class XenonPulseApp : Application(), ImageLoaderFactory {

  lateinit var container: AppContainer
    private set

  private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  override fun onCreate() {
    super.onCreate()
    // Share Coil's singleton instead of building a second loader: two ImageLoaders pointing at one
    // disk cache directory fight over its journal and images fail to load at random.
    val imageLoader = coil.Coil.imageLoader(this)
    container = AppContainer(this, imageLoader)
    appScope.launch { container.gameCatalogRepository.ensureSystemTitlesSeeded() }
    // Warm the bundled-cover filename index off the main thread so the first Library open doesn't
    // stall on assets.list over ~6998 entries.
    appScope.launch { CoverStore.warmUp(applicationContext) }
    // Surface the media pack as installed (if it already is) and warm the offline media manifest.
    appScope.launch {
      MediaAssetPack.location(applicationContext)
      MediaStore.mediaAvailable(applicationContext)
    }
    // Pre-populate the whole bundled library (every Xbox/360/XBLA title id) so the catalogue shows
    // full information offline; guarded by a preference so it only runs once.
    appScope.launch { container.gameCatalogRepository.ensureBundledCatalogSeeded() }
    appScope.launch {
      // Never let a settings collector take the app down: the native library may not be
      // loaded yet at Application.onCreate time.
      runCatching { container.preferencesStore.discordFlow.collect { DiscordPresence.applySettings(it) } }
        .onFailure { android.util.Log.e("XenonPulseApp", "Discord settings collector failed", it) }
    }
  }

  override fun newImageLoader(): ImageLoader {
    return ImageLoader.Builder(this)
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.25).build() }
        .diskCache {
          DiskCache.Builder()
              // Covers back the "Download … Offline" promise, so keep them somewhere the OS will
              // not purge under storage pressure (cacheDir is fair game for that).
              .directory(noBackupFilesDir.resolve("boxart_cache"))
              .maxSizeBytes(150L * 1024L * 1024L)
              .build()
        }
        // GitHub raw and x360db send their own cache headers; Coil's copy is authoritative here.
        .respectCacheHeaders(false)
        .build()
  }
}

class AppContainer(application: Application, val imageLoader: ImageLoader) {
  private val database = AppDatabase.getInstance(application)
  val preferencesStore = PreferencesStore(application)
  val controllerHub =
      com.example.input.ControllerHub(
          application, CoroutineScope(SupervisorJob() + Dispatchers.IO))
  private val xbdmClient = XbdmClient()
  private val auroraClient = AuroraNovaClient()
  private val lanScanner = LanScanner(xbdmClient, auroraClient)

  val consoleRepository =
      ConsoleConnectionRepository(
          consoleDao = database.consoleProfileDao(),
          xbdmClient = xbdmClient,
          auroraClient = auroraClient,
          lanScanner = lanScanner,
      )

  val gameCatalogRepository =
      GameCatalogRepository(
          context = application,
          gameDao = database.gameCatalogDao(),
          preferencesStore = preferencesStore,
          xbdmClient = xbdmClient,
      )
}
