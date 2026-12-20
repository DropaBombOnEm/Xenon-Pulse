package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.ConsoleConnectionRepository
import com.example.data.local.AppPreferences
import com.example.data.local.ConsoleProfileEntity
import com.example.data.local.DiscordSettings
import com.example.data.local.PreferencesStore
import com.example.model.DiagnosticResult
import com.example.model.ProtocolMode
import com.example.network.ArpResolver
import com.example.network.ScanProgress
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ConsolesViewModel(
    private val consoleRepository: ConsoleConnectionRepository,
    private val preferencesStore: PreferencesStore,
) : ViewModel() {

  val consoles: StateFlow<List<ConsoleProfileEntity>> =
      consoleRepository.savedConsoles.stateIn(
          viewModelScope,
          SharingStarted.WhileSubscribed(5000),
          emptyList(),
      )

  val preferences: StateFlow<AppPreferences> =
      preferencesStore.preferencesFlow.stateIn(
          viewModelScope,
          SharingStarted.WhileSubscribed(5000),
          AppPreferences(),
      )

  val discordSettings: StateFlow<DiscordSettings> =
      preferencesStore.discordFlow.stateIn(
          viewModelScope,
          SharingStarted.WhileSubscribed(5000),
          DiscordSettings(),
      )

  fun updateDiscord(settings: DiscordSettings) {
    viewModelScope.launch { preferencesStore.setDiscord(settings) }
  }

  private val _scanProgress = MutableStateFlow<ScanProgress?>(null)
  val scanProgress: StateFlow<ScanProgress?> = _scanProgress.asStateFlow()

  private val _diagnosticResult = MutableStateFlow<DiagnosticResult?>(null)
  val diagnosticResult: StateFlow<DiagnosticResult?> = _diagnosticResult.asStateFlow()

  private val _isDiagnosing = MutableStateFlow(false)
  val isDiagnosing: StateFlow<Boolean> = _isDiagnosing.asStateFlow()

  private var scanJob: Job? = null

  fun saveConsole(
      id: Long = 0,
      name: String,
      ip: String,
      xbdmPort: Int,
      auroraPort: Int,
      auroraUser: String,
      auroraPassword: String,
      protocolMode: ProtocolMode,
      setActive: Boolean = true,
      discoveredMacs: List<String> = emptyList(),
      discoveredIdentity: String = "",
      /** MACs the user typed (wired / Wi-Fi); kept alongside any the OS lets us read. */
      manualMacs: List<String> = emptyList(),
  ) {
    val cleanIp = ip.trim()
    if (cleanIp.isEmpty()) return
    viewModelScope.launch {
      val freshMacs = buildList {
        ArpResolver.resolve(cleanIp)?.let { add(it) }
        addAll(discoveredMacs)
        addAll(manualMacs)
      }
      // Edit in place: a fresh entity used to wipe lastConnectedAtMs and the console fingerprint.
      val existing = if (id != 0L) consoleRepository.getConsoleById(id) else null
      val macs = ArpResolver.merge(existing?.macAddresses.orEmpty(), freshMacs)
      val profile =
          (existing ?: ConsoleProfileEntity(name = "", ipAddress = cleanIp)).copy(
              id = id,
              name = name.trim().ifBlank { "Xbox 360 ($cleanIp)" },
              ipAddress = cleanIp,
              macAddresses = macs,
              xbdmPort = xbdmPort,
              auroraPort = auroraPort,
              auroraUsername = auroraUser.trim().ifBlank { "xboxhttp" },
              auroraPassword = auroraPassword.ifBlank { "xboxhttp" },
              protocolMode = protocolMode.name,
              identityKey =
                  discoveredIdentity.ifBlank { existing?.identityKey.orEmpty() },
          )
      val savedId = consoleRepository.saveConsole(profile)
      if (setActive) {
        preferencesStore.setActiveConsoleId(savedId)
      }
    }
  }

  fun deleteConsole(id: Long) {
    viewModelScope.launch {
      consoleRepository.deleteConsole(id)
      if (preferences.value.activeConsoleId == id) {
        val fallback = consoles.value.firstOrNull { it.id != id }?.id
        preferencesStore.setActiveConsoleId(fallback)
      }
    }
  }

  fun setX360Dark(dark: Boolean) {
    viewModelScope.launch { preferencesStore.setX360Dark(dark) }
  }

  fun setTopDock(top: Boolean) {
    viewModelScope.launch { preferencesStore.setTopDock(top) }
  }

  fun setBgAnimation(on: Boolean) {
    viewModelScope.launch { preferencesStore.setBgAnimation(on) }
  }

  fun setThemeStyle(name: String) {
    viewModelScope.launch { preferencesStore.setThemeStyle(name) }
  }

  fun selectActiveConsole(id: Long) {
    viewModelScope.launch { preferencesStore.setActiveConsoleId(id) }
  }

  fun setPollingIntervalSeconds(seconds: Int) {
    viewModelScope.launch { preferencesStore.setPollingIntervalSeconds(seconds) }
  }

  /** Finds a saved console that moved to a new IP (matched by MAC or console name). */
  fun relocateConsole(profile: ConsoleProfileEntity, onResult: (String?) -> Unit) {
    viewModelScope.launch { onResult(consoleRepository.relocate(profile)) }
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

  fun clearLanScan() {
    scanJob?.cancel()
    _scanProgress.value = null
  }

  fun runDiagnostics(profile: ConsoleProfileEntity) {
    viewModelScope.launch {
      _isDiagnosing.value = true
      _diagnosticResult.value =
          consoleRepository.diagnose(
              ip = profile.ipAddress,
              xbdmPort = profile.xbdmPort,
              auroraPort = profile.auroraPort,
              username = profile.auroraUsername,
              password = profile.auroraPassword,
          )
      _isDiagnosing.value = false
    }
  }

  fun clearDiagnostics() {
    _diagnosticResult.value = null
  }

  companion object {
    fun factory(
        consoleRepository: ConsoleConnectionRepository,
        preferencesStore: PreferencesStore,
    ): ViewModelProvider.Factory =
        object : ViewModelProvider.Factory {
          @Suppress("UNCHECKED_CAST")
          override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ConsolesViewModel(consoleRepository, preferencesStore) as T
          }
        }
  }
}
