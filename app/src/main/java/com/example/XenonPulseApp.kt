package com.example

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.data.ConsoleConnectionRepository
import com.example.data.GameCatalogRepository
import com.example.data.local.AppDatabase
import com.example.data.local.PreferencesStore
import com.example.network.AuroraNovaClient
import com.example.network.LanScanner
import com.example.network.OnlineCatalogService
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
    val imageLoader = newImageLoader()
    container = AppContainer(this, imageLoader)
    appScope.launch { container.gameCatalogRepository.ensureSystemTitlesSeeded() }
  }

  override fun newImageLoader(): ImageLoader {
    return ImageLoader.Builder(this)
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.25).build() }
        .diskCache {
          DiskCache.Builder()
              .directory(cacheDir.resolve("offline_boxart_cache"))
              .maxSizeBytes(150L * 1024L * 1024L)
              .build()
        }
        .respectCacheHeaders(false)
        .build()
  }
}

class AppContainer(application: Application, val imageLoader: ImageLoader) {
  private val database = AppDatabase.getInstance(application)
  val preferencesStore = PreferencesStore(application)
  private val xbdmClient = XbdmClient()
  private val auroraClient = AuroraNovaClient()
  private val lanScanner = LanScanner(xbdmClient, auroraClient)
  private val onlineCatalogService = OnlineCatalogService()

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
          onlineService = onlineCatalogService,
          preferencesStore = preferencesStore,
          imageLoader = imageLoader,
      )
}
