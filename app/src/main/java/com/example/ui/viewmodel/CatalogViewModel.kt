package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.ConsoleConnectionRepository
import com.example.data.GameCatalogRepository
import com.example.data.local.GameMetadataEntity
import com.example.data.local.PreferencesStore
import com.example.model.CatalogSyncProgress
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

  private val _selectedGame = MutableStateFlow<GameMetadataEntity?>(null)
  val selectedGame: StateFlow<GameMetadataEntity?> = _selectedGame.asStateFlow()

  private val _isCachingSingle = MutableStateFlow(false)
  val isCachingSingle: StateFlow<Boolean> = _isCachingSingle.asStateFlow()

  val games: StateFlow<List<GameMetadataEntity>> =
      combine(_searchQuery, _platformFilter) { q, filter -> q to filter }
          .flatMapLatest { (q, filter) -> catalogRepository.observeGames(q, filter) }
          .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val totalCount: StateFlow<Int> =
      catalogRepository.totalCatalogCount.stateIn(
          viewModelScope,
          SharingStarted.WhileSubscribed(5000),
          0,
      )

  val xbox360Count: StateFlow<Int> =
      catalogRepository.xbox360Count.stateIn(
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

  val syncProgress: StateFlow<CatalogSyncProgress> = catalogRepository.syncProgress

  val lastSyncMs: StateFlow<Long?> =
      preferencesStore.preferencesFlow
          .map { it.lastCatalogSyncMs }
          .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

  val enrichProgress: StateFlow<EnrichProgress> = catalogRepository.enrichProgress

  fun indexConsole() {
    viewModelScope.launch {
      val prefs = preferencesStore.preferencesFlow.first()
      val consoles = consoleRepository.savedConsoles.first()
      val active = consoles.firstOrNull { it.id == prefs.activeConsoleId } ?: consoles.firstOrNull()
      if (active == null) {
        catalogRepository.setEnrichError("No console saved — add one in the Consoles tab first")
      } else {
        catalogRepository.indexConsoleContents(active.ipAddress, active.xbdmPort)
      }
    }
  }

  fun fetchAllIgdb() {
    viewModelScope.launch { catalogRepository.enrichConsoleWithIgdb() }
  }

  fun fixNames() {
    viewModelScope.launch { catalogRepository.repairTitles() }
  }

  fun setSearchQuery(query: String) {
    _searchQuery.value = query
  }

  fun setPlatformFilter(platform: GamePlatform?) {
    _platformFilter.value = platform
  }

  fun startFullOfflineSync() {
    viewModelScope.launch { catalogRepository.downloadFullOfflineCatalog() }
  }

  fun dismissSyncError() {
    catalogRepository.clearSyncError()
  }

  fun openGameDetail(game: GameMetadataEntity) {
    _selectedGame.value = game
  }

  fun closeGameDetail() {
    _selectedGame.value = null
  }

  fun cacheSelectedGameDetails() {
    val current = _selectedGame.value ?: return
    viewModelScope.launch {
      _isCachingSingle.value = true
      val enriched = catalogRepository.enrichSingleGameOnline(current.titleId)
      if (enriched != null) {
        _selectedGame.value = enriched
      }
      _isCachingSingle.value = false
    }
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
