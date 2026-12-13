package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DiscFull
import androidx.compose.material.icons.outlined.Gamepad
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.WifiFind
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.isHostTitleId
import com.example.data.local.ConsoleProfileEntity
import com.example.data.local.GameMetadataEntity
import com.example.model.ConnectionStatus
import com.example.model.ConsolePollResult
import com.example.model.ConsoleTelemetry
import com.example.model.GamePlatform
import com.example.ui.components.GameCover
import com.example.ui.components.CapabilityChip
import com.example.ui.components.ConnectionPulseDot
import com.example.ui.components.PlatformBadge
import com.example.ui.theme.MonoFontFamily

@Composable
fun MonitorScreen(
    activeConsole: ConsoleProfileEntity?,
    savedConsoles: List<ConsoleProfileEntity>,
    connectionStatus: ConnectionStatus,
    pollResult: ConsolePollResult?,
    resolvedGame: GameMetadataEntity?,
    isEnrichingGame: Boolean,
    isLivePollingEnabled: Boolean,
    offlineCatalogCount: Int,
    onRefreshNow: () -> Unit,
    onToggleLivePolling: () -> Unit,
    onSelectConsole: (Long) -> Unit,
    onOpenLanScan: () -> Unit,
    onOpenAddConsole: () -> Unit,
    onOpenSetupGuide: () -> Unit,
    onEnrichCurrentGame: () -> Unit,
    onNavigateToCatalog: () -> Unit,
    modifier: Modifier = Modifier,
) {
  BoxWithConstraints(
      modifier = modifier.fillMaxSize(),
      contentAlignment = Alignment.TopCenter,
  ) {
    val isWideLayout = maxWidth >= 760.dp

    Column(
        modifier =
            Modifier.widthIn(max = 1040.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      if (activeConsole == null) {
        DisconnectedOnboardingView(
            offlineCatalogCount = offlineCatalogCount,
            onOpenLanScan = onOpenLanScan,
            onOpenAddConsole = onOpenAddConsole,
            onOpenSetupGuide = onOpenSetupGuide,
            onNavigateToCatalog = onNavigateToCatalog,
        )
      } else {
        ActiveConsoleHeaderCard(
            activeConsole = activeConsole,
            savedConsoles = savedConsoles,
            connectionStatus = connectionStatus,
            isLivePollingEnabled = isLivePollingEnabled,
            onRefreshNow = onRefreshNow,
            onToggleLivePolling = onToggleLivePolling,
            onSelectConsole = onSelectConsole,
            onOpenSetupGuide = onOpenSetupGuide,
        )

        if (connectionStatus is ConnectionStatus.Error) {
          ConnectionErrorCard(
              error = connectionStatus,
              onRetry = onRefreshNow,
              onOpenSetupGuide = onOpenSetupGuide,
          )
        }

        if (pollResult != null) {
          if (isWideLayout) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top,
            ) {
              Column(
                  modifier = Modifier.weight(1.15f),
                  verticalArrangement = Arrangement.spacedBy(16.dp),
              ) {
                GameHeroCard(
                    poll = pollResult,
                    game = resolvedGame,
                    isEnrichingGame = isEnrichingGame,
                    onEnrichCurrentGame = onEnrichCurrentGame,
                )
              }
              Column(
                  modifier = Modifier.weight(1f),
                  verticalArrangement = Arrangement.spacedBy(16.dp),
              ) {
                GameCapabilitiesAndMetadataCard(poll = pollResult, game = resolvedGame)
                RuntimeAndTelemetryCard(poll = pollResult, telemetry = pollResult.telemetry)
              }
            }
          } else {
            GameHeroCard(
                poll = pollResult,
                game = resolvedGame,
                isEnrichingGame = isEnrichingGame,
                onEnrichCurrentGame = onEnrichCurrentGame,
            )
            GameCapabilitiesAndMetadataCard(poll = pollResult, game = resolvedGame)
            RuntimeAndTelemetryCard(poll = pollResult, telemetry = pollResult.telemetry)
          }
        } else if (connectionStatus is ConnectionStatus.Connecting) {
          Card(
              colors =
                  CardDefaults.cardColors(
                      containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                  ),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
              CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Connecting to ${activeConsole.ipAddress}…",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Querying ${activeConsole.resolvedProtocolMode().label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
      }
      Spacer(modifier = Modifier.height(12.dp))
    }
  }
}

@Composable
private fun DisconnectedOnboardingView(
    offlineCatalogCount: Int,
    onOpenLanScan: () -> Unit,
    onOpenAddConsole: () -> Unit,
    onOpenSetupGuide: () -> Unit,
    onNavigateToCatalog: () -> Unit,
) {
  Card(
      shape = MaterialTheme.shapes.large,
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      Box(modifier = Modifier.fillMaxWidth().height(190.dp)) {
        Image(
            painter = painterResource(id = R.drawable.img_console_hero_1797128449199),
            contentDescription = stringResource(id = R.string.cd_console_hero),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier =
                Modifier.fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors =
                                listOf(
                                    Color.Transparent,
                                    MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.96f),
                                )
                        )
                    )
        )
        Column(
            modifier = Modifier.align(Alignment.BottomStart).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Text(
              text = "Modded Xbox 360 LAN Monitor",
              style = MaterialTheme.typography.headlineSmall,
          )
          Text(
              text = "Live Xbox 360 & Backwards-Compatible OG Xbox Game Inspector",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      Column(
          modifier = Modifier.fillMaxWidth().padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Text(
            text =
                "Connect over Wi-Fi/LAN to a console running DashLaunch xbdm.xex (Port 730) or Aurora Nova (Port 9999).",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Button(
              onClick = onOpenLanScan,
              modifier = Modifier.weight(1f).height(48.dp).testTag("onboarding_scan_lan_button"),
          ) {
            Icon(
                imageVector = Icons.Outlined.WifiFind,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("Scan LAN")
          }
          FilledTonalButton(
              onClick = onOpenAddConsole,
              modifier = Modifier.weight(1f).height(48.dp).testTag("onboarding_add_ip_button"),
          ) {
            Text("Enter IP")
          }
        }

        OutlinedButton(
            onClick = onOpenSetupGuide,
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("onboarding_setup_guide_button"),
        ) {
          Icon(
              imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text("Console Setup & Requirements Guide")
        }
      }
    }
  }

  Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = "Offline Game Database",
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            text =
                if (offlineCatalogCount <= 10) {
                  "Only built-in system IDs cached. Sync while online for offline LAN lookups."
                } else {
                  "$offlineCatalogCount titles ready for offline LAN resolution."
                },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Spacer(modifier = Modifier.width(12.dp))
      TextButton(
          onClick = onNavigateToCatalog,
          modifier = Modifier.testTag("onboarding_open_catalog_button"),
      ) {
        Text(if (offlineCatalogCount <= 10) "Sync Now" else "Browse")
      }
    }
  }
}

@Composable
private fun ActiveConsoleHeaderCard(
    activeConsole: ConsoleProfileEntity,
    savedConsoles: List<ConsoleProfileEntity>,
    connectionStatus: ConnectionStatus,
    isLivePollingEnabled: Boolean,
    onRefreshNow: () -> Unit,
    onToggleLivePolling: () -> Unit,
    onSelectConsole: (Long) -> Unit,
    onOpenSetupGuide: () -> Unit,
) {
  var showConsoleMenu by remember { mutableStateOf(false) }

  Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Box {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
          Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            ConnectionPulseDot(status = connectionStatus)
            Text(
                text = activeConsole.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (savedConsoles.size > 1) {
              TextButton(
                  onClick = { showConsoleMenu = true },
                  contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                  modifier = Modifier.testTag("switch_console_button"),
              ) {
                Text("Switch", style = MaterialTheme.typography.bodySmall)
              }
            }
          }
          // Show the configured mode first: the transport can fall back (Auto → XBDM) without the
          // user's selection changing, which used to look like the app re-wiring itself.
          val modeLabel = activeConsole.resolvedProtocolMode().label
          val statusSubtitle =
              when (connectionStatus) {
                is ConnectionStatus.Connected ->
                    "${activeConsole.ipAddress} • $modeLabel · ${connectionStatus.protocolLabel}"
                is ConnectionStatus.Connecting ->
                    "${activeConsole.ipAddress} • $modeLabel · Connecting…"
                is ConnectionStatus.Reconnecting ->
                    "${activeConsole.ipAddress} • $modeLabel · Reconnecting…"
                is ConnectionStatus.Error ->
                    "${activeConsole.ipAddress} • $modeLabel · Offline / Unreachable"
                is ConnectionStatus.Disconnected -> "${activeConsole.ipAddress} • $modeLabel"
              }
          Text(
              text = statusSubtitle,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        DropdownMenu(
            expanded = showConsoleMenu,
            onDismissRequest = { showConsoleMenu = false },
        ) {
          savedConsoles.forEach { console ->
            DropdownMenuItem(
                text = {
                  Text("${console.name} (${console.ipAddress})")
                },
                onClick = {
                  showConsoleMenu = false
                  onSelectConsole(console.id)
                },
            )
          }
        }
      }

      Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = onToggleLivePolling,
            modifier = Modifier.testTag("toggle_live_polling_button"),
        ) {
          Icon(
              imageVector =
                  if (isLivePollingEnabled) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
              contentDescription =
                  if (isLivePollingEnabled) "Pause live polling" else "Resume live polling",
              tint =
                  if (isLivePollingEnabled) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        IconButton(
            onClick = onRefreshNow,
            modifier = Modifier.testTag("refresh_now_button"),
        ) {
          Icon(
              imageVector = Icons.Outlined.Refresh,
              contentDescription = stringResource(id = R.string.cd_refresh_now),
          )
        }
        IconButton(
            onClick = onOpenSetupGuide,
            modifier = Modifier.testTag("header_setup_guide_button"),
        ) {
          Icon(
              imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
              contentDescription = stringResource(id = R.string.cd_setup_guide),
          )
        }
      }
    }
  }
}

@Composable
private fun ConnectionErrorCard(
    error: ConnectionStatus.Error,
    onRetry: () -> Unit,
    onOpenSetupGuide: () -> Unit,
) {
  Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
  ) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text(
          text = error.message,
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onErrorContainer,
      )
      Text(
          text = error.troubleshootingHint,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f),
      )
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onRetry, modifier = Modifier.testTag("retry_connection_button")) {
          Text("Retry")
        }
        OutlinedButton(
            onClick = onOpenSetupGuide,
            modifier = Modifier.testTag("error_setup_guide_button"),
        ) {
          Text("Setup Guide", color = MaterialTheme.colorScheme.onErrorContainer)
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GameHeroCard(
    poll: ConsolePollResult,
    game: GameMetadataEntity?,
    isEnrichingGame: Boolean,
    onEnrichCurrentGame: () -> Unit,
) {
  val platform = game?.resolvedPlatform() ?: if (poll.isXeFuActive) GamePlatform.OG_XBOX else GamePlatform.UNKNOWN
  val displayTitle =
      game?.title
          ?: poll.auroraReportedName
          ?: if (poll.isXeFuActive) "Original Xbox Title (XeFu)" else "Title ${poll.titleId}"

  Card(
      shape = MaterialTheme.shapes.large,
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(modifier = Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
      Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(16.dp),
          verticalAlignment = Alignment.Top,
      ) {
        Box(
            modifier =
                Modifier.width(104.dp)
                    .aspectRatio(0.72f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
          GameCover(
              boxartUrl = game?.boxartUrl,
              platform = platform,
              sourceTag = game?.sourceTag.orEmpty(),
              iconSize = 40.dp,
              isXeFuActive = poll.isXeFuActive,
          )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          PlatformBadge(platform = platform, isXeFuActive = poll.isXeFuActive)
          Text(
              text = displayTitle,
              style = MaterialTheme.typography.headlineSmall,
              maxLines = 3,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.testTag("active_game_title"),
          )
          FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(6.dp),
            ) {
              Text(
                  text = "TID: ${poll.titleId}",
                  style = MaterialTheme.typography.labelMedium,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
            if (!poll.mediaId.isNullOrBlank()) {
              Surface(
                  color = MaterialTheme.colorScheme.surfaceContainerHigh,
                  shape = RoundedCornerShape(6.dp),
              ) {
                Text(
                    text = "MID: ${poll.mediaId}",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
              }
            }
          }
        }
      }

      AnimatedVisibility(
          visible = game == null || !game.isDetailsCached,
          enter = fadeIn(),
          exit = fadeOut(),
      ) {
        FilledTonalButton(
            onClick = onEnrichCurrentGame,
            enabled = !isEnrichingGame,
            modifier = Modifier.fillMaxWidth().height(44.dp).testTag("enrich_current_game_button"),
        ) {
          if (isEnrichingGame) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Fetching Online Metadata…")
          } else {
            Icon(
                imageVector = Icons.Outlined.CloudDownload,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("Download Metadata & Cover Offline")
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GameCapabilitiesAndMetadataCard(
    poll: ConsolePollResult,
    game: GameMetadataEntity?,
) {
  Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
          text = "Game Information & Capabilities",
          style = MaterialTheme.typography.titleMedium,
      )

      // A compat host is never a real title, so it must not show 360 title-update chips.
      val isCompatHost =
          poll.isXeFuActive ||
              game?.isBackwardsCompatOg == true ||
              isHostTitleId(poll.titleId)

      FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (isCompatHost) {
          CapabilityChip(
              icon = Icons.Outlined.Gamepad,
              label = "XeFu OG Backwards Compat",
              highlighted = true,
              accentColor = MaterialTheme.colorScheme.secondary,
          )
        }
        if (!poll.discRegion.isNullOrBlank()) {
          CapabilityChip(
              icon = Icons.Outlined.Public,
              label = poll.discRegion,
          )
        }
        if ((poll.discNumber ?: -1) >= 0) {
          CapabilityChip(
              icon = Icons.Outlined.DiscFull,
              label = "Disc ${poll.discNumber!! + 1}",
          )
        }
        if (game?.supportsSystemLink == true) {
          CapabilityChip(
              icon = Icons.Outlined.Lan,
              label = "System Link / LiNK",
              highlighted = true,
              accentColor = MaterialTheme.colorScheme.primary,
          )
        }
        if (!isCompatHost && (game?.titleUpdatesCount ?: 0) > 0) {
          CapabilityChip(
              icon = Icons.Outlined.SystemUpdate,
              label = "${game?.titleUpdatesCount} Title Updates",
          )
        }
        if (!isCompatHost && !poll.titleUpdateVersion.isNullOrBlank()) {
          CapabilityChip(
              icon = Icons.Outlined.SystemUpdate,
              label = "Active TU v${poll.titleUpdateVersion}",
              highlighted = true,
          )
        }
        val discLabel = poll.discInfo.orEmpty()
        if (discLabel.isNotBlank()) {
          CapabilityChip(
              icon = Icons.Outlined.DiscFull,
              label = if (discLabel.startsWith("Disc")) discLabel else "Disc $discLabel",
          )
        }
        if (!game?.userRating.isNullOrBlank()) {
          CapabilityChip(
              icon = Icons.Outlined.Star,
              label = "Rating ${game.userRating}",
              highlighted = true,
              accentColor = MaterialTheme.colorScheme.tertiary,
          )
        }
        if (game?.isDetailsCached == true) {
          CapabilityChip(
              icon = Icons.Outlined.Storage,
              label = "Cached Offline",
          )
        }
      }

      val desc = game?.fullDescription ?: game?.shortDescription
      if (!desc.isNullOrBlank()) {
        TextBlock(title = "Summary", body = desc)
      } else {
        Text(
            text =
                "Synopsis not yet cached locally. Sync the offline database or tap Download Metadata above while online.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      // IGDB's `storyline` is a sparse, optional field: it is shown when present and skipped when
      // absent (most titles only carry a summary), never duplicated.
      val storyline = game?.storyline?.takeIf { it.isNotBlank() && it != desc }
      if (storyline != null) {
        TextBlock(title = "Story", body = storyline)
      }

      if (game != null) {
        MetadataTable(
            "Developer" to game.developer,
            "Publisher" to game.publisher,
            "Release Date" to game.releaseDate,
            "Genres" to game.genreList().joinToString(" • ").ifBlank { null },
            "Themes" to game.themes.ifBlank { null },
            "Game Modes" to game.gameModes.ifBlank { null },
            "Perspective" to game.playerPerspectives.ifBlank { null },
            "Platforms" to game.platforms.ifBlank { null },
            "Keywords" to game.keywords.ifBlank { null },
            "Also known as" to game.alternateTitles.ifBlank { null },
            "IGDB Rating" to
                game.igdbRating?.let { String.format(java.util.Locale.US, "%.1f / 100", it) },
        )
      }
    }
  }
}

@Composable
private fun MetadataRow(label: String, value: String?, striped: Boolean) {
  if (value.isNullOrBlank()) return
  Row(
      modifier =
          Modifier.fillMaxWidth()
              .clip(RoundedCornerShape(8.dp))
              .background(
                  if (striped) MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f)
                  else Color.Transparent
              )
              .padding(horizontal = 8.dp, vertical = 6.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
        text = label,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
    )
    Spacer(modifier = Modifier.width(12.dp))
    Text(
        text = value,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.End,
        modifier = Modifier.weight(1f, fill = false),
    )
  }
}

/**
 * Zebra-striped key/value table. Blank values are dropped *before* the stripe index is assigned, so
 * a missing IGDB field (keywords, alt titles) does not flip the alternation for every row after it.
 */
@Composable
private fun MetadataTable(vararg rows: Pair<String, String?>) {
  Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    rows
        .filter { !it.second.isNullOrBlank() }
        .forEachIndexed { index, row -> MetadataRow(row.first, row.second, striped = index % 2 == 1) }
  }
}

@Composable
private fun TextBlock(title: String, body: String) {
  Column(
      modifier =
          Modifier.fillMaxWidth()
              .clip(RoundedCornerShape(8.dp))
              .background(MaterialTheme.colorScheme.surfaceContainerLow)
              .padding(horizontal = 8.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Text(text = title, style = MaterialTheme.typography.titleSmall)
    Text(
        text = body,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuntimeAndTelemetryCard(
    poll: ConsolePollResult,
    telemetry: ConsoleTelemetry?,
) {
  Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
          text = "Console Runtime & Telemetry",
          style = MaterialTheme.typography.titleMedium,
      )

      val executablePath = poll.executablePath
      if (!executablePath.isNullOrBlank()) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(10.dp),
        ) {
          Column(
              modifier = Modifier.fillMaxWidth().padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Text(
                text = "ACTIVE EXECUTABLE",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text =
                    if (executablePath.contains("Package_", ignoreCase = true)) {
                      "Installed package • ${executablePath.substringAfterLast('\\')}"
                    } else {
                      executablePath.removePrefix("\\Device\\Harddisk0\\").removePrefix("\\Device\\")
                    },
                style = MaterialTheme.typography.labelMedium,
                fontFamily = MonoFontFamily,
            )
            if (!poll.identificationRoute.isNullOrBlank()) {
              Spacer(modifier = Modifier.height(4.dp))
              Text(
                  text = "IDENTIFIED VIA",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Text(
                  text = poll.identificationRoute,
                  style = MaterialTheme.typography.labelMedium,
                  fontFamily = MonoFontFamily,
              )
            }
          }
        }
      }

      if (telemetry != null) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          telemetry.cpuTempC?.let {
            CapabilityChip(Icons.Outlined.Thermostat, "CPU ${it.toInt()}°C")
          }
          telemetry.gpuTempC?.let {
            CapabilityChip(Icons.Outlined.Thermostat, "GPU ${it.toInt()}°C")
          }
          telemetry.caseTempC?.let {
            CapabilityChip(Icons.Outlined.Thermostat, "Case ${it.toInt()}°C")
          }
          telemetry.memoryTempC?.let {
            CapabilityChip(Icons.Outlined.Memory, "eDRAM ${it.toInt()}°C")
          }
          telemetry.gamertag?.let { tag ->
            val scoreSuffix = telemetry.gamerscore?.let { " ($it G)" }.orEmpty()
            CapabilityChip(Icons.Outlined.Person, "$tag$scoreSuffix", highlighted = true)
          }
        }

        if (telemetry.ramFreeMb != null && telemetry.ramTotalMb != null && telemetry.ramTotalMb > 0) {
          val used = (telemetry.ramTotalMb - telemetry.ramFreeMb).coerceAtLeast(0)
          val ratio = used.toFloat() / telemetry.ramTotalMb.toFloat()
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                  text = "Console Memory",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Text(
                  text = "$used / ${telemetry.ramTotalMb} MB",
                  style = MaterialTheme.typography.labelSmall,
              )
            }
            LinearProgressIndicator(
                progress = { ratio.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
            )
          }
        }

        MetadataTable(
            "Motherboard" to telemetry.motherboard,
            "Kernel / Dash" to telemetry.kernelVersion,
        )
      } else {
        Text(
            text =
                "Connected via XBDM. Enable Aurora Nova (Port 9999) for live CPU/GPU temperatures, RAM usage, and signed-in profile telemetry.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}
