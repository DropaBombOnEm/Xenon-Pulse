package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.ConsoleConnectionRepository
import com.example.data.discord.DiscordPresence
import com.example.data.GameCatalogRepository
import com.example.data.local.ConsoleProfileEntity
import com.example.data.local.GameMetadataEntity
import com.example.data.local.PreferencesStore
import com.example.model.ConnectionStatus
import com.example.model.ConsolePollResult
import com.example.model.ProtocolMode
import com.example.network.ArpResolver
import com.example.network.ScanProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch

/** A single poll must never stall the loop, and one miss must not look like a disconnect. */
private const val POLL_TIMEOUT_MS = 8_000L
/** Catalogue lookups/presence run after the status is published; they may never freeze the loop. */
private const val ENRICH_TIMEOUT_MS = 10_000L
private const val FAILURE_TOLERANCE = 2
/** After this long without a successful poll the Discord card is cleared. */
private const val UNREACHABLE_PRESENCE_CLEAR_MS = 60_000L
/** Restarts of the polling loop must not poll again sooner than this. */
private const val MIN_POLL_GAP_MS = 2_000L
/** Retry schedule for hunting a moved console: quick at first, then settling at two minutes. */
private val RELOCATE_BACKOFF_MS = longArrayOf(15_000, 30_000, 60_000, 120_000)
private const val MARK_CONNECTED_EVERY_MS = 60_000L
private const val ARP_REFRESH_EVERY_MS = 300_000L

data class MonitorUiState(
    val activeConsole: ConsoleProfileEntity? = null,
    val savedConsoles: List<ConsoleProfileEntity> = emptyList(),
    val connectionStatus: ConnectionStatus = ConnectionStatus.Disconnected,
    val pollResult: ConsolePollResult? = null,
    val resolvedGame: GameMetadataEntity? = null,
    val isLivePollingEnabled: Boolean = true,
    val pollingIntervalSeconds: Int = 8,
    val offlineCatalogCount: Int = 0,
    val lastUpdatedEpochMs: Long? = null,
    val connectionErrorDismissed: Boolean = false,
    /** Transient message such as "Console moved to 192.168.1.40" or "Searching the network…". */
    val notice: String? = null,
    val isSearchingForConsole: Boolean = false,
)

/** Everything a poll depends on: any change here must restart the loop with the new values. */
private data class PollTarget(
    val id: Long,
    val ip: String,
    val xbdmPort: Int,
    val auroraPort: Int,
    val user: String,
    val password: String,
    val mode: String,
)

private fun ConsoleProfileEntity.pollTarget() =
    PollTarget(id, ipAddress, xbdmPort, auroraPort, auroraUsername, auroraPassword, protocolMode)

class MonitorViewModel(
    private val consoleRepository: ConsoleConnectionRepository,
    private val catalogRepository: GameCatalogRepository,
    private val preferencesStore: PreferencesStore,
) : ViewModel() {

  private val connectionStatus = MutableStateFlow<ConnectionStatus>(ConnectionStatus.Disconnected)
  private val pollResult = MutableStateFlow<ConsolePollResult?>(null)
  private val resolvedGame = MutableStateFlow<GameMetadataEntity?>(null)
  private val livePollingEnabled = MutableStateFlow(true)
  private val lastUpdated = MutableStateFlow<Long?>(null)
  private val errorDismissed = MutableStateFlow(false)
  private val notice = MutableStateFlow<String?>(null)
  private val searching = MutableStateFlow(false)

  private val _scanProgress = MutableStateFlow<ScanProgress?>(null)
  val scanProgress: StateFlow<ScanProgress?> = _scanProgress

  private var pollingJob: Job? = null
  private var scanJob: Job? = null
  private var relocateJob: Job? = null
  private var currentTarget: PollTarget? = null
  private var currentPollInterval: Int = 8
  private var consecutiveFailures: Int = 0
  /** When polls started failing (0 while the console answers); drives clearing the Discord card. */
  private var unreachableSinceMs = 0L
  private var relocateAttempt = 0
  private var nextRelocateAtMs = 0L
  private var lastMarkedMs = 0L
  private var lastArpMs = 0L
  private val identityAttempted = HashSet<Long>()

  /** Always the latest saved profile, so edits (ports, credentials) reach the running loop. */
  private val activeProfile = MutableStateFlow<ConsoleProfileEntity?>(null)

  private val baseFlow =
      combine(
              consoleRepository.savedConsoles,
              preferencesStore.preferencesFlow,
              catalogRepository.totalCatalogCount,
              livePollingEnabled,
          ) { consoles, prefs, catalogCount, liveEnabled ->
            val active =
                consoles.firstOrNull { it.id == prefs.activeConsoleId } ?: consoles.firstOrNull()
            Quad(active, consoles, catalogCount, liveEnabled to prefs.pollingIntervalSeconds)
          }
          .distinctUntilChanged()

  private val sessionFlow =
      combine(
          combine(connectionStatus, pollResult, resolvedGame, lastUpdated, errorDismissed) {
              status,
              poll,
              game,
              updated,
              dismissed ->
            SessionBundle(status, poll, game, updated, dismissed)
          },
          notice,
          searching,
      ) { bundle, note, isSearching ->
        bundle.copy(notice = note, searching = isSearching)
      }

  val uiState: StateFlow<MonitorUiState> =
      combine(baseFlow, sessionFlow) { base, session ->
            MonitorUiState(
                activeConsole = base.active,
                savedConsoles = base.consoles,
                connectionStatus = session.status,
                pollResult = session.poll,
                resolvedGame = session.game,
                isLivePollingEnabled = base.liveMeta.first,
                pollingIntervalSeconds = base.liveMeta.second,
                offlineCatalogCount = base.catalogCount,
                lastUpdatedEpochMs = session.updated,
                connectionErrorDismissed = session.dismissed,
                notice = session.notice,
                isSearchingForConsole = session.searching,
            )
          }
          .stateIn(
              scope = viewModelScope,
              started = SharingStarted.WhileSubscribed(5000),
              initialValue = MonitorUiState(),
          )

  init {
    viewModelScope.launch {
      baseFlow.collect { base ->
        val active = base.active
        val liveEnabled = base.liveMeta.first
        currentPollInterval = base.liveMeta.second
        activeProfile.value = active
        if (active == null) {
          pollingJob?.cancel()
          relocateJob?.cancel()
          currentTarget = null
          connectionStatus.value = ConnectionStatus.Disconnected
          pollResult.value = null
          resolvedGame.value = null
          unreachableSinceMs = 0L
          DiscordPresence.onIdle()
        } else if (liveEnabled &&
            (currentTarget != active.pollTarget() || pollingJob?.isActive != true)) {
          startPollingLoop(active)
        } else if (!liveEnabled) {
          pollingJob?.cancel()
          unreachableSinceMs = 0L
          DiscordPresence.onIdle()
        }
      }
    }
  }

  private var lastPollStartedMs = 0L

  private fun startPollingLoop(console: ConsoleProfileEntity) {
    pollingJob?.cancel()
    if (currentTarget?.id != console.id) {
      relocateJob?.cancel()
      relocateAttempt = 0
      nextRelocateAtMs = 0L
    }
    currentTarget = console.pollTarget()
    android.util.Log.d("Polling", "loop start ${console.ipAddress} interval=${currentPollInterval}s")
    pollingJob =
        viewModelScope.launch {
          connectionStatus.value = ConnectionStatus.Connecting
          consecutiveFailures = 0
          while (isActive && livePollingEnabled.value) {
            // Read the latest profile every cycle: edits and relocations must not need a restart.
            val latest = activeProfile.value ?: break
            try {
              executeSinglePoll(latest)
            } catch (e: CancellationException) {
              throw e
            } catch (e: Exception) {
              // One bad poll (DB, parsing, ...) must never kill the loop silently.
              android.util.Log.w("Polling", "poll crashed: ${e.message}", e)
              handleFailure(latest, e.message)
            }
            delay(currentPollInterval * 1000L)
          }
          android.util.Log.d("Polling", "loop exit")
        }
  }

  fun refreshNow() {
    val active = activeProfile.value ?: return
    viewModelScope.launch {
      if (connectionStatus.value is ConnectionStatus.Disconnected ||
          connectionStatus.value is ConnectionStatus.Error ||
          connectionStatus.value is ConnectionStatus.Reconnecting) {
        connectionStatus.value = ConnectionStatus.Connecting
      }
      // A user retry is also the moment to make sure the loop itself is alive.
      if (pollingJob?.isActive != true && livePollingEnabled.value) startPollingLoop(active)
      runCatching { executeSinglePoll(active, force = true) }
          .onFailure { if (it is CancellationException) throw it }
    }
  }

  /**
   * [force] is only for an explicit user refresh. Loop restarts (a console, preference or catalogue
   * flow emission) used to fire an immediate extra poll, so two XBDM round trips landed a couple of
   * seconds apart; the guard keeps restarts from polling faster than [MIN_POLL_GAP_MS].
   */
  private suspend fun executeSinglePoll(console: ConsoleProfileEntity, force: Boolean = false) {
    if (!force) {
      val elapsed = System.currentTimeMillis() - lastPollStartedMs
      if (elapsed in 0 until MIN_POLL_GAP_MS) delay(MIN_POLL_GAP_MS - elapsed)
    }
    lastPollStartedMs = System.currentTimeMillis()
    val result =
        withTimeoutOrNull(POLL_TIMEOUT_MS) { consoleRepository.pollConsole(console) }
            ?: Result.failure(
                IllegalStateException(
                    "No response from ${console.ipAddress} within ${POLL_TIMEOUT_MS / 1000}s"
                )
            )
    result.fold(
        onSuccess = { poll ->
          val recovered = consecutiveFailures > 0
          consecutiveFailures = 0
          unreachableSinceMs = 0L
          relocateAttempt = 0
          errorDismissed.value = false
          connectionStatus.value = ConnectionStatus.Connected(poll.activeProtocolLabel)
          pollResult.value = poll
          val now = System.currentTimeMillis()
          lastUpdated.value = now
          // Status is already published; everything below is best-effort and time-boxed so a stuck
          // DB or enrichment call can never freeze polling behind a stale "Connected".
          withTimeoutOrNull(ENRICH_TIMEOUT_MS) {
            // Re-writing lastConnected on every poll re-emitted the console list each cycle.
            if (recovered || now - lastMarkedMs >= MARK_CONNECTED_EVERY_MS) {
              lastMarkedMs = now
              consoleRepository.markConnected(console.id)
            }
            captureIdentity(console, now)
            // Publish presence from a DB-only lookup first: network enrichment must never delay it.
            // Pre-publish only when a cached row exists: clearing on a cache miss would make the
            // post-enrichment publish re-announce on every poll.
            catalogRepository.getByTitleId(poll.titleId)?.let { cached ->
              publishPresence(poll, cached, console)
            }
            val game = catalogRepository.resolveGameForPoll(poll = poll)
            resolvedGame.value = game
            // Re-publish only if enrichment produced a different title; dedupe swallows no-ops.
            publishPresence(poll, game, console)
          }
        },
        onFailure = { error -> handleFailure(console, error.message) },
    )
  }

  /** Records the console's MAC (when the OS lets us read it) and its IP-independent debug name. */
  private suspend fun captureIdentity(console: ConsoleProfileEntity, now: Long) {
    // The ARP read is a file parse; the MAC only changes on an interface switch, so refresh rarely.
    if (console.macAddresses.isBlank() || now - lastArpMs >= ARP_REFRESH_EVERY_MS) {
      lastArpMs = now
      ArpResolver.resolve(console.ipAddress)?.let { mac ->
        consoleRepository.rememberMacAddress(console.id, mac)
      }
    }
    if (console.identityKey.isBlank() && identityAttempted.add(console.id)) {
      consoleRepository.ensureIdentity(console)
    }
  }

  private fun handleFailure(console: ConsoleProfileEntity, message: String?) {
    consecutiveFailures++
    val now = System.currentTimeMillis()
    if (unreachableSinceMs == 0L) unreachableSinceMs = now
    // The console has been gone for a minute: stop advertising a game that is no longer running.
    if (now - unreachableSinceMs >= UNREACHABLE_PRESENCE_CLEAR_MS) DiscordPresence.onIdle()
    connectionStatus.value =
        if (consecutiveFailures < FAILURE_TOLERANCE) {
          // xbdm.xex occasionally refuses a single poll; keep the last known game visible.
          ConnectionStatus.Reconnecting(
              message = message ?: "Reconnecting to ${console.ipAddress}…"
          )
        } else {
          ConnectionStatus.Error(
              message = message ?: "Console unreachable at ${console.ipAddress}",
              troubleshootingHint =
                  "Verify both devices share the same Wi-Fi/LAN subnet, client isolation is off, and Aurora Nova (:9999) or DashLaunch xbdm.xex (:730) is active. If the console's IP changed, use Find console.",
          )
        }
    if (consecutiveFailures >= FAILURE_TOLERANCE) scheduleRelocate(console, manual = false)
  }

  /**
   * Hunts for [console] at a new address (DHCP renewal, wired <-> Wi-Fi) by MAC or console name.
   * It runs beside the poll loop, not inside it, with a growing delay between automatic attempts.
   */
  private fun scheduleRelocate(console: ConsoleProfileEntity, manual: Boolean) {
    if (relocateJob?.isActive == true) return
    val now = System.currentTimeMillis()
    if (!manual && now < nextRelocateAtMs) return
    relocateJob =
        viewModelScope.launch {
          searching.value = true
          if (manual) notice.value = "Searching the network for ${console.name}…"
          try {
            val newIp = consoleRepository.relocate(console)
            if (newIp != null) {
              android.util.Log.d("Polling", "relocated ${console.name} -> $newIp")
              relocateAttempt = 0
              consecutiveFailures = 0
              notice.value = "${console.name} moved to $newIp"
              // The saved IP changed, so baseFlow restarts the loop against the new address.
            } else {
              val wait = RELOCATE_BACKOFF_MS[relocateAttempt.coerceAtMost(RELOCATE_BACKOFF_MS.lastIndex)]
              relocateAttempt++
              nextRelocateAtMs = System.currentTimeMillis() + wait
              notice.value =
                  if (manual) {
                    "Could not find ${console.name}. Make sure it is on and on this network."
                  } else {
                    null
                  }
            }
          } finally {
            searching.value = false
          }
        }
  }

  /** Manual "Find console" action: replaces deleting and re-adding a console that changed IP. */
  fun findConsoleAgain() {
    val active = activeProfile.value ?: return
    nextRelocateAtMs = 0L
    scheduleRelocate(active, manual = true)
  }

  fun clearNotice() {
    notice.value = null
  }

  /** Acknowledges the current outage: hides the error card until a poll succeeds again. */
  fun dismissConnectionError() {
    errorDismissed.value = true
  }

  fun toggleLivePolling() {
    val next = !livePollingEnabled.value
    livePollingEnabled.value = next
    val active = uiState.value.activeConsole
    if (next && active != null) {
      startPollingLoop(active)
    }
  }

  fun selectConsole(consoleId: Long) {
    viewModelScope.launch {
      preferencesStore.setActiveConsoleId(consoleId)
      errorDismissed.value = false
      pollResult.value = null
      resolvedGame.value = null
      unreachableSinceMs = 0L
      DiscordPresence.onIdle()
      connectionStatus.value = ConnectionStatus.Connecting
    }
  }

  fun saveQuickConsole(
      name: String,
      ipAddress: String,
      xbdmPort: Int = 730,
      auroraPort: Int = 9999,
      auroraUsername: String = "xboxhttp",
      auroraPassword: String = "xboxhttp",
      protocolMode: ProtocolMode = ProtocolMode.AUTO,
      manualMacs: List<String> = emptyList(),
  ) {
    val cleanIp = ipAddress.trim()
    if (cleanIp.isEmpty()) return
    viewModelScope.launch {
      val arpMac = ArpResolver.resolve(cleanIp)
      val id =
          consoleRepository.saveConsole(
              ConsoleProfileEntity(
                  name = name.trim().ifBlank { "Xbox 360 ($cleanIp)" },
                  ipAddress = cleanIp,
                  macAddresses = ArpResolver.merge("", listOfNotNull(arpMac) + manualMacs),
                  xbdmPort = xbdmPort,
                  auroraPort = auroraPort,
                  auroraUsername = auroraUsername.trim().ifBlank { "xboxhttp" },
                  auroraPassword = auroraPassword.ifBlank { "xboxhttp" },
                  protocolMode = protocolMode.name,
              )
          )
      preferencesStore.setActiveConsoleId(id)
      livePollingEnabled.value = true
    }
  }

  fun startLanScan(xbdmPort: Int = 730, auroraPort: Int = 9999) {
    scanJob?.cancel()
    scanJob =
        viewModelScope.launch {
          consoleRepository.scanLan(xbdmPort, auroraPort).collect { progress ->
            _scanProgress.value = progress
          }
        }
  }

  fun clearScan() {
    scanJob?.cancel()
    _scanProgress.value = null
  }

  private data class Quad<A, B, C, D>(val active: A, val consoles: B, val catalogCount: C, val liveMeta: D)

  private data class SessionBundle(
      val status: ConnectionStatus,
      val poll: ConsolePollResult?,
      val game: GameMetadataEntity?,
      val updated: Long?,
      val dismissed: Boolean = false,
      val notice: String? = null,
      val searching: Boolean = false,
  )

  private suspend fun publishPresence(
      poll: ConsolePollResult,
      game: GameMetadataEntity?,
      console: ConsoleProfileEntity,
  ) {
    if (game == null) {
      DiscordPresence.onIdle()
      return
    }
    DiscordPresence.onGamePlaying(
        titleId = poll.titleId,
        title = game.title,
        platform = game.resolvedPlatform(),
        consoleIp = console.ipAddress,
        protocolLabel = poll.activeProtocolLabel,
        boxartUrl = game.boxartUrl,
        igdbUrl = game.igdbUrl,
        gamertag = poll.telemetry?.gamertag,
        gamerscore = poll.telemetry?.gamerscore,
        viaXeFu = poll.isXeFuActive || game.isBackwardsCompatOg,
    )
  }

  companion object {
    fun factory(
        consoleRepository: ConsoleConnectionRepository,
        catalogRepository: GameCatalogRepository,
        preferencesStore: PreferencesStore,
    ): ViewModelProvider.Factory =
        object : ViewModelProvider.Factory {
          @Suppress("UNCHECKED_CAST")
          override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MonitorViewModel(consoleRepository, catalogRepository, preferencesStore) as T
          }
        }
  }
}
