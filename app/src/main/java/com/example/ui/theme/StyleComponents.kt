package com.example.ui.theme

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** One bottom/top navigation destination, already resolved to a label. */
data class NavItemSpec(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

/** True when the user has animations turned off system-wide; decorative motion then stays still. */
@Composable
private fun rememberReducedMotion(): Boolean {
  val context = LocalContext.current
  return remember {
    runCatching {
          Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }
        .getOrDefault(false)
  }
}

/** Paints the theme's backdrop behind the whole app, then the content on top. */
@Composable
fun StyledBackground(modifier: Modifier = Modifier, animate: Boolean = true, content: @Composable () -> Unit) {
  val style = LocalXenonStyle.current
  val bg = MaterialTheme.colorScheme.background
  val primary = MaterialTheme.colorScheme.primary
  val secondary = MaterialTheme.colorScheme.secondary
  // Light themes get a white sheen; dark ones only a faint one so dark text/surfaces stay readable.
  val gloss = if (style.isLight) Color.White else Color.White.copy(alpha = 0.06f)
  val reduced = rememberReducedMotion()
  Box(modifier = modifier.fillMaxSize().background(bg)) {
    when (style.backdrop) {
      BackdropStyle.OG_ORBS -> {
        // Two soft green orbs drifting slowly: one transition, drawn in a single draw pass.
        val phase =
            if (reduced || !animate) {
              0.35f
            } else {
              val t = rememberInfiniteTransition(label = "og-orbs")
              val v by
                  t.animateFloat(
                      initialValue = 0f,
                      targetValue = 1f,
                      animationSpec = infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Reverse),
                      label = "phase",
                  )
              v
            }
        Box(
            Modifier.fillMaxSize().drawBehind {
              val w = size.width
              val h = size.height
              drawCircle(
                  brush = Brush.radialGradient(listOf(primary.copy(alpha = 0.20f), Color.Transparent),
                      center = Offset(w * (0.2f + 0.5f * phase), h * 0.22f), radius = w * 0.75f),
                  radius = w * 0.75f,
                  center = Offset(w * (0.2f + 0.5f * phase), h * 0.22f),
              )
              drawCircle(
                  brush = Brush.radialGradient(listOf(primary.copy(alpha = 0.12f), Color.Transparent),
                      center = Offset(w * (0.9f - 0.5f * phase), h * 0.85f), radius = w * 0.9f),
                  radius = w * 0.9f,
                  center = Offset(w * (0.9f - 0.5f * phase), h * 0.85f),
              )
            }
        )
      }
      BackdropStyle.GLOSS ->
          Box(
              Modifier.fillMaxSize()
                  .background(
                      Brush.verticalGradient(
                          0f to gloss, 0.45f to gloss.copy(alpha = 0.0f), 1f to Color(0x14000000)))
          )
      BackdropStyle.GLOW ->
          Box(
              Modifier.fillMaxSize().drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(listOf(primary.copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(size.width * 0.85f, 0f), radius = size.width * 0.9f),
                    radius = size.width * 0.9f,
                    center = Offset(size.width * 0.85f, 0f),
                )
                drawCircle(
                    brush = Brush.radialGradient(listOf(secondary.copy(alpha = 0.10f), Color.Transparent),
                        center = Offset(0f, size.height), radius = size.width),
                    radius = size.width,
                    center = Offset(0f, size.height),
                )
              }
          )
      BackdropStyle.SOLID,
      BackdropStyle.FLAT -> Unit
    }
    content()
  }
}

/** The navigation for the current theme: bottom by default, in the top bar when [XenonStyle.topDock] is on. */
@Composable
fun StyledBottomNav(
    items: List<NavItemSpec>,
    selectedRoute: String?,
    onSelect: (String) -> Unit,
) {
  val style = LocalXenonStyle.current
  val scheme = MaterialTheme.colorScheme
  val top = style.topDock
  // At the top the app bar already clears the status bar; at the bottom we clear the gesture bar.
  val insets = if (top) WindowInsets(0) else WindowInsets.navigationBars
  val insetPadding = Modifier.windowInsetsPadding(insets)
  when (style.nav) {
    NavStyle.BLADES -> StyledBlades(items, selectedRoute, onSelect, modifier = insetPadding)
    NavStyle.STANDARD ->
        NavigationBar(
            windowInsets = insets,
            containerColor = scheme.surfaceContainerLow,
        ) {
          items.forEach { tab ->
            val selected = tab.route == selectedRoute
            NavigationBarItem(
                selected = selected,
                onClick = { onSelect(tab.route) },
                icon = {
                  Icon(if (selected) tab.selectedIcon else tab.unselectedIcon, contentDescription = tab.label)
                },
                label = { Text(tab.label) },
                modifier = Modifier.testTag(tab.testTag),
            )
          }
        }

    NavStyle.BEVEL ->
        Column(insetPadding.background(scheme.surfaceContainerLow)) {
          if (!top) Box(Modifier.fillMaxWidth().height(1.dp).background(scheme.primary.copy(alpha = 0.6f)))
          Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            items.forEach { tab ->
              val selected = tab.route == selectedRoute
              Column(
                  modifier =
                      Modifier.weight(1f)
                          .clickable { onSelect(tab.route) }
                          .testTag(tab.testTag),
                  horizontalAlignment = Alignment.CenterHorizontally,
              ) {
                // Glowing selection bar on top of the active item.
                Box(
                    Modifier.fillMaxWidth(0.6f)
                        .height(3.dp)
                        .background(
                            if (selected)
                                Brush.horizontalGradient(
                                    listOf(Color.Transparent, scheme.primary, Color.Transparent))
                            else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                        )
                )
                Icon(
                    if (selected) tab.selectedIcon else tab.unselectedIcon,
                    contentDescription = tab.label,
                    tint = if (selected) scheme.primary else scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    tab.label.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) scheme.primary else scheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp, top = 2.dp),
                )
              }
            }
          }
          if (top) Box(Modifier.fillMaxWidth().height(1.dp).background(scheme.primary.copy(alpha = 0.6f)))
        }

    NavStyle.TILES ->
        Row(
            Modifier.fillMaxWidth()
                .windowInsetsPadding(insets)
                .background(scheme.surfaceContainerLowest)
        ) {
          items.forEach { tab ->
            val selected = tab.route == selectedRoute
            Column(
                modifier =
                    Modifier.weight(1f)
                        .background(if (selected) scheme.surfaceContainerHigh else Color.Transparent)
                        .clickable { onSelect(tab.route) }
                        .testTag(tab.testTag),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              Icon(
                  if (selected) tab.selectedIcon else tab.unselectedIcon,
                  contentDescription = tab.label,
                  tint = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
                  modifier = Modifier.padding(top = 10.dp),
              )
              Text(
                  tab.label,
                  style = MaterialTheme.typography.labelLarge,
                  color = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
                  modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
              )
              Box(
                  Modifier.fillMaxWidth()
                      .height(3.dp)
                      .background(if (selected) scheme.primary else Color.Transparent)
              )
            }
          }
        }

    NavStyle.PILL ->
        Box(
            Modifier.fillMaxWidth()
                .windowInsetsPadding(insets)
                .padding(horizontal = 16.dp, vertical = if (top) 4.dp else 10.dp),
            contentAlignment = Alignment.Center,
        ) {
          Surface(
              shape = xenonShape(16.dp),
              color = scheme.surfaceContainerHigh.copy(alpha = 0.92f),
              border = BorderStroke(1.dp, scheme.outlineVariant),
              tonalElevation = 3.dp,
          ) {
            Row(
                Modifier.padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              items.forEach { tab ->
                val selected = tab.route == selectedRoute
                Row(
                    modifier =
                        Modifier.weight(if (selected) 1.6f else 1f, fill = true)
                            .clip(xenonShape(14.dp))
                            .background(if (selected) scheme.primaryContainer else Color.Transparent)
                            .clickable { onSelect(tab.route) }
                            .padding(vertical = 10.dp, horizontal = 8.dp)
                            .testTag(tab.testTag),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                  Icon(
                      if (selected) tab.selectedIcon else tab.unselectedIcon,
                      contentDescription = tab.label,
                      tint = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                  )
                  if (selected) {
                    Text(
                        tab.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onPrimaryContainer,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                  }
                }
              }
            }
          }
        }
  }
}

/** 360-style tab strip across the top: glossy rounded strip, the active "blade" lit up. */
@Composable
fun StyledBlades(
    items: List<NavItemSpec>,
    selectedRoute: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
  val scheme = MaterialTheme.colorScheme
  val sheen = if (LocalXenonStyle.current.isLight) Color.White else scheme.surfaceContainerHighest
  val shape = xenonShape(14.dp)
  Row(
      modifier =
          modifier
              .fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 4.dp)
              .clip(shape)
              .background(Brush.verticalGradient(listOf(sheen, scheme.surfaceContainerHigh)))
              .border(1.dp, scheme.outlineVariant, shape)
              .padding(4.dp),
      horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    items.forEach { tab ->
      val selected = tab.route == selectedRoute
      Box(
          modifier =
              Modifier.weight(1f)
                  .clip(xenonShape(10.dp))
                  .background(
                      if (selected) Brush.verticalGradient(listOf(scheme.primary.copy(alpha = 0.95f), scheme.primary))
                      else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                  )
                  .clickable { onSelect(tab.route) }
                  .padding(vertical = 8.dp)
                  .testTag(tab.testTag),
          contentAlignment = Alignment.Center,
      ) {
        Text(
            tab.label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) scheme.onPrimary else scheme.onSurface,
            maxLines = 1,
        )
      }
    }
  }
}
