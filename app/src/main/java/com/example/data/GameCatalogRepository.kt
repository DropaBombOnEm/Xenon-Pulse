package com.example.data

import android.content.Context
import android.util.Log
import coil.ImageLoader
import coil.request.ImageRequest
import com.example.data.local.GameCatalogDao
import com.example.data.local.GameMetadataEntity
import com.example.data.local.PreferencesStore
import com.example.data.local.SystemTitleRegistry
import com.example.model.CatalogSyncProgress
import com.example.model.ConsolePollResult
import com.example.model.EnrichProgress
import com.example.model.GamePlatform
import com.example.network.IgdbLookup
import com.example.network.OnlineCatalogService
import com.example.network.readXexTitleId
import com.example.network.titleFromExecutablePath
import com.example.network.XbdmClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext

private const val IDLE_TITLE_ID = "00000000"

/** Bump whenever the bundled metadata asset changes so an installed app re-seeds the catalogue. */
private const val BUNDLED_SEED_VERSION = 2

/** True when the console reports no running title (dash / idle). */
internal fun isIdleTitleId(rawTitleId: String?): Boolean =
    XbdmClient.normalizeTitleId(rawTitleId) == IDLE_TITLE_ID

/**
 * 360 system titles that host OG Xbox backwards compatibility (XeFu). While one of these runs, the
 * console reports the *host*, not the original game, so they must never be looked up as games.
 */
private val HOST_TITLE_IDS = setOf("FFFE07D1", "FFFE07D2")

internal fun isHostTitleId(rawTitleId: String?): Boolean =
    XbdmClient.normalizeTitleId(rawTitleId) in HOST_TITLE_IDS

/**
 * Older catalogue rows stored a fake synopsis for OG titles. It must be treated as "missing" so the
 * real IGDB summary can replace it, and so those rows get one refresh.
 */
internal fun isPlaceholderSummary(text: String?): Boolean {
  val value = text?.trim().orEmpty()
  if (value.isEmpty()) return true
  return value.contains("playable on modded Xbox 360 via XeFu", ignoreCase = true)
}

/** Titles whose metadata is resolved through IGDB (XBLA titles are Xbox 360 entries). */
private val IGDB_PLATFORMS =
    setOf(GamePlatform.OG_XBOX, GamePlatform.XBOX_360, GamePlatform.XBLA)

class GameCatalogRepository(
    private val context: Context,
    private val gameDao: GameCatalogDao,
    private val onlineService: OnlineCatalogService,
    private val preferencesStore: PreferencesStore,
    private val imageLoader: ImageLoader,
    private val igdb: IgdbLookup = IgdbLookup(),
    private val xbdmClient: XbdmClient = XbdmClient(),
) {
  val totalCatalogCount: Flow<Int> = gameDao.observeTotalCount()
  val ogXboxCount: Flow<Int> = gameDao.observeCountByPlatform(GamePlatform.OG_XBOX.name)
  val xbox360Count: Flow<Int> = gameDao.observeCountByPlatform(GamePlatform.XBOX_360.name)

  private val _syncProgress = MutableStateFlow(CatalogSyncProgress())
  val syncProgress: StateFlow<CatalogSyncProgress> = _syncProgress.asStateFlow()

  suspend fun ensureSystemTitlesSeeded() {
    // Older builds cached a bogus "Unknown Game" row for the idle title id; drop it once.
    gameDao.deleteNonSystemByTitleId(IDLE_TITLE_ID)
    // XeFu host rows ("Xbox Back Compat") used to be cached as if they were games.
    gameDao.deleteHostTitleRows()
    // ...and cached the literal string "null" for missing boxart, which showed as blank covers.
    gameDao.clearPlaceholderArtwork()
    // Non-retail "00…" Content folders (DLC/system blobs) were previously indexed as bogus "Title …" games.
    gameDao.deleteNonRetailTitleRows()
    // Always upsert so system entries (dashboards, homebrew, XBLIG/XNA) reflect the current registry.
    for (entry in SystemTitleRegistry.systemEntries) {
      gameDao.upsert(entry)
    }
  }

  /**
   * Seeds the bundled IGDB metadata (every Xbox / Xbox 360 / XBLA title id) into the catalogue so
   * full information is available offline, with no IGDB credentials and no waiting. A version marker
   * means a newer asset replaces the previously seeded rows instead of leaving them stale.
   */
  suspend fun ensureBundledCatalogSeeded() {
    if (preferencesStore.bundledCatalogSeedVersion() >= BUNDLED_SEED_VERSION) return
    val bundled = TitleMetadata.all(context)
    if (bundled.isEmpty()) return
    // Keep "found on the console" markers: the bundle replaces the row but not that fact.
    val installed = gameDao.getInstalledTitleIds().toHashSet()
    gameDao.deleteBundledRows()
    val toInsert = bundled.map { (id, info) -> info.toCatalogEntity(id, installed.contains(id)) }
    toInsert.chunked(400).forEach { gameDao.upsertAll(it) }
    preferencesStore.setBundledCatalogSeedVersion(BUNDLED_SEED_VERSION)
    Log.d("Catalog", "seeded ${toInsert.size} bundled titles (v$BUNDLED_SEED_VERSION)")
  }

  private fun BundledGameInfo.toCatalogEntity(
      titleId: String,
      installed: Boolean = false,
  ): GameMetadataEntity {
    val resolvedPlatform =
        when {
          titleId.startsWith("5841") -> GamePlatform.XBLA
          platform == "11" -> GamePlatform.OG_XBOX
          else -> GamePlatform.XBOX_360
        }
    return GameMetadataEntity(
        titleId = titleId,
        title = title,
        platform = resolvedPlatform.name,
        developer = developer,
        publisher = publisher,
        releaseDate = releaseDate,
        genres = genres,
        themes = themes,
        gameModes = gameModes,
        playerPerspectives = playerPerspectives,
        platforms = platforms,
        keywords = keywords,
        alternateTitles = alternateTitles,
        storyline = storyline,
        igdbRating = rating,
        boxartUrl = coverUrl,
        igdbUrl = igdbUrl,
        shortDescription = synopsis,
        isDetailsCached = true,
        installedOnConsole = installed,
        sourceTag = "BUNDLED",
    )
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
    // XeFu sessions report the console's compat host, not the OG title: never look these up.
    if (isHostTitleId(tid)) return xefuHostEntity()
    // 00000000 means the console is sitting on a dash with no title, so skip catalog lookups.
    if (isIdleTitleId(tid)) return idleDashboard(poll.auroraReportedName)
    var existing = gameDao.findByTitleId(tid)

    // Canonical name from the bundled Xbox Original list. XBE names are inconsistent ("Area51"),
    // and the id-keyed name is what the metadata lookup should search for and what the card shows.
    val canonicalName = GameTitleRegistry.nameFor(context, tid)
    if (existing != null && canonicalName != null && canonicalName != existing.title) {
      existing = existing.copy(title = canonicalName)
      gameDao.upsert(existing)
    }

    if (allowOnlineEnrichment && (existing == null || !existing.isDetailsCached)) {
      val fetched = withTimeoutOrNull(6_000) { onlineService.lookupSingleTitleOnline(tid) }
      if (fetched != null) {
        val merged = mergeGameRecords(existing, fetched)
        gameDao.upsert(merged)
        prefetchArtwork(merged)
        existing = merged
      }
    }

    // XBDM cannot supply a name (retail xbdm has no titleid either), so fall back to the folder
    // name for disc installs and let the catalogue fill in XBLA/GoD titles by id.
    val fallbackName =
        canonicalName
            ?: poll.auroraReportedName
                ?.let { GameTitleNormalizer.normalize(it).takeIf(String::isNotBlank) }
            ?: titleFromExecutablePath(poll.executablePath)
                ?.let { GameTitleNormalizer.normalize(it).takeIf(String::isNotBlank) }
    if (existing == null && !fallbackName.isNullOrBlank()) {
      val platform =
          if (poll.isXeFuActive) GamePlatform.OG_XBOX else GamePlatform.fromTitleId(tid)
      existing =
          GameMetadataEntity(
              titleId = tid,
              title = fallbackName,
              platform = platform.name,
              isBackwardsCompatOg = poll.isXeFuActive,
              sourceTag = "CONSOLE",
          )
    }

    if (existing != null && poll.isXeFuActive && existing.platform != GamePlatform.DASHBOARD.name) {
      val og = existing.copy(platform = GamePlatform.OG_XBOX.name, isBackwardsCompatOg = true)
      val resolved =
          ensureArtwork(enrichWithIgdb(og, allowOnlineEnrichment), poll.auroraReportedName)
      return applyCanonicalName(resolved, tid)
    }

    val resolved =
        ensureArtwork(
            enrichWithIgdb(existing ?: return null, allowOnlineEnrichment),
            poll.auroraReportedName,
        )
    return applyCanonicalName(resolved, tid)
  }

  /**
   * The XboxUnity merge can bring its own spelling ("Area51") back after the first rename, so the
   * bundled id-keyed name is applied last and persisted when it differs.
   */
  private suspend fun applyCanonicalName(
      entity: GameMetadataEntity,
      tid: String,
  ): GameMetadataEntity {
    val canonical = GameTitleRegistry.nameFor(context, tid) ?: return entity
    if (canonical == entity.title) return entity
    val renamed = entity.copy(title = canonical)
    gameDao.upsert(renamed)
    return renamed
  }

  private val igdbEnriched = mutableSetOf<String>()
  private val igdbInFlight = mutableSetOf<String>()
  private val igdbRetryAfterMs = mutableMapOf<String, Long>()

  /**
   * OG rows carry a name and an id only. Developer, publisher, release date, genre and a synopsis
   * come from IGDB, fetched once per title (not once per poll) and persisted with the row.
   *
   * A lookup is only marked done when it actually returned data: an attempt that was cancelled or
   * failed (no network, bad credentials) retries later, and concurrent polls cannot start a second
   * request for the same title.
   */
  private suspend fun enrichWithIgdb(
      entity: GameMetadataEntity,
      allowOnline: Boolean,
  ): GameMetadataEntity {
    // The bundled asset already carries the full IGDB data for every Xbox title id: seed from it so
    // information is instant and offline, and no IGDB credentials are needed.
    TitleMetadata.forTitle(context, entity.titleId)?.let { info ->
      if (entity.isDetailsCached && entity.igdbUrl != null && entity.platforms.isNotBlank()) {
        return entity
      }
      val seeded =
          entity.copy(
              title = info.title.ifBlank { entity.title },
              developer = info.developer ?: entity.developer,
              publisher = info.publisher ?: entity.publisher,
              releaseDate = info.releaseDate ?: entity.releaseDate,
              genres = info.genres.ifBlank { entity.genres },
              themes = info.themes.ifBlank { entity.themes },
              gameModes = info.gameModes.ifBlank { entity.gameModes },
              playerPerspectives = info.playerPerspectives.ifBlank { entity.playerPerspectives },
              platforms = info.platforms.ifBlank { entity.platforms },
              keywords = info.keywords.ifBlank { entity.keywords },
              alternateTitles = info.alternateTitles.ifBlank { entity.alternateTitles },
              storyline = info.storyline ?: entity.storyline,
              igdbRating = info.rating ?: entity.igdbRating,
              boxartUrl = info.coverUrl ?: entity.boxartUrl,
              igdbUrl = info.igdbUrl ?: entity.igdbUrl,
              shortDescription = info.synopsis ?: entity.shortDescription,
              isDetailsCached = true,
          )
      gameDao.upsert(seeded)
      return seeded
    }
    if (!allowOnline) return entity
    val platform = entity.resolvedPlatform()
    if (platform !in IGDB_PLATFORMS) return entity
    // Already enriched by IGDB in an earlier session (its covers live on images.igdb.com).
    if (entity.boxartUrl.orEmpty().startsWith("https://images.igdb.com") &&
        entity.platforms.isNotBlank() &&
        entity.igdbUrl != null &&
        entity.isDetailsCached) {
      return entity
    }
    val titleId = entity.titleId
    val now = System.currentTimeMillis()
    if (titleId in igdbEnriched || titleId in igdbInFlight) return entity
    if ((igdbRetryAfterMs[titleId] ?: 0L) > now) return entity

    val credentials = preferencesStore.igdb()
    if (!credentials.isConfigured) {
      Log.d("Igdb", "not configured: add Client ID + Secret in Settings")
      return entity
    }

    // A curated pin wins over the name search: fetch the exact IGDB entry a person hand-picked.
    val pin = TitleIgdbPins.forTitle(context, titleId)
    igdbInFlight += titleId
    val facts =
        try {
          withTimeoutOrNull(12_000) {
            if (pin != null) {
              igdb.fetchPinnedFacts(
                  pin.igdbGameId,
                  pin.extraPlatforms,
                  credentials.clientId,
                  credentials.clientSecret,
              )
            } else {
              igdb.fetchFacts(
                  entity.title,
                  credentials.clientId,
                  credentials.clientSecret,
                  platform,
              )
            }
          }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
          // A poll restart must not consume the one attempt this title gets.
          throw cancelled
        } finally {
          igdbInFlight -= titleId
        }

    if (facts == null) {
      Log.d("Igdb", "'${entity.title}' (${platform.name}): no match (retrying in 60s)")
      igdbRetryAfterMs[titleId] = System.currentTimeMillis() + 60_000
      return entity
    }
    igdbEnriched += titleId
    Log.d(
        "Igdb",
        "'${entity.title}' -> dev=${facts.developer} pub=${facts.publisher} " +
            "date=${facts.releaseDate} genre=${facts.genres} cover=${facts.coverUrl != null}",
    )
    val currentSummary = entity.shortDescription?.takeUnless { isPlaceholderSummary(it) }
    // The bundled registry name is usually the most faithful (retail punctuation), but it can be
    // absent or scene-styled ("Duke Nukem - Manhattan"); in those cases IGDB's name wins instead.
    val registryTitle = GameTitleRegistry.nameFor(context, titleId)
    val finalTitle =
        if (registryTitle == null || registryTitle.startsWith("Title ") || registryTitle.contains(" - ")) {
          facts.name ?: registryTitle ?: entity.title
        } else {
          registryTitle
        }
    val enriched =
        entity.copy(
            title = finalTitle,
            // IGDB wins: it is the most consistent source and matched the right platform.
            developer = facts.developer ?: entity.developer,
            publisher = facts.publisher ?: entity.publisher,
            releaseDate = facts.releaseDate ?: entity.releaseDate,
            genres = facts.genres ?: entity.genres.ifBlank { null }.orEmpty(),
            shortDescription = facts.synopsis ?: currentSummary,
            themes = facts.themes ?: entity.themes,
            gameModes = facts.gameModes ?: entity.gameModes,
            playerPerspectives = facts.playerPerspectives ?: entity.playerPerspectives,
            platforms = facts.platforms ?: entity.platforms,
            keywords = facts.keywords ?: entity.keywords,
            alternateTitles = facts.alternateTitles ?: entity.alternateTitles,
            storyline = facts.storyline ?: entity.storyline,
            igdbRating = facts.rating ?: entity.igdbRating,
            boxartUrl = facts.coverUrl ?: entity.boxartUrl,
            igdbUrl = facts.igdbUrl ?: entity.igdbUrl,
            isDetailsCached = true,
        )
    gameDao.upsert(enriched)
    return enriched
  }

  /**
   * Original Xbox rows ship without artwork and x360db only indexes 360 titles, so only libretro
   * matches them. The first URL that really serves an image is persisted with the row, which keeps
   * the card and the catalogue from probing the network again on every poll.
   */
  private suspend fun ensureArtwork(
      entity: GameMetadataEntity,
      alternateTitle: String? = null,
  ): GameMetadataEntity {
    if (entity.platform == GamePlatform.DASHBOARD.name) return entity
    if (entity.boxartUrl.orEmpty().startsWith("https://")) return entity
    val candidates =
        ArtworkSources.candidates(
            boxartUrl = entity.boxartUrl,
            titleId = entity.titleId,
            title = entity.title,
            platform = entity.resolvedPlatform(),
            alternateTitle = alternateTitle,
        )
    if (candidates.isEmpty()) return entity
    val resolved = withContext(Dispatchers.IO) { ArtworkResolver.resolve(candidates) } ?: return entity
    val updated = entity.copy(boxartUrl = resolved)
    gameDao.upsert(updated)
    return updated
  }

  private fun xefuHostEntity(): GameMetadataEntity =
      GameMetadataEntity(
          titleId = "FFFE07D2",
          title = "Original Xbox game (via XeFu)",
          platform = GamePlatform.OG_XBOX.name,
          shortDescription =
              "A backwards-compatible Original Xbox game is running. The console reports the XeFu host, not the game's own title id, so Xenon Pulse cannot name it automatically.",
          isBackwardsCompatOg = true,
          isDetailsCached = true,
          sourceTag = "SYSTEM",
      )

  private fun idleDashboard(reportedName: String? = null): GameMetadataEntity {
    val name = reportedName?.trim()?.takeIf { it.isNotBlank() }
    return GameMetadataEntity(
        titleId = IDLE_TITLE_ID,
        title = if (name != null) "$name (Homebrew dash)" else "Dashboard / Idle",
        platform = GamePlatform.DASHBOARD.name,
        shortDescription =
            if (name != null) {
              "$name is running without an Xbox 360 title ID. Launch a game to see its details."
            } else {
              "No game is running. Start a title on the console and Xenon Pulse will identify it automatically."
            },
        isDetailsCached = true,
        sourceTag = "SYSTEM",
    )
  }

  suspend fun enrichSingleGameOnline(titleId: String): GameMetadataEntity? {
    val tid = XbdmClient.normalizeTitleId(titleId) ?: return null
    val existing = gameDao.findByTitleId(tid) ?: return null
    val base = onlineService.lookupSingleTitleOnline(tid)?.let { mergeGameRecords(existing, it) } ?: existing
    val enriched = enrichWithIgdb(base, allowOnline = true)
    gameDao.upsert(enriched)
    prefetchArtwork(enriched)
    return enriched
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

  private val _enrichProgress = MutableStateFlow(EnrichProgress())
  val enrichProgress: StateFlow<EnrichProgress> = _enrichProgress.asStateFlow()

  private val systemTitleIds = SystemTitleRegistry.systemEntries.map { it.titleId }.toSet()

  /**
   * Enumerates the games installed on the console (XBDM dirlist over Content, Games and the OG Xbox
   * folder) and upserts one row per title marked `installedOnConsole`. Name-only folders get their
   * title id read from the .xex/.xbe header; names come from the x360db index where available.
   */
  suspend fun indexConsoleContents(ip: String, xbdmPort: Int): Int =
      withContext(Dispatchers.IO) {
        _enrichProgress.value = EnrichProgress(isRunning = true, stageLabel = "Listing installed titles…")
        val contentIds =
            xbdmClient.listDirectory(ip, xbdmPort, "Hdd:\\Content\\0000000000000000")
                .filter { isIndexableGameId(it) }
        _enrichProgress.value = EnrichProgress(isRunning = true, stageLabel = "Listing Games folder…")
        val gamesEntries = xbdmClient.listDirectory(ip, xbdmPort, "Hdd:\\Games")
        _enrichProgress.value = EnrichProgress(isRunning = true, stageLabel = "Listing Original Xbox games…")
        val ogEntries = xbdmClient.listDirectory(ip, xbdmPort, "Hdd:\\Games (OG Xbox)")

        // (titleId?, name, isOgXbox)
        val candidates = mutableListOf<Triple<String?, String, Boolean>>()
        for (id in contentIds) candidates += Triple(id, "Title $id", false)
        for (e in gamesEntries) {
          if (e.matches(Regex("[0-9A-F]{8}"))) candidates += Triple(e, "Title $e", false)
          else candidates += Triple(null, e, false)
        }
        for (e in ogEntries) candidates += Triple(null, e, true)

        if (candidates.isEmpty()) {
          _enrichProgress.value =
              EnrichProgress(stageLabel = "No installed titles found (is xbdm.xex running on :$xbdmPort?)")
          return@withContext 0
        }

        val nameIndex =
            onlineService.fetchX360DbGamesIndex().getOrNull()?.associateBy { it.titleId }.orEmpty()

        var added = 0
        val total = candidates.size
        // Remove any "OG:<name>" fallback rows a previous pass produced before ids were resolvable.
        gameDao.deleteSyntheticOgRows()
        candidates.forEachIndexed { index, (givenId, name, isOg) ->
          val resolvedId =
              givenId
                  ?: if (isOg) {
                    GameTitleRegistry.titleIdForName(context, name)
                        ?: xbdmClient.readXbeTitleId(ip, xbdmPort, "Hdd:\\Games (OG Xbox)\\$name\\default.xbe")
                  } else {
                    readXexTitleId(ip, xbdmPort, "Hdd:\\Games\\$name\\default.xex")
                  }
          // An empty folder (or one whose header can't be read) is not an installed game — skip it.
          if (resolvedId == null) return@forEachIndexed
          val platform = if (isOg) GamePlatform.OG_XBOX else GamePlatform.fromTitleId(resolvedId)
          val registryName = GameTitleRegistry.nameFor(context, resolvedId)
          val existing = gameDao.findByTitleId(resolvedId)
          val described = nameIndex[resolvedId]
          // Prefer the curated bundled name over x360db's raw XEX spelling ("Assassins CreedIV").
          val displayTitle =
              registryName
                  ?: if (name.startsWith("Title ")) {
                    described?.title?.let { GameTitleNormalizer.normalize(it) } ?: name
                  } else {
                    GameTitleNormalizer.normalize(described?.title ?: name)
                  }
          val row =
              when {
                existing != null ->
                    existing.copy(installedOnConsole = true, title = registryName ?: existing.title)
                described != null ->
                    described.copy(
                        installedOnConsole = true,
                        platform = platform.name,
                        title = displayTitle,
                    )
                else ->
                    GameMetadataEntity(
                        titleId = resolvedId,
                        title = displayTitle,
                        platform = platform.name,
                        installedOnConsole = true,
                        sourceTag = "CONSOLE",
                    )
              }
          if (existing == null) added++
          gameDao.upsert(row)
          _enrichProgress.value =
              EnrichProgress(isRunning = true, stageLabel = name, done = index + 1, total = total)
        }
        _enrichProgress.value =
            EnrichProgress(stageLabel = "Indexed $added new title(s)", done = total, total = total)
        added
      }

  /**
   * Re-resolves every catalog title against the bundled registries and, when an id is unknown,
   * normalises the raw name (dropping "(Disc N)" and fixing run-together casing). Used by "Fix Names".
   */
  suspend fun repairTitles(): Int =
      withContext(Dispatchers.IO) {
        _enrichProgress.value = EnrichProgress(isRunning = true, stageLabel = "Fixing game names…")
        val all = gameDao.getAll()
        val fixedTitles =
            all.mapNotNull { entity ->
              if (entity.sourceTag == "SYSTEM" || entity.platform == GamePlatform.DASHBOARD.name) {
                return@mapNotNull null
              }
              val registryName = GameTitleRegistry.nameFor(context, entity.titleId)
              val better =
                  when {
                    registryName != null -> registryName
                    entity.title.startsWith("Title ") -> entity.title
                    else -> GameTitleNormalizer.normalize(entity.title)
                  }
              if (better == entity.title) null else entity.copy(title = better)
            }
        if (fixedTitles.isNotEmpty()) gameDao.upsertAll(fixedTitles)
        _enrichProgress.value =
            EnrichProgress(
                stageLabel = "Fixed ${fixedTitles.size} title(s)",
                done = all.size,
                total = all.size,
            )
        fixedTitles.size
      }

  /**
   * Bulk IGDB fetch for the console-indexed titles that have no IGDB page yet. Matched titles are
   * skipped by the query itself (`igdbUrl` is set on match), so this never re-fetches cached data.
   */
  suspend fun enrichConsoleWithIgdb() {
    if (!preferencesStore.igdb().isConfigured) {
      _enrichProgress.value =
          EnrichProgress(errorMessage = "Add the IGDB Client ID + Secret in Settings first")
      return
    }
    _enrichProgress.value = EnrichProgress(isRunning = true, stageLabel = "Finding titles to enrich…")
    val toEnrich = gameDao.findConsoleForIgdbEnrich()
    if (toEnrich.isEmpty()) {
      _enrichProgress.value = EnrichProgress(stageLabel = "Nothing to fetch — console titles are already enriched")
      return
    }
    toEnrich.forEachIndexed { index, entity ->
      val updated = enrichWithIgdb(entity, allowOnline = true)
      gameDao.upsert(updated)
      _enrichProgress.value =
          EnrichProgress(isRunning = true, stageLabel = entity.title, done = index + 1, total = toEnrich.size)
      delay(300)
    }
    _enrichProgress.value =
        EnrichProgress(
            stageLabel = "Fetched IGDB details for ${toEnrich.size} title(s)",
            done = toEnrich.size,
            total = toEnrich.size,
        )
  }

  fun setEnrichError(message: String) {
    _enrichProgress.value = EnrichProgress(errorMessage = message)
  }

  private fun isIndexableGameId(titleId: String): Boolean {
    if (!titleId.matches(Regex("[0-9A-F]{8}"))) return false
    // No retail title id starts with 00 — such Content folders are DLC/system blobs (e.g. "00415608").
    if (titleId.startsWith("00")) return false
    if (titleId.startsWith("FFFE") || titleId.startsWith("FFFF") || titleId.startsWith("C0DE")) return false
    if (titleId in systemTitleIds) return false
    return true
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
