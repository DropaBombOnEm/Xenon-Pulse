package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.discord.DiscordNative
import com.example.data.discord.DiscordPresence
import com.example.model.ProtocolMode
import com.example.service.MonitorService
import com.example.ui.components.ConsoleEditorDialog
import com.example.ui.components.LanScanDialog
import com.example.ui.components.SetupGuideBottomSheet
import com.example.ui.screens.CatalogScreen
import com.example.ui.screens.ConsolesScreen
import com.example.ui.screens.MonitorScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.XenonPulseTheme
import com.example.ui.viewmodel.CatalogViewModel
import com.example.ui.viewmodel.ConsolesViewModel
import com.example.ui.viewmodel.MonitorViewModel

const val ROUTE_MONITOR = "monitor"
const val ROUTE_CATALOG = "catalog"
const val ROUTE_CONSOLES = "consoles"
const val ROUTE_SETTINGS = "settings"

private data class NavTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

private val NAV_TABS =
    listOf(
        NavTab(
            route = ROUTE_MONITOR,
            labelRes = R.string.nav_monitor,
            selectedIcon = Icons.Filled.SportsEsports,
            unselectedIcon = Icons.Outlined.SportsEsports,
            testTag = "nav_tab_monitor",
        ),
        NavTab(
            route = ROUTE_CATALOG,
            labelRes = R.string.nav_catalog,
            selectedIcon = Icons.AutoMirrored.Filled.LibraryBooks,
            unselectedIcon = Icons.AutoMirrored.Outlined.LibraryBooks,
            testTag = "nav_tab_catalog",
        ),
        NavTab(
            route = ROUTE_CONSOLES,
            labelRes = R.string.nav_consoles,
            selectedIcon = Icons.Filled.Router,
            unselectedIcon = Icons.Outlined.Router,
            testTag = "nav_tab_consoles",
        ),
        NavTab(
            route = ROUTE_SETTINGS,
            labelRes = R.string.nav_settings,
            selectedIcon = Icons.Filled.Settings,
            unselectedIcon = Icons.Outlined.Settings,
            testTag = "nav_tab_settings",
        ),
    )

class MainActivity : ComponentActivity() {

  private val notificationPermission =
      registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge(
        statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
    )
    // The monitoring service is a foreground service, so its notification needs permission on 13+.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED) {
      notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val container = (application as XenonPulseApp).container
    // The Discord Social SDK takes its engine context from an Activity.
    DiscordPresence.attach(this)
    setContent {
      XenonPulseTheme {
        XenonPulseRoot(container = container)
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XenonPulseRoot(container: AppContainer) {
  val navController = rememberNavController()
  val navBackStackEntry by navController.currentBackStackEntryAsState()
  val currentDestination = navBackStackEntry?.destination

  val monitorViewModel: MonitorViewModel =
      viewModel(
          factory =
              MonitorViewModel.factory(
                  container.consoleRepository,
                  container.gameCatalogRepository,
                  container.preferencesStore,
              )
      )
  val catalogViewModel: CatalogViewModel =
      viewModel(
          factory =
              CatalogViewModel.factory(
                  container.gameCatalogRepository,
                  container.consoleRepository,
                  container.preferencesStore,
              )
      )
  val consolesViewModel: ConsolesViewModel =
      viewModel(
          factory =
              ConsolesViewModel.factory(
                  container.consoleRepository,
                  container.preferencesStore,
              )
      )

  val monitorState by monitorViewModel.uiState.collectAsStateWithLifecycle()
  val scanProgress by consolesViewModel.scanProgress.collectAsStateWithLifecycle()

  // Keep polling (and therefore Discord presence) alive when the app is not on screen. Android
  // freezes cached processes and Doze suspends their networking, which is what looked like the app
  // "disconnecting"; the foreground service prevents both.
  val monitorContext = LocalContext.current
  // Coming back to the app must re-sync once: artwork and metadata may have changed while it was in
  // the background, and a stale Discord card would otherwise keep the old image until the next tick.
  LifecycleResumeEffect(Unit) {
    monitorViewModel.refreshNow()
    onPauseOrDispose {}
  }
  // The Discord SDK can only attach to a live Activity; start it once composition is up so a
  // recreated process still publishes presence.
  LaunchedEffect(Unit) {
    kotlinx.coroutines.delay(1_200)
    DiscordPresence.retryStart()
  }
  LaunchedEffect(
      monitorState.activeConsole?.id,
      monitorState.isLivePollingEnabled,
      monitorState.resolvedGame?.title,
  ) {
    val console = monitorState.activeConsole
    if (console != null && monitorState.isLivePollingEnabled) {
      MonitorService.start(
          monitorContext,
          monitorState.resolvedGame?.title ?: "Watching ${console.name}",
      )
    } else {
      MonitorService.stop(monitorContext)
    }
  }

  var showSetupGuide by remember { mutableStateOf(false) }
  var showLanScanDialog by remember { mutableStateOf(false) }
  var showQuickAddConsole by remember { mutableStateOf(false) }

  fun navigateToTab(route: String) {
    navController.navigate(route) {
      popUpTo(navController.graph.findStartDestination().id) { saveState = true }
      launchSingleTop = true
      restoreState = true
    }
  }

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useNavigationRail = maxWidth >= 720.dp

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
          CenterAlignedTopAppBar(
              title = {
                Text(
                    text = stringResource(id = R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                )
              },
              actions = {
                IconButton(
                    onClick = { showSetupGuide = true },
                    modifier = Modifier.testTag("topbar_setup_guide_button"),
                ) {
                  Icon(
                      imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                      contentDescription = stringResource(id = R.string.cd_setup_guide),
                  )
                }
              },
              colors =
                  TopAppBarDefaults.centerAlignedTopAppBarColors(
                      containerColor = Color.Transparent,
                      titleContentColor = MaterialTheme.colorScheme.onBackground,
                  ),
          )
        },
        bottomBar = {
          if (!useNavigationRail) {
            NavigationBar(
                windowInsets = WindowInsets.navigationBars,
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
              NAV_TABS.forEach { tab ->
                val selected =
                    currentDestination?.hierarchy?.any { it.route == tab.route } == true
                NavigationBarItem(
                    selected = selected,
                    onClick = { navigateToTab(tab.route) },
                    icon = {
                      Icon(
                          imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                          contentDescription = stringResource(id = tab.labelRes),
                      )
                    },
                    label = { Text(stringResource(id = tab.labelRes)) },
                    modifier = Modifier.testTag(tab.testTag),
                )
              }
            }
          }
        },
    ) { innerPadding ->
      Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        if (useNavigationRail) {
          NavigationRail(
              containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
          ) {
            NAV_TABS.forEach { tab ->
              val selected =
                  currentDestination?.hierarchy?.any { it.route == tab.route } == true
              NavigationRailItem(
                  selected = selected,
                  onClick = { navigateToTab(tab.route) },
                  icon = {
                    Icon(
                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                        contentDescription = stringResource(id = tab.labelRes),
                    )
                  },
                  label = { Text(stringResource(id = tab.labelRes)) },
                  modifier = Modifier.testTag(tab.testTag),
              )
            }
          }
        }

        NavHost(
            navController = navController,
            startDestination = ROUTE_MONITOR,
            modifier = Modifier.weight(1f).fillMaxSize(),
        ) {
          composable(ROUTE_MONITOR) {
            MonitorScreen(
                activeConsole = monitorState.activeConsole,
                savedConsoles = monitorState.savedConsoles,
                connectionStatus = monitorState.connectionStatus,
                pollResult = monitorState.pollResult,
                resolvedGame = monitorState.resolvedGame,
                isEnrichingGame = monitorState.isEnrichingGame,
                isLivePollingEnabled = monitorState.isLivePollingEnabled,
                offlineCatalogCount = monitorState.offlineCatalogCount,
                onRefreshNow = monitorViewModel::refreshNow,
                onToggleLivePolling = monitorViewModel::toggleLivePolling,
                onSelectConsole = monitorViewModel::selectConsole,
                onOpenLanScan = {
                  showLanScanDialog = true
                  consolesViewModel.startLanScan()
                },
                onOpenAddConsole = { showQuickAddConsole = true },
                onOpenSetupGuide = { showSetupGuide = true },
                onEnrichCurrentGame = monitorViewModel::enrichCurrentGameOnline,
                onNavigateToCatalog = { navigateToTab(ROUTE_CATALOG) },
            )
          }

          composable(ROUTE_CATALOG) {
            val searchQuery by catalogViewModel.searchQuery.collectAsStateWithLifecycle()
            val platformFilter by catalogViewModel.platformFilter.collectAsStateWithLifecycle()
            val games by catalogViewModel.games.collectAsStateWithLifecycle()
            val totalCount by catalogViewModel.totalCount.collectAsStateWithLifecycle()
            val xbox360Count by catalogViewModel.xbox360Count.collectAsStateWithLifecycle()
            val ogXboxCount by catalogViewModel.ogXboxCount.collectAsStateWithLifecycle()
            val syncProgress by catalogViewModel.syncProgress.collectAsStateWithLifecycle()
            val lastSyncMs by catalogViewModel.lastSyncMs.collectAsStateWithLifecycle()
            val selectedGame by catalogViewModel.selectedGame.collectAsStateWithLifecycle()
            val isCachingSingle by catalogViewModel.isCachingSingle.collectAsStateWithLifecycle()
            val enrichProgress by catalogViewModel.enrichProgress.collectAsStateWithLifecycle()

            CatalogScreen(
                searchQuery = searchQuery,
                platformFilter = platformFilter,
                games = games,
                totalCount = totalCount,
                xbox360Count = xbox360Count,
                ogXboxCount = ogXboxCount,
                syncProgress = syncProgress,
                lastSyncMs = lastSyncMs,
                selectedGame = selectedGame,
                isCachingSingle = isCachingSingle,
                onSearchChange = catalogViewModel::setSearchQuery,
                onFilterChange = catalogViewModel::setPlatformFilter,
                onStartFullSync = catalogViewModel::startFullOfflineSync,
                onDismissSyncError = catalogViewModel::dismissSyncError,
                onOpenGameDetail = catalogViewModel::openGameDetail,
                onCloseGameDetail = catalogViewModel::closeGameDetail,
                onCacheSelectedDetails = catalogViewModel::cacheSelectedGameDetails,
                enrichProgress = enrichProgress,
                onIndexConsole = catalogViewModel::indexConsole,
                onFetchAllIgdb = catalogViewModel::fetchAllIgdb,
                onFixNames = catalogViewModel::fixNames,
            )
          }

          composable(ROUTE_CONSOLES) {
            val consoles by consolesViewModel.consoles.collectAsStateWithLifecycle()
            val preferences by consolesViewModel.preferences.collectAsStateWithLifecycle()
            val diagnosticResult by consolesViewModel.diagnosticResult.collectAsStateWithLifecycle()
            val isDiagnosing by consolesViewModel.isDiagnosing.collectAsStateWithLifecycle()

            ConsolesScreen(
                consoles = consoles,
                preferences = preferences,
                diagnosticResult = diagnosticResult,
                isDiagnosing = isDiagnosing,
                onSelectConsole = consolesViewModel::selectActiveConsole,
                onSaveConsole = { id, name, ip, xPort, aPort, user, pass, mode ->
                  consolesViewModel.saveConsole(id, name, ip, xPort, aPort, user, pass, mode)
                },
                onDeleteConsole = consolesViewModel::deleteConsole,
                onRunDiagnostics = consolesViewModel::runDiagnostics,
                onClearDiagnostics = consolesViewModel::clearDiagnostics,
                onOpenLanScan = {
                  showLanScanDialog = true
                  consolesViewModel.startLanScan()
                },
                onSetPollingInterval = consolesViewModel::setPollingIntervalSeconds,
                onSetAutoEnrich = consolesViewModel::setAutoEnrichOnline,
                onOpenSetupGuide = { showSetupGuide = true },
            )
          }

          composable(ROUTE_SETTINGS) {
            val discordSettings by consolesViewModel.discordSettings.collectAsStateWithLifecycle()
            val discordStatus by DiscordNative.status.collectAsStateWithLifecycle()
            val igdbSettings by consolesViewModel.igdbSettings.collectAsStateWithLifecycle()

            SettingsScreen(
                discordSettings = discordSettings,
                discordStatus = discordStatus,
                onUpdateDiscord = consolesViewModel::updateDiscord,
                igdbSettings = igdbSettings,
                onUpdateIgdb = consolesViewModel::updateIgdb,
            )
          }
        }
      }
    }
  }

  if (showSetupGuide) {
    SetupGuideBottomSheet(onDismiss = { showSetupGuide = false })
  }

  if (showLanScanDialog) {
    LanScanDialog(
        scanProgress = scanProgress,
        onStartScan = { consolesViewModel.startLanScan() },
        onSelectConsole = { discovered ->
          // Re-adding a console from a scan must not overwrite the protocol the user chose for it.
          val existing =
              consolesViewModel.consoles.value.firstOrNull {
                it.ipAddress == discovered.ipAddress
              }
          val mode =
              existing?.resolvedProtocolMode()
                  ?: when {
                    discovered.hasAuroraHttp && discovered.hasXbdm -> ProtocolMode.AUTO
                    discovered.hasAuroraHttp -> ProtocolMode.AURORA_HTTP
                    else -> ProtocolMode.XBDM_TCP
                  }
          consolesViewModel.saveConsole(
              id = existing?.id ?: 0,
              name = existing?.name ?: "Xbox 360 (${discovered.ipAddress})",
              ip = discovered.ipAddress,
              xbdmPort = discovered.xbdmPort,
              auroraPort = discovered.auroraPort,
              auroraUser = existing?.auroraUsername ?: "xboxhttp",
              auroraPassword = existing?.auroraPassword ?: "xboxhttp",
              protocolMode = mode,
              setActive = true,
          )
          showLanScanDialog = false
          consolesViewModel.clearLanScan()
        },
        onDismiss = {
          showLanScanDialog = false
          consolesViewModel.clearLanScan()
        },
    )
  }

  if (showQuickAddConsole) {
    ConsoleEditorDialog(
        onSave = { name, ip, xPort, aPort, user, pass, mode ->
          monitorViewModel.saveQuickConsole(name, ip, xPort, aPort, user, pass, mode)
          showQuickAddConsole = false
        },
        onDismiss = { showQuickAddConsole = false },
    )
  }
}
