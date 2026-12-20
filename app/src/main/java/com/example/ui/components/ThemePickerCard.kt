package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ThemeStyle
import com.example.ui.theme.XenonStyles

/** Lets the user pick one of the console-era looks, each shown as a small live-styled preview. */
@Composable
fun ThemePickerCard(
    selected: ThemeStyle,
    onSelect: (ThemeStyle) -> Unit,
    x360Dark: Boolean,
    onX360Dark: (Boolean) -> Unit,
    topDock: Boolean,
    onTopDock: (Boolean) -> Unit,
    bgAnimation: Boolean = true,
    onBgAnimation: (Boolean) -> Unit = {},
) {
  Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      modifier = Modifier.fillMaxWidth().testTag("theme_picker_card"),
  ) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Text("Appearance", style = MaterialTheme.typography.titleMedium)
      Text(
          "Each theme changes colours, shapes, navigation and background.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      ThemeStyle.entries.forEach { option ->
        val spec = XenonStyles.forTheme(option, x360Dark)
        val scheme = spec.colorScheme
        val isSelected = option == selected
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .border(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        shape = MaterialTheme.shapes.small,
                    )
                    .clickable { onSelect(option) }
                    .padding(10.dp)
                    .testTag("theme_option_${option.name}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          // Mini preview drawn with the option's own palette and shape language.
          Box(
              modifier = Modifier.width(72.dp).height(52.dp).clip(spec.shapeFor(8.dp)).background(scheme.background).padding(6.dp)
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Box(Modifier.fillMaxWidth().height(14.dp).clip(spec.shapeFor(4.dp)).background(scheme.surfaceContainerHigh))
              Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.size(width = 30.dp, height = 12.dp).clip(spec.shapeFor(3.dp)).background(scheme.primary))
                Box(Modifier.size(width = 22.dp, height = 12.dp).clip(spec.shapeFor(3.dp)).background(scheme.secondary))
              }
            }
          }
          Column(Modifier.weight(1f)) {
            Text(option.label, style = MaterialTheme.typography.titleSmall)
            Text(
                option.tagline,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          if (isSelected) {
            Icon(Icons.Filled.CheckCircle, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
          }
        }
      }
      if (selected == ThemeStyle.XBOX_360) {
        Text("Xbox 360 look", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          FilterChip(
              selected = x360Dark,
              onClick = { onX360Dark(true) },
              label = { Text("Dark") },
              modifier = Modifier.testTag("x360_dark_chip"),
          )
          FilterChip(
              selected = !x360Dark,
              onClick = { onX360Dark(false) },
              label = { Text("Light") },
              modifier = Modifier.testTag("x360_light_chip"),
          )
        }
      }
      Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text("Top Navbar", style = MaterialTheme.typography.titleSmall)
          Text(
              "Moves the tab bar from the bottom to the top. Works with every theme.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(checked = topDock, onCheckedChange = onTopDock, modifier = Modifier.testTag("top_dock_switch"))
      }
      if (selected == ThemeStyle.OG_XBOX) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text("Background Animation", style = MaterialTheme.typography.titleSmall)
            Text(
                "Slowly drifting green glow behind the app. Turn off to save battery.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Switch(checked = bgAnimation, onCheckedChange = onBgAnimation, modifier = Modifier.testTag("bg_animation_switch"))
        }
      }
    }
  }
}
