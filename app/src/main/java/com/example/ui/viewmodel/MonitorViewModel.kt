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
import com.example.network.ScanProgress
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch

/** A single poll must never stall the loop, and one miss must not look like a disconnect. */
private const val POLL_TIMEOUT_MS = 8_000L
private const val FAILURE_TOLERANCE = 2
/** Restarts of the polling loop must not poll again sooner than this. */
private const val MIN_POLL_GAP_MS = 2_000L

data class MonitorUiState(
    val activeConsole: ConsoleProfileEntity? = null,
    val savedConsoles: List<ConsoleProfileEntity> = emptyList(),
    val connectionStatus: ConnectionStatus = ConnectionStatus.Disconnected,
    val pollResult: ConsolePollResult? = null,
    val resolvedGame: GameMetadataEntity? = null,
    val isEnrichingGame: Boolean = false,
    val isLivePollingEnabled: Boolean = true,
    val pollingIntervalSeconds: Int = 8,
    val offlineCatalogCount: Int = 0,
    val lastUpdatedEpochMs: Long? = null,
)

class MonitorViewModel(
    private val consoleRepository: ConsoleConnectionRepository,
    private val catalogRepository: GameCatalogRepository,
    private val preferencesStore: PreferencesStore,
) : ViewModel() {

  private val connectionStatus = MutableStateFlow<ConnectionStatus>(ConnectionStatus.Disconnected)
  private val pollResult = MutableStateFlow<ConsolePollResult?>(null)
  private val resolvedGame = MutableStateFlow<GameMetadataEntity?>(null)
  private val isEnriching = MutableStateFlow(false)
  private val livePollingEnabled = MutableStateFlow(true)
  private val lastUpdated = MutableStateFlow<Long?>(null)

  private val _scanProgress = MutableStateFlow<ScanProgress?>(null)
  val scanProgress: StateFlow<ScanProgress?> = _scanProgress

  private var pollingJob: Job? = null
  private var scanJob: Job? = null
  private var currentPolledConsoleId: Long? = null
  private var currentPollInterval: Int = 8
  private var consecutiveFailures: Int = 0
  private var autoEnrichEnabled: Boolean = true

  private val baseFlow =
      combine(
          consoleRepository.savedConsoles,
          preferencesStore.preferencesFlow,
          catalogRepository.totalCatalogCount,
          livePollingEnabled,
      ) { consoles, prefs, catalogCount, liveEnabled ->
        val active =
            consoles.firstOrNull { it.id == prefs.activeConsoleId } ?: consoles.firstOrNull()
        autoEnrichEnabled = prefs.autoEnrichWhenOnline
        currentPollInterval = prefs.pollingIntervalSeconds
        Quad(active, consoles, catalogCount, liveEnabled to prefs.pollingIntervalSeconds)
      }

  private val sessionFlow =
      combine(connectionStatus, pollResult, resolvedGame, isEnriching, lastUpdated) {
          status,
          poll,
          game,
          enriching,
          updated ->
        SessionBundle(status, poll, game, enriching, updated)
      }

  val uiState: StateFlow<MonitorUiState> =
      combine(baseFlow, sessionFlow) { base, session ->
            MonitorUiState(
                activeConsole = base.active,
                savedConsoles = base.consoles,
                connectionStatus = session.status,
                pollResult = session.poll,
                resolvedGame = session.game,
                isEnrichingGame = session.enriching,
                isLivePollingEnabled = base.liveMeta.first,
                pollingIntervalSeconds = base.liveMeta.second,
                offlineCatalogCount = base.catalogCount,
                lastUpdatedEpochMs = session.updated,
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
        if (active == null) {
          pollingJob?.cancel()
          currentPolledConsoleId = null
          connectionStatus.value = ConnectionStatus.Disconnected
          pollResult.value = null
          resolvedGame.value = null
        } else if (liveEnabled &&
            (currentPolledConsoleId != active.id || pollingJob?.isActive != true)) {
          startPollingLoop(active)
        } else if (!liveEnabled) {
          pollingJob?.cancel()
        }
      }
    }
  }

  private var lastPollStartedMs = 0L

  private fun startPollingLoop(console: ConsoleProfileEntity) {
    pollingJob?.cancel()
    currentPolledConsoleId = console.id
    android.util.Log.d("Polling", "loop start ${console.ipAddress} interval=${currentPollInterval}s")
    pollingJob =
        viewModelScope.launch {
          connectionStatus.value = ConnectionStatus.Connecting
          consecutiveFailures = 0
          while (isActive && livePollingEnabled.value) {
            executeSinglePoll(console)
            delay(currentPollInterval * 1000L)
          }
          android.util.Log.d("Polling", "loop exit")
        }
  }

  fun refreshNow() {
    val active = uiState.value.activeConsole ?: return
    viewModelScope.launch {
      if (connectionStatus.value is ConnectionStatus.Disconnected ||
          connectionStatus.value is ConnectionStatus.Error ||
          connectionStatus.value is ConnectionStatus.Reconnecting) {
        connectionStatus.value = ConnectionStatus.Connecting
      }
      executeSinglePoll(active, force = true)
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
          consecutiveFailures = 0
          connectionStatus.value = ConnectionStatus.Connected(poll.activeProtocolLabel)
          pollResult.value = poll
          lastUpdated.value = System.currentTimeMillis()
          consoleRepository.markConnected(console.id)
          // Publish presence from a DB-only lookup first: network enrichment must never delay it.
          // Pre-publish only when a cached row exists: clearing on a cache miss would make the
          // post-enrichment publish re-announce on every poll.
          catalogRepository.getByTitleId(poll.titleId)?.let { cached ->
            publishPresence(poll, cached, console)
          }
          val game =
              catalogRepository.resolveGameForPoll(
                  poll = poll,
                  allowOnlineEnrichment = autoEnrichEnabled,
              )
          resolvedGame.value = game
          // Re-publish only if enrichment produced a different title; dedupe swallows no-ops.
          publishPresence(poll, game, console)
        },
        onFailure = { error ->
          consecutiveFailures++
          connectionStatus.value =
              if (consecutiveFailures < FAILURE_TOLERANCE) {
                // xbdm.xex occasionally refuses a single poll; keep the last known game visible.
                ConnectionStatus.Reconnecting(
                    message = error.message ?: "Reconnecting to ${console.ipAddress}…"
                )
              } else {
                ConnectionStatus.Error(
                    message = error.message ?: "Console unreachable at ${console.ipAddress}",
                    troubleshootingHint =
                        "Verify both devices share the same Wi-Fi/LAN subnet, client isolation is off, and Aurora Nova (:9999) or DashLaunch xbdm.xex (:730) is active.",
                )
              }
        },
    )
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
      pollResult.value = null
      resolvedGame.value = null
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
  ) {
    val cleanIp = ipAddress.trim()
    if (cleanIp.isEmpty()) return
    viewModelScope.launch {
      val id =
          consoleRepository.saveConsole(
              ConsoleProfileEntity(
                  name = name.trim().ifBlank { "Xbox 360 ($cleanIp)" },
                  ipAddress = cleanIp,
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

  fun enrichCurrentGameOnline() {
    val tid = pollResult.value?.titleId ?: return
    viewModelScope.launch {
      isEnriching.value = true
      val updated = catalogRepository.enrichSingleGameOnline(tid)
      if (updated != null) {
        resolvedGame.value = updated
      }
      isEnriching.value = false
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
      val enriching: Boolean,
      val updated: Long?,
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
