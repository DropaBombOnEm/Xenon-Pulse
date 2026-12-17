package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.ConsoleConnectionRepository
import com.example.data.GameCatalogRepository
import com.example.data.local.GameMetadataEntity
import com.example.data.local.PreferencesStore
import com.example.model.EnrichProgress
import com.example.model.GamePlatform
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class CatalogViewMode { LIBRARY, CATALOG }

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogViewModel(
    private val catalogRepository: GameCatalogRepository,
    private val consoleRepository: ConsoleConnectionRepository,
    private val preferencesStore: PreferencesStore,
) : ViewModel() {

  private val _searchQuery = MutableStateFlow("")
  val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

  private val _platformFilter = MutableStateFlow<GamePlatform?>(null)
  val platformFilter: StateFlow<GamePlatform?> = _platformFilter.asStateFlow()
  /** Whether the Library tab shows your indexed games (default) or the full bundled catalogue. */
  private val _viewMode = MutableStateFlow(CatalogViewMode.LIBRARY)
  val viewMode: StateFlow<CatalogViewMode> = _viewMode.asStateFlow()

  private val _selectedGame = MutableStateFlow<GameMetadataEntity?>(null)
  val selectedGame: StateFlow<GameMetadataEntity?> = _selectedGame.asStateFlow()

  val games: StateFlow<List<GameMetadataEntity>> =
      combine(_viewMode, _searchQuery, _platformFilter) { mode, q, filter -> Triple(mode, q, filter) }
          .flatMapLatest { (mode, q, filter) ->
            when (mode) {
              CatalogViewMode.LIBRARY -> catalogRepository.observeInstalledGames(q, filter)
              CatalogViewMode.CATALOG -> catalogRepository.observeGames(q, filter)
            }
          }
          .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val totalCount: StateFlow<Int> =
      catalogRepository.totalCatalogCount.stateIn(
          viewModelScope,
          SharingStarted.WhileSubscribed(5000),
          0,
      )

  val xbox360FamilyCount: StateFlow<Int> =
      catalogRepository.xbox360FamilyCount.stateIn(
          viewModelScope,
          SharingStarted.WhileSubscribed(5000),
          0,
      )

  val ogXboxCount: StateFlow<Int> =
      catalogRepository.ogXboxCount.stateIn(
          viewModelScope,
          SharingStarted.WhileSubscribed(5000),
          0,
      )

  val installedCount: StateFlow<Int> =
      catalogRepository.installedCount.stateIn(
          viewModelScope,
          SharingStarted.WhileSubscribed(5000),
          0,
      )

  val enrichProgress: StateFlow<EnrichProgress> = catalogRepository.enrichProgress

  fun indexConsole() {
    viewModelScope.launch {
      val prefs = preferencesStore.preferencesFlow.first()
      val consoles = consoleRepository.savedConsoles.first()
      val active = consoles.firstOrNull { it.id == prefs.activeConsoleId } ?: consoles.firstOrNull()
      if (active != null) {
        catalogRepository.indexConsoleContents(active.ipAddress, active.xbdmPort)
      }
    }
  }

  fun fixNames() {
    viewModelScope.launch { catalogRepository.repairTitles() }
  }

  fun retryUnresolved() {
    viewModelScope.launch { catalogRepository.retryUnresolved() }
  }

  fun setSearchQuery(query: String) {
    _searchQuery.value = query
  }

  fun setViewMode(mode: CatalogViewMode) {
    _viewMode.value = mode
  }

  fun setPlatformFilter(platform: GamePlatform?) {
    _platformFilter.value = platform
  }

  fun openGameDetail(game: GameMetadataEntity) {
    _selectedGame.value = game
  }

  fun closeGameDetail() {
    _selectedGame.value = null
  }

  companion object {
    fun factory(
        catalogRepository: GameCatalogRepository,
        consoleRepository: ConsoleConnectionRepository,
        preferencesStore: PreferencesStore,
    ): ViewModelProvider.Factory =
        object : ViewModelProvider.Factory {
          @Suppress("UNCHECKED_CAST")
          override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CatalogViewModel(catalogRepository, consoleRepository, preferencesStore) as T
          }
        }
  }
}
