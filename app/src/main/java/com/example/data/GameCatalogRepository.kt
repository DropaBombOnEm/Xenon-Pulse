package com.example.data

import android.content.Context
import coil.ImageLoader
import coil.request.ImageRequest
import com.example.data.local.GameCatalogDao
import com.example.data.local.GameMetadataEntity
import com.example.data.local.PreferencesStore
import com.example.data.local.SystemTitleRegistry
import com.example.model.CatalogSyncProgress
import com.example.model.ConsolePollResult
import com.example.model.GamePlatform
import com.example.network.OnlineCatalogService
import com.example.network.XbdmClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

class GameCatalogRepository(
    private val context: Context,
    private val gameDao: GameCatalogDao,
    private val onlineService: OnlineCatalogService,
    private val preferencesStore: PreferencesStore,
    private val imageLoader: ImageLoader,
) {
  val totalCatalogCount: Flow<Int> = gameDao.observeTotalCount()
  val ogXboxCount: Flow<Int> = gameDao.observeCountByPlatform(GamePlatform.OG_XBOX.name)
  val xbox360Count: Flow<Int> = gameDao.observeCountByPlatform(GamePlatform.XBOX_360.name)

  private val _syncProgress = MutableStateFlow(CatalogSyncProgress())
  val syncProgress: StateFlow<CatalogSyncProgress> = _syncProgress.asStateFlow()

  suspend fun ensureSystemTitlesSeeded() {
    for (entry in SystemTitleRegistry.systemEntries) {
      if (gameDao.findByTitleId(entry.titleId) == null) {
        gameDao.upsert(entry)
      }
    }
  }

  fun observeGames(query: String, platformFilter: GamePlatform?): Flow<List<GameMetadataEntity>> =
      gameDao.observeFilteredGames(query = query.trim(), platform = platformFilter?.name)

  suspend fun getByTitleId(titleId: String): GameMetadataEntity? {
    val normalized = XbdmClient.normalizeTitleId(titleId) ?: return null
    return gameDao.findByTitleId(normalized)
  }

  suspend fun resolveGameForPoll(
      poll: ConsolePollResult,
      allowOnlineEnrichment: Boolean,
  ): GameMetadataEntity? {
    val tid = XbdmClient.normalizeTitleId(poll.titleId) ?: return null
    var existing = gameDao.findByTitleId(tid)

    if (allowOnlineEnrichment && (existing == null || !existing.isDetailsCached)) {
      val fetched = onlineService.lookupSingleTitleOnline(tid)
      if (fetched != null) {
        val merged = mergeGameRecords(existing, fetched)
        gameDao.upsert(merged)
        prefetchArtwork(merged)
        existing = merged
      }
    }

    if (existing == null && !poll.auroraReportedName.isNullOrBlank()) {
      val platform = if (poll.isXeFuActive) GamePlatform.OG_XBOX else GamePlatform.UNKNOWN
      existing =
          GameMetadataEntity(
              titleId = tid,
              title = poll.auroraReportedName,
              platform = platform.name,
              isBackwardsCompatOg = poll.isXeFuActive,
              sourceTag = "CONSOLE",
          )
    }

    if (existing != null && poll.isXeFuActive && existing.platform != GamePlatform.DASHBOARD.name) {
      return existing.copy(platform = GamePlatform.OG_XBOX.name, isBackwardsCompatOg = true)
    }

    return existing
  }

  suspend fun enrichSingleGameOnline(titleId: String): GameMetadataEntity? {
    val tid = XbdmClient.normalizeTitleId(titleId) ?: return null
    val existing = gameDao.findByTitleId(tid)
    val fetched = onlineService.lookupSingleTitleOnline(tid) ?: return existing
    val merged = mergeGameRecords(existing, fetched)
    gameDao.upsert(merged)
    prefetchArtwork(merged)
    return merged
  }

  suspend fun downloadFullOfflineCatalog() {
    if (_syncProgress.value.isSyncing) return
    withContext(Dispatchers.IO) {
      try {
        ensureSystemTitlesSeeded()
        _syncProgress.value =
            CatalogSyncProgress(
                isSyncing = true,
                stageLabel = "Downloading Xbox 360 catalog (x360db)…",
                progressFraction = 0.1f,
            )

        var totalSynced = 0
        val x360Result = onlineService.fetchX360DbGamesIndex()
        val x360List =
            x360Result.getOrElse { err ->
              throw IllegalStateException("x360db download failed: ${err.message}")
            }

        _syncProgress.value =
            CatalogSyncProgress(
                isSyncing = true,
                stageLabel = "Saving ${x360List.size} Xbox 360 titles to offline storage…",
                progressFraction = 0.42f,
                syncedCount = x360List.size,
            )

        x360List.chunked(400).forEach { chunk ->
          val mergedChunk =
              chunk.map { item ->
                val prev = gameDao.findByTitleId(item.titleId)
                mergeGameRecords(prev, item)
              }
          gameDao.upsertAll(mergedChunk)
        }
        totalSynced += x360List.size

        _syncProgress.value =
            CatalogSyncProgress(
                isSyncing = true,
                stageLabel = "Fetching Original Xbox compatibility titles (XboxUnity)…",
                progressFraction = 0.65f,
                syncedCount = totalSynced,
            )

        val ogResult = onlineService.fetchXboxUnityTitles(filter = 3, category = 0, maxPages = 6)
        ogResult.getOrNull()?.let { ogList ->
          ogList.chunked(250).forEach { chunk ->
            val mergedChunk =
                chunk.map { item ->
                  val prev = gameDao.findByTitleId(item.titleId)
                  mergeGameRecords(prev, item)
                }
            gameDao.upsertAll(mergedChunk)
          }
          totalSynced += ogList.size
        }

        _syncProgress.value =
            CatalogSyncProgress(
                isSyncing = true,
                stageLabel = "Syncing System Link & Title Update capabilities…",
                progressFraction = 0.85f,
                syncedCount = totalSynced,
            )

        val linkResult =
            onlineService.fetchXboxUnityTitles(filter = 0, category = 3, maxPages = 4)
        linkResult.getOrNull()?.let { linkList ->
          linkList.chunked(250).forEach { chunk ->
            val mergedChunk =
                chunk.map { item ->
                  val prev = gameDao.findByTitleId(item.titleId)
                  mergeGameRecords(prev, item)
                }
            gameDao.upsertAll(mergedChunk)
          }
        }

        preferencesStore.setLastCatalogSyncMs(System.currentTimeMillis())
        _syncProgress.value =
            CatalogSyncProgress(
                isSyncing = false,
                stageLabel = "Offline catalog ready",
                progressFraction = 1f,
                syncedCount = gameDao.count(),
            )
      } catch (e: Exception) {
        _syncProgress.value =
            CatalogSyncProgress(
                isSyncing = false,
                stageLabel = "Sync failed",
                progressFraction = 0f,
                errorMessage =
                    e.message ?: "Internet connection required to download online databases.",
            )
      }
    }
  }

  fun clearSyncError() {
    _syncProgress.value = _syncProgress.value.copy(errorMessage = null)
  }

  private fun prefetchArtwork(game: GameMetadataEntity) {
    listOfNotNull(game.boxartUrl, game.backgroundUrl).forEach { url ->
      val req = ImageRequest.Builder(context).data(url).build()
      imageLoader.enqueue(req)
    }
  }

  private fun mergeGameRecords(
      existing: GameMetadataEntity?,
      incoming: GameMetadataEntity,
  ): GameMetadataEntity {
    if (existing == null) return incoming
    if (existing.sourceTag == "SYSTEM") return existing

    val resolvedPlatform =
        when {
          existing.isBackwardsCompatOg || incoming.isBackwardsCompatOg ->
              GamePlatform.OG_XBOX.name
          existing.platform == GamePlatform.XBLA.name ||
              incoming.platform == GamePlatform.XBLA.name -> GamePlatform.XBLA.name
          else -> incoming.platform
        }

    return existing.copy(
        title =
            if (existing.isDetailsCached && existing.title.isNotBlank()) existing.title
            else incoming.title.ifBlank { existing.title },
        platform = resolvedPlatform,
        developer = incoming.developer ?: existing.developer,
        publisher = incoming.publisher ?: existing.publisher,
        releaseDate = incoming.releaseDate ?: existing.releaseDate,
        genres = incoming.genres.ifBlank { existing.genres },
        shortDescription = incoming.shortDescription ?: existing.shortDescription,
        fullDescription = incoming.fullDescription ?: existing.fullDescription,
        userRating = incoming.userRating ?: existing.userRating,
        boxartUrl = incoming.boxartUrl ?: existing.boxartUrl,
        backgroundUrl = incoming.backgroundUrl ?: existing.backgroundUrl,
        bannerUrl = incoming.bannerUrl ?: existing.bannerUrl,
        mediaIds = incoming.mediaIds.ifBlank { existing.mediaIds },
        supportsSystemLink = existing.supportsSystemLink || incoming.supportsSystemLink,
        titleUpdatesCount = maxOf(existing.titleUpdatesCount, incoming.titleUpdatesCount),
        isBackwardsCompatOg = existing.isBackwardsCompatOg || incoming.isBackwardsCompatOg,
        isDetailsCached = existing.isDetailsCached || incoming.isDetailsCached,
        sourceTag =
            if (existing.sourceTag == "X360DB" || incoming.sourceTag == "X360DB") "X360DB"
            else incoming.sourceTag,
        updatedAtMs = System.currentTimeMillis(),
    )
  }
}
