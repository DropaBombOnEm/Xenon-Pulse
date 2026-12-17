package com.example.data

import android.content.Context
import android.util.Log
import com.example.data.local.GameCatalogDao
import com.example.data.local.GameMetadataEntity
import com.example.data.local.PreferencesStore
import com.example.data.local.SystemTitleRegistry
import com.example.model.ConsolePollResult
import com.example.model.EnrichProgress
import com.example.model.GamePlatform
import com.example.network.readXexTitleId
import com.example.network.titleFromExecutablePath
import com.example.network.XbdmClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

private const val IDLE_TITLE_ID = "00000000"

/** Bump whenever the bundled metadata asset changes so an installed app re-seeds the catalogue. */
private const val BUNDLED_SEED_VERSION = 13

/** XBDM reads over LAN are transiently flaky: bounded retries absorb that so one run finds everything. */
private const val INDEX_PASSES = 2
private const val HEADER_RETRY_ATTEMPTS = 4
private const val HEADER_RETRY_DELAY_MS = 500L
private const val DIRLIST_ATTEMPTS = 2
private const val DIRLIST_RETRY_DELAY_MS = 500L
private const val HEADER_READ_IO_TIMEOUT_MS = 1000
private const val HEADER_READ_MAX_BYTES = 64 * 1024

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

class GameCatalogRepository(
    private val context: Context,
    private val gameDao: GameCatalogDao,
    private val preferencesStore: PreferencesStore,
    private val xbdmClient: XbdmClient = XbdmClient(),
) {
  val totalCatalogCount: Flow<Int> = gameDao.observeTotalCount()
  val ogXboxCount: Flow<Int> = gameDao.observeCountByPlatform(GamePlatform.OG_XBOX.name)
  val xbox360Count: Flow<Int> = gameDao.observeCountByPlatform(GamePlatform.XBOX_360.name)
  val installedCount: Flow<Int> = gameDao.observeInstalledTotalCount()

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
          // 5855xxxx is Microsoft's Xbox Live Indie Games block; 5850xxxx is the early XNA set.
          titleId.startsWith("5855") || titleId.startsWith("5850") -> GamePlatform.INDIE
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
        alternateTitleIds = alternateTitleIds.joinToString(","),
        shortDescription = synopsis,
        isDetailsCached = true,
        installedOnConsole = installed,
        sourceTag = "BUNDLED",
    )
  }

  fun observeGames(query: String, platformFilter: GamePlatform?): Flow<List<GameMetadataEntity>> =
      gameDao.observeFilteredGames(query = query.trim(), platform = platformFilter?.name)

  fun observeInstalledGames(query: String, platformFilter: GamePlatform?): Flow<List<GameMetadataEntity>> =
      gameDao.observeInstalledGames(query = query.trim(), platform = platformFilter?.name)

  suspend fun getByTitleId(titleId: String): GameMetadataEntity? {
    val normalized = XbdmClient.normalizeTitleId(titleId) ?: return null
    return gameDao.findByTitleId(normalized)
  }

  suspend fun resolveGameForPoll(poll: ConsolePollResult): GameMetadataEntity? {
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
          ensureArtwork(enrichWithIgdb(og), poll.auroraReportedName)
      return applyCanonicalName(resolved, tid)
    }

    val resolved =
        ensureArtwork(
            enrichWithIgdb(existing ?: return null),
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

  /** Fills a row from the bundled IGDB metadata, which carries every Xbox title id's record. */
  private suspend fun enrichWithIgdb(entity: GameMetadataEntity): GameMetadataEntity {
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
    return entity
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

  private val _enrichProgress = MutableStateFlow(EnrichProgress())
  val enrichProgress: StateFlow<EnrichProgress> = _enrichProgress.asStateFlow()

  /** One candidate folder found while indexing: known title id (Content bucket), folder name, OG Xbox?. */
  private data class IndexCandidate(val givenId: String?, val name: String, val isOg: Boolean)
  private data class IndexSession(val ip: String, val port: Int, val unresolved: List<IndexCandidate>)

  /** Leftovers from the last Index Console pass, kept for the Retry Unresolved button (null = none pending). */
  private var _lastUnresolved: IndexSession? = null

  private val systemTitleIds = SystemTitleRegistry.systemEntries.map { it.titleId }.toSet()

  /**
   * Enumerates the games installed on the console (XBDM dirlist over Content, Games and the OG Xbox
   * folder) and upserts one row per title marked `installedOnConsole`. Name-only folders get their
   * title id read from the .xex/.xbe header; names come from the x360db index where available.
   */
  suspend fun indexConsoleContents(ip: String, xbdmPort: Int): Int =
      withContext(Dispatchers.IO) {
        _enrichProgress.value = EnrichProgress(isRunning = true, stageLabel = "Listing installed titles…")
        // XBDM dir listings can fail mid-response on busy consoles: retry a bounded number of times so
        // one run doesn't silently drop a whole bucket (the old "tap Index Console ten times" loop).
        val contentIds =
            listDirectoryWithRetry(ip, xbdmPort, "Hdd:\\Content\\0000000000000000")
                .filter { isIndexableGameId(it) }
        _enrichProgress.value = EnrichProgress(isRunning = true, stageLabel = "Listing Games folder…")
        val gamesEntries = listDirectoryWithRetry(ip, xbdmPort, "Hdd:\\Games")
        _enrichProgress.value = EnrichProgress(isRunning = true, stageLabel = "Listing Original Xbox games…")
        val ogEntries = listDirectoryWithRetry(ip, xbdmPort, "Hdd:\\Games (OG Xbox)")

        val candidates = mutableListOf<IndexCandidate>()
        for (id in contentIds) candidates += IndexCandidate(givenId = id, name = "Title $id", isOg = false)
        for (entry in gamesEntries) {
          if (entry.matches(Regex("[0-9A-F]{8}"))) candidates += IndexCandidate(givenId = entry, name = "Title $entry", isOg = false)
          else candidates += IndexCandidate(givenId = null, name = entry, isOg = false)
        }
        for (entry in ogEntries) candidates += IndexCandidate(givenId = null, name = entry, isOg = true)

        if (candidates.isEmpty()) {
          _enrichProgress.value =
              EnrichProgress(stageLabel = "No installed titles found (is xbdm.xex running on :$xbdmPort?)")
          return@withContext 0
        }

        // The bundled asset knows every title id's canonical row, so indexing needs no network.
        val bundledNames = TitleMetadata.all(context)
        // Remove any "OG:<name>" fallback rows a previous pass produced before ids were resolvable.
        gameDao.deleteSyntheticOgRows()

        var added = 0
        val total = candidates.size
        // Header reads over LAN are transiently flaky, so unresolved titles are retried in-process and
        // the whole pass repeats over whatever is left - one tap replaces the rerun-until-sticky loop.
        var remaining: List<IndexCandidate> = candidates
        var pass = 0
        while (remaining.isNotEmpty() && pass < INDEX_PASSES) {
          if (pass > 0) {
            _enrichProgress.value = EnrichProgress(isRunning = true, stageLabel = "Retrying unresolved (pass ${pass + 1}/$INDEX_PASSES)…")
          }
          val (passAdded, rest) = resolvePass(ip, xbdmPort, remaining, bundledNames)
          added += passAdded
          remaining = rest
          pass++
        }
        _lastUnresolved = IndexSession(ip = ip, port = xbdmPort, unresolved = remaining)
        Log.d("Index", "indexConsole left ${remaining.size} unresolved: ${remaining.joinToString(" | ") { (if (it.isOg) "[OG] " else "[360] ") + it.name }}")
        _enrichProgress.value =
            EnrichProgress(
                stageLabel = indexSummary(added, remaining),
                done = total,
                total = total,
                unresolvedCount = remaining.size,
            )
        if (remaining.isNotEmpty()) {
          // Probe the folders of anything still unresolved: the certificate read was denied (414),
          // so list the folder to reveal what is actually inside (stub, missing default.xex, layout).
          remaining.forEach { c ->
            val folder = if (c.isOg) "Hdd:\\Games (OG Xbox)\\${c.name}" else "Hdd:\\Games\\${c.name}"
            val inside = xbdmClient.listDirectory(ip, xbdmPort, folder).take(20)
            Log.d("Index", "PROBE [${if (c.isOg) "OG" else "360"}] $folder :: ${inside.joinToString(" | ")}")
          }
        }
        added
      }

  /** One resolution pass over [candidates]; returns (rows inserted, still-unresolved candidates). */
  private suspend fun resolvePass(
      ip: String,
      port: Int,
      candidates: List<IndexCandidate>,
      bundledNames: Map<String, BundledGameInfo>,
  ): Pair<Int, List<IndexCandidate>> {
    var added = 0
    val unresolved = mutableListOf<IndexCandidate>()
    candidates.forEachIndexed { index, candidate ->
      _enrichProgress.value = EnrichProgress(isRunning = true, stageLabel = candidate.name, done = index + 1, total = candidates.size)
      val resolvedId = resolveCandidateId(ip, port, candidate)
      if (resolvedId == null) {
        // Keep it for the next pass instead of silently dropping the game from the user's library.
        unresolved += candidate
        return@forEachIndexed
      }
      val platform = if (candidate.isOg) GamePlatform.OG_XBOX else GamePlatform.fromTitleId(resolvedId)
      val registryName = GameTitleRegistry.nameFor(context, resolvedId)
      val existing = gameDao.findByTitleId(resolvedId)
      val described = bundledNames[resolvedId]
      // Prefer the curated bundled name over x360db's raw XEX spelling ("Assassins CreedIV").
      val displayTitle =
          registryName
              ?: if (candidate.name.startsWith("Title ")) {
                described?.title?.let { GameTitleNormalizer.normalize(it) } ?: candidate.name
              } else {
                GameTitleNormalizer.normalize(described?.title ?: candidate.name)
              }
      val row =
          when {
            existing != null -> existing.copy(installedOnConsole = true, title = registryName ?: existing.title)
            described != null ->
                described.toCatalogEntity(resolvedId, installed = true)
                    .copy(title = displayTitle, platform = platform.name)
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
      _enrichProgress.value = EnrichProgress(isRunning = true, stageLabel = candidate.name, done = index + 1, total = candidates.size)
    }
    return added to unresolved
  }

  /** Original Xbox folder-name pins for entries whose .xbe read is denied (stub/relocated installs). */
  private val OG_FOLDER_NAME_PINS =
      mapOf(
          "matthoffmansprobmx2" to "4156000B",
      )

  /** Compact case/punctuation-insensitive folder key, matching the 360 name-index style. */
  private fun compressedFolderKey(name: String): String =
      GameTitleNormalizer.normalize(GameTitleNormalizer.stripDiscSuffix(name))
          .lowercase()
          .filter { it.isLetterOrDigit() }

  private suspend fun resolveCandidateId(ip: String, port: Int, candidate: IndexCandidate): String? {
    if (candidate.givenId != null) return candidate.givenId
    return if (candidate.isOg) {
      GameTitleRegistry.titleIdForName(context, candidate.name)
          ?: OG_FOLDER_NAME_PINS[compressedFolderKey(candidate.name)]
          ?: readXbeTitleIdIndex(ip, port, candidate.name, inOgFolder = true)
    } else {
      GameTitleRegistry.titleIdForName360(context, candidate.name)
          // Old-gen titles sometimes live in the 360 Games folder with a .xbe instead of a .xex.
          ?: GameTitleRegistry.titleIdForName(context, candidate.name)
          ?: readXexTitleIdIndex(ip, port, candidate.name)
          ?: readXbeTitleIdIndex(ip, port, candidate.name, inOgFolder = false)
    }
  }

  private suspend fun readXbeTitleIdIndex(
      ip: String,
      port: Int,
      name: String,
      inOgFolder: Boolean,
  ): String? {
    val folder = if (inOgFolder) "Hdd:\\Games (OG Xbox)\\$name" else "Hdd:\\Games\\$name"
    return repeatHeaderRead {
      xbdmClient.readXbeTitleId(
          ip,
          port,
          "$folder\\default.xbe",
          soTimeoutMs = HEADER_READ_IO_TIMEOUT_MS,
          maxReadBytes = HEADER_READ_MAX_BYTES,
      )
    }
  }

  private suspend fun readXexTitleIdIndex(ip: String, port: Int, name: String): String? =
      repeatHeaderRead {
        readXexTitleId(
            ip,
            port,
            "Hdd:\\Games\\$name\\default.xex",
            soTimeoutMs = HEADER_READ_IO_TIMEOUT_MS,
            maxReadBytes = HEADER_READ_MAX_BYTES,
        )
      }

  /** A null is both "unreadable" and "failed": give the read a couple more attempts before giving up. */
  private suspend fun repeatHeaderRead(read: () -> String?): String? {
    repeat(HEADER_RETRY_ATTEMPTS) { attempt ->
      val id = read()
      if (id != null) return id
      if (attempt < HEADER_RETRY_ATTEMPTS - 1) {
        // Escalating backoff: the live monitor can hold the single XBDM slot for a few seconds, so a
        // 401 (max connections) needs a longer wait to land in the gap between poll cycles.
        delay(HEADER_RETRY_DELAY_MS * (attempt + 1))
      }
    }
    return null
  }

  /** One-line summary shown in the header card once indexing finishes (kept short for the card). */
  private fun indexSummary(added: Int, unresolved: List<IndexCandidate>): String {
    val base = "Indexed $added new title(s)"
    if (unresolved.isEmpty()) return base
    val names = unresolved.take(3).joinToString(", ") { it.name }
    val more = unresolved.size - 3
    return "$base • ${unresolved.size} unresolved (${names}${if (more > 0) ", +$more more" else ""})"
  }

  /** XBDM directory listings can fail mid-response on busy consoles; retry a bounded number of times. */
  private suspend fun listDirectoryWithRetry(ip: String, port: Int, path: String): List<String> {
    repeat(DIRLIST_ATTEMPTS) { attempt ->
      val names = xbdmClient.listDirectory(ip, port, path)
      if (names.isNotEmpty()) return names
      if (attempt < DIRLIST_ATTEMPTS - 1) delay(DIRLIST_RETRY_DELAY_MS)
    }
    return emptyList()
  }

  /**
   * Re-attempts only the titles the last Index Console pass could not resolve. Much cheaper than
   * re-enumerating the whole drive, and gives that last flaky header read a fair set of retries.
   */
  suspend fun retryUnresolved(): Int =
      withContext(Dispatchers.IO) {
        val session = _lastUnresolved
        if (session == null || session.unresolved.isEmpty()) {
          _enrichProgress.value =
              EnrichProgress(
                  stageLabel = if (session == null) "Run Index Console first" else "Nothing to retry - everything resolved",
                  unresolvedCount = 0,
              )
          return@withContext 0
        }
        val bundledNames = TitleMetadata.all(context)
        var added = 0
        var remaining = session.unresolved
        var pass = 0
        while (remaining.isNotEmpty() && pass < INDEX_PASSES) {
          _enrichProgress.value =
              EnrichProgress(
                  isRunning = true,
                  stageLabel =
                      if (pass == 0) "Retrying unresolved (${remaining.size} left)…"
                      else "Retrying unresolved (pass ${pass + 1}/$INDEX_PASSES)…",
              )
          val (passAdded, rest) = resolvePass(session.ip, session.port, remaining, bundledNames)
          added += passAdded
          remaining = rest
          _lastUnresolved = IndexSession(ip = session.ip, port = session.port, unresolved = remaining)
          pass++
        }
        _enrichProgress.value =
            EnrichProgress(
                stageLabel = indexSummary(added, remaining),
                done = session.unresolved.size,
                total = session.unresolved.size,
                unresolvedCount = remaining.size,
            )
        Log.d("Index", "retryUnresolved left ${remaining.size}: ${remaining.joinToString(" | ") { (if (it.isOg) "[OG] " else "[360] ") + it.name }}")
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

  private fun isIndexableGameId(titleId: String): Boolean {
    if (!titleId.matches(Regex("[0-9A-F]{8}"))) return false
    // No retail title id starts with 00 — such Content folders are DLC/system blobs (e.g. "00415608").
    if (titleId.startsWith("00")) return false
    if (titleId.startsWith("FFFE") || titleId.startsWith("FFFF") || titleId.startsWith("C0DE")) return false
    if (titleId in systemTitleIds) return false
    return true
  }
}
