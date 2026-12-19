package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Gamepad
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.MediaStore
import com.example.data.TitleMetadata
import com.example.data.local.GameMetadataEntity
import com.example.model.EnrichProgress
import com.example.model.GamePlatform
import com.example.ui.components.MetaRow
import com.example.ui.components.ScreenshotStrip
import com.example.ui.components.ScreenshotViewer
import com.example.ui.components.VideoPlayerDialog
import com.example.ui.components.VideoStrip
import com.example.ui.components.extraRows
import com.example.ui.components.ratingRows
import com.example.ui.components.releaseDateRows
import com.example.ui.components.similarRows
import com.example.ui.components.GameCover
import com.example.ui.viewmodel.CatalogViewMode
import com.example.ui.components.CapabilityChip
import com.example.ui.components.MetadataTable
import com.example.ui.components.PlatformBadge
import com.example.ui.components.TextBlock
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(
    searchQuery: String,
    platformFilter: GamePlatform?,
    games: List<GameMetadataEntity>,
    totalCount: Int,
    xbox360FamilyCount: Int,
    ogXboxCount: Int,
    viewMode: CatalogViewMode,
    onViewModeChange: (CatalogViewMode) -> Unit,
    installedCount: Int,
    onRetryUnresolved: () -> Unit,
    selectedGame: GameMetadataEntity?,
    onSearchChange: (String) -> Unit,
    onFilterChange: (GamePlatform?) -> Unit,
    onOpenGameDetail: (GameMetadataEntity) -> Unit,
    onCloseGameDetail: () -> Unit,
    enrichProgress: EnrichProgress,
    onIndexConsole: () -> Unit,
    onFixNames: () -> Unit,
    modifier: Modifier = Modifier,
) {
  BoxWithConstraints(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(modifier = Modifier.widthIn(max = 960.dp).fillMaxSize()) {
      // Pinned above the list so the mode toggle and search stay visible while scrolling.
      Column(
          modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        ViewToggleRow(viewMode = viewMode, onViewModeChange = onViewModeChange)
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Search game name, Title ID, or developer") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
              if (searchQuery.isNotEmpty()) {
                IconButton(onClick = { onSearchChange("") }) {
                  Icon(Icons.Outlined.Close, contentDescription = "Clear search")
                }
              }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("catalog_search_input"),
        )
      }

      LazyColumn(
          modifier = Modifier.weight(1f).fillMaxWidth(),
          contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        item {
          OfflineSyncHeaderCard(
            totalCount = totalCount,
            xbox360FamilyCount = xbox360FamilyCount,
            ogXboxCount = ogXboxCount,
            installedCount = installedCount,
            enrichProgress = enrichProgress,
            onIndexConsole = onIndexConsole,
            onFixNames = onFixNames,
            onRetryUnresolved = onRetryUnresolved,
        )
      }

      item {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          val filters =
              listOf<Pair<GamePlatform?, String>>(
                  null to "All",
                  GamePlatform.XBOX_360 to "Xbox 360",
                  GamePlatform.OG_XBOX to "OG Xbox",
                  GamePlatform.XBLA to "XBLA",
                  GamePlatform.INDIE to "Indie",
                  GamePlatform.HOMEBREW to "Homebrew",
              )
          filters.forEach { (platform, label) ->
            FilterChip(
                selected = platformFilter == platform,
                onClick = { onFilterChange(platform) },
                label = { Text(label) },
                modifier = Modifier.testTag("catalog_filter_${platform?.name ?: "ALL"}"),
            )
          }
        }
      }

      if (games.isEmpty()) {
        item {
          if (viewMode == CatalogViewMode.LIBRARY) {
            LibraryEmptyCard()
          } else {
            Card(
                colors =
                    CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
              Column(
                  modifier = Modifier.fillMaxWidth().padding(24.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                    imageVector = Icons.Outlined.Storage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(36.dp),
                )
                Text("No matching games in offline catalog", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "Every Xbox / Xbox 360 / XBLA / Indie title ships with the app - search above, or connect a console and tap Index Console.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
      } else {
        items(games, key = { it.titleId }) { game ->
          CatalogGameRow(
              game = game,
              onClick = { onOpenGameDetail(game) },
          )
        }
      }
      }
    }
  }

  if (selectedGame != null) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onCloseGameDetail,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
      GameDetailSheetContent(
          game = selectedGame,
          onClose = onCloseGameDetail,
      )
    }
  }
}

@Composable
private fun ViewToggleRow(
    viewMode: CatalogViewMode,
    onViewModeChange: (CatalogViewMode) -> Unit,
) {
  Surface(
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
      shape = RoundedCornerShape(12.dp),
      modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      CatalogViewMode.entries.forEach { mode ->
        val selected = viewMode == mode
        val label = if (mode == CatalogViewMode.LIBRARY) "Library" else "Catalog"
        Surface(
            color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
            contentColor =
                if (selected) {
                  MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                  MaterialTheme.colorScheme.onSurfaceVariant
                },
            shape = RoundedCornerShape(8.dp),
            modifier =
                Modifier.weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onViewModeChange(mode) }
                    .testTag("view_mode_${mode.name.lowercase()}"),
        ) {
          Text(
              text = label,
              style = MaterialTheme.typography.labelLarge,
              fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
              textAlign = TextAlign.Center,
              modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun LibraryEmptyCard() {
  Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(
          imageVector = Icons.Outlined.Gamepad,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(36.dp),
      )
      Text("Your Library is empty", style = MaterialTheme.typography.titleSmall)
      Text(
          text = "Games found on a console appear here. Connect on the Xbox tab and tap Index Console, or use the toggle above to browse the full catalogue that ships with the app.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OfflineSyncHeaderCard(
    totalCount: Int,
    xbox360FamilyCount: Int,
    ogXboxCount: Int,
    enrichProgress: EnrichProgress,
    installedCount: Int,
    onRetryUnresolved: () -> Unit,
    onIndexConsole: () -> Unit,
    onFixNames: () -> Unit,
) {
  Card(
      shape = MaterialTheme.shapes.large,
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text("Offline LAN Library", style = MaterialTheme.typography.titleLarge)
          Text(
              text = "Every Xbox, Xbox 360, XBLA and Indie title is bundled - nothing to download",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        StatTile(label = "In Library", value = installedCount.toString(), modifier = Modifier.weight(1f))
        StatTile(label = "Full Catalog", value = totalCount.toString(), modifier = Modifier.weight(1f))
      }

      Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        StatTile(label = "Xbox 360", value = xbox360FamilyCount.toString(), modifier = Modifier.weight(1f))
        StatTile(label = "OG Xbox", value = ogXboxCount.toString(), modifier = Modifier.weight(1f))
      }

      FlowRow(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedButton(
            onClick = onIndexConsole,
            enabled = !enrichProgress.isRunning,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            modifier = Modifier.weight(1f).height(48.dp).testTag("index_console_button"),
        ) {
          Icon(Icons.Outlined.Gamepad, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(8.dp))
          Text("Index Console")
        }
        OutlinedButton(
            onClick = onFixNames,
            enabled = !enrichProgress.isRunning,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            modifier = Modifier.weight(1f).height(48.dp).testTag("fix_names_button"),
        ) {
          Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(8.dp))
          Text("Fix Names")
        }
        OutlinedButton(
            onClick = onRetryUnresolved,
            enabled = !enrichProgress.isRunning && enrichProgress.unresolvedCount > 0,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            modifier = Modifier.weight(1f).height(48.dp).testTag("retry_unresolved_button"),
        ) {
          Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(8.dp))
          Text("Retry Unresolved")
        }
      }

      if (enrichProgress.errorMessage != null) {
        Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(10.dp)) {
          Text(
              text = enrichProgress.errorMessage,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onErrorContainer,
              modifier = Modifier.fillMaxWidth().padding(12.dp),
          )
        }
      } else if (enrichProgress.isRunning || enrichProgress.done > 0) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(
              text = enrichProgress.stageLabel.ifBlank { "Working…" },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.primary,
          )
          if (enrichProgress.total > 0) {
            LinearProgressIndicator(
                progress = { enrichProgress.done.toFloat() / enrichProgress.total },
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
  Surface(
      color = MaterialTheme.colorScheme.surfaceContainer,
      shape = RoundedCornerShape(12.dp),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      modifier = modifier,
  ) {
    Column(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Text(text = value, style = MaterialTheme.typography.titleLarge)
      Text(
          text = label,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
private fun CatalogGameRow(game: GameMetadataEntity, onClick: () -> Unit) {
  val platform = game.resolvedPlatform()
  Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      modifier =
          Modifier.fillMaxWidth()
              .clickable(onClick = onClick)
              .testTag("catalog_game_${game.titleId}"),
  ) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
          modifier =
              Modifier.width(52.dp)
                  .aspectRatio(0.72f)
                  .clip(RoundedCornerShape(8.dp))
                  .background(MaterialTheme.colorScheme.surfaceContainerHighest),
          contentAlignment = Alignment.Center,
      ) {
        GameCover(
            boxartUrl = game.boxartUrl,
            platform = platform,
            sourceTag = game.sourceTag,
            iconSize = 24.dp,
            titleId = game.titleId,
        )
      }

      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = game.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          PlatformBadge(platform = platform, isXeFuActive = game.isBackwardsCompatOg)
          Text(
              text = game.titleId,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (game.supportsSystemLink) {
            Text(
                text = "LiNK",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
          }
        }
      }
    }
  }
}

/** "A", "A & B" or "A, B & C" - a deduped row keeps its alternate title ids here. */
private fun titleIdsLabel(canonical: String, alternates: String): String {
  val all = listOf(canonical) + alternates.split(',').map { it.trim() }.filter { it.isNotEmpty() }
  return when (all.size) {
    1 -> all[0]
    2 -> "${all[0]} & ${all[1]}"
    else -> all.dropLast(1).joinToString(", ") + " & " + all.last()
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GameDetailSheetContent(
    game: GameMetadataEntity,
    onClose: () -> Unit,
) {
  Column(
      modifier =
          Modifier.fillMaxWidth()
              .verticalScroll(rememberScrollState())
              .padding(horizontal = 20.dp)
              .padding(bottom = 28.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Box(
        modifier =
            Modifier.width(132.dp)
                .aspectRatio(0.72f)
                .clip(RoundedCornerShape(12.dp))
                .align(Alignment.CenterHorizontally),
        contentAlignment = Alignment.Center,
    ) {
      GameCover(
          boxartUrl = game.boxartUrl,
          platform = game.resolvedPlatform(),
          sourceTag = game.sourceTag,
          isXeFuActive = game.isBackwardsCompatOg,
          titleId = game.titleId,
      )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PlatformBadge(
            platform = game.resolvedPlatform(),
            isXeFuActive = game.isBackwardsCompatOg,
        )
        Text(text = game.title, style = MaterialTheme.typography.headlineSmall)
        val titleIds = titleIdsLabel(game.titleId, game.alternateTitleIds)
        val titleIdsPrefix = if (game.alternateTitleIds.isBlank()) "Title ID: " else "Title IDs: "
        Text(
            text = titleIdsPrefix + titleIds,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      IconButton(onClick = onClose) {
        Icon(Icons.Outlined.Close, contentDescription = "Close game details")
      }
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      if (game.isBackwardsCompatOg) {
        CapabilityChip(
            Icons.Outlined.Gamepad,
            "XeFu OG Backwards Compat",
            highlighted = true,
            accentColor = MaterialTheme.colorScheme.secondary,
        )
      }
      if (game.supportsSystemLink) {
        CapabilityChip(Icons.Outlined.Lan, "System Link / LiNK", highlighted = true)
      }
      if (game.titleUpdatesCount > 0) {
        CapabilityChip(Icons.Outlined.SystemUpdate, "${game.titleUpdatesCount} Title Updates")
      }
      if (game.isDetailsCached) {
        CapabilityChip(Icons.Outlined.Storage, "Full Details Cached")
      }
      if (!game.userRating.isNullOrBlank()) {
        CapabilityChip(
            Icons.Outlined.Star,
            "Rating ${game.userRating}",
            highlighted = true,
            accentColor = MaterialTheme.colorScheme.tertiary,
        )
      }
    }

    val desc = game.fullDescription ?: game.shortDescription
    if (!desc.isNullOrBlank()) {
      TextBlock(title = "Summary", body = desc)
    }

    val storyline = game.storyline?.takeIf { it.isNotBlank() && it != desc }
    if (storyline != null) {
      TextBlock(title = "Story", body = storyline)
    }

    // The bundled asset carries IGDB's fuller record - ratings, ESRB, engine, series, multiplayer,
    // per-console release dates, similar games, screenshots and videos - all shown offline.
    val bundleContext = LocalContext.current
    val bundled = remember(game.titleId) { TitleMetadata.forTitle(bundleContext, game.titleId) }
    var viewerIndex by remember { mutableStateOf<Int?>(null) }
    var playingVideo by remember { mutableStateOf<String?>(null) }

    // Local-first media: bundled screenshots/thumbnails load as file:// URIs (offline); anything not
    // in the pack falls back to the remote IGDB/YouTube URL.
    val shots =
        remember(bundleContext, bundled, game.titleId) {
          bundled
              ?.screenshots
              ?.mapIndexed { index, id ->
                MediaStore.localScreenshotUri(bundleContext, game.titleId, id)
                    ?: bundled.screenshotUrls[index]
              }
              .orEmpty()
        }

    if (bundled != null) {
      ScreenshotStrip(urls = shots, onOpen = { index -> viewerIndex = index })
      VideoStrip(
          videoIds = bundled.videos,
          onPlay = { id -> playingVideo = id },
          titleId = game.titleId,
      )
    }

    val facts = bundled
    val showsReleaseDates = facts != null && facts.releaseDates.isNotEmpty()
    MetadataTable(
        buildList {
          if (facts != null) addAll(ratingRows(facts))
          add(MetaRow.Text("Developer", game.developer))
          add(MetaRow.Text("Publisher", game.publisher))
          if (!showsReleaseDates) add(MetaRow.Text("Release Date", game.releaseDate))
          if (facts != null) addAll(releaseDateRows(facts))
          add(MetaRow.Text("Genres", game.genreList().joinToString(", ").ifBlank { null }))
          add(MetaRow.Text("Themes", game.themes.ifBlank { null }))
          add(MetaRow.Text("Game Modes", game.gameModes.ifBlank { null }))
          add(MetaRow.Text("Player Perspectives", game.playerPerspectives.ifBlank { null }))
          if (facts != null) addAll(extraRows(facts))
          add(MetaRow.Text("Platforms", game.platforms.ifBlank { null }))
          add(MetaRow.Text("Keywords", game.keywords.ifBlank { null }))
          add(
              MetaRow.Lines(
                  "Also Known As",
                  game.alternateTitles.split(',').map { it.trim() }.filter { it.isNotEmpty() },
              )
          )
          if (facts != null) addAll(similarRows(facts))
          // Older catalogue rows carry only the plain IGDB rating.
          if (facts?.totalRating == null && facts?.aggregatedRating == null) {
            add(
                MetaRow.Text(
                    "IGDB Rating",
                    game.igdbRating?.let { String.format(java.util.Locale.US, "%.1f / 100", it) },
                )
            )
          }
        }
    )

    viewerIndex?.let { index ->
      ScreenshotViewer(urls = shots, startIndex = index) { viewerIndex = null }
    }
    playingVideo?.let { id -> VideoPlayerDialog(videoId = id) { playingVideo = null } }

  }
}
