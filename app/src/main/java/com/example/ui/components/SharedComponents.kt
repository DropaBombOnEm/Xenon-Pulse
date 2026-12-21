package com.example.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.os.Build
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.SettingsEthernet
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.WifiFind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalIconButton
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import com.example.ui.theme.xenonShape
import com.example.R
import com.example.data.BundledGameInfo
import com.example.data.CoverStore
import com.example.data.MediaStore
import com.example.data.VideoLinks
import com.example.data.local.ConsoleProfileEntity
import com.example.network.ArpResolver
import com.example.model.ConnectionStatus
import com.example.model.DiscoveredConsole
import com.example.model.GamePlatform
import com.example.model.ProtocolMode
import com.example.network.ScanProgress
import com.example.ui.theme.MonoFontFamily
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.FullscreenListener
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.options.IFramePlayerOptions
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.views.YouTubePlayerView
import kotlinx.coroutines.launch

// Platform accent colors for the badge pill (container is the alpha-tinted fill, content the text/border).
private val OgXboxGreen = Color(0xFF107C10)
private val Xbox360Lime = Color(0xFF92C83E)
private val IndieBlue = Color(0xFF3A96DD)

@Composable
fun PlatformBadge(
    platform: GamePlatform,
    isXeFuActive: Boolean = false,
    modifier: Modifier = Modifier,
) {
  val effectivePlatform =
      if (isXeFuActive && platform != GamePlatform.DASHBOARD) GamePlatform.OG_XBOX else platform

  val (containerColor, contentColor) =
      when (effectivePlatform) {
        GamePlatform.XBOX_360 -> Xbox360Lime.copy(alpha = 0.16f) to Xbox360Lime
        GamePlatform.OG_XBOX -> OgXboxGreen.copy(alpha = 0.16f) to OgXboxGreen
        GamePlatform.XBLA ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.tertiary
        GamePlatform.INDIE -> IndieBlue.copy(alpha = 0.16f) to IndieBlue
        GamePlatform.HOMEBREW,
        GamePlatform.DASHBOARD,
        GamePlatform.UNKNOWN ->
            MaterialTheme.colorScheme.surfaceContainerHighest to
                MaterialTheme.colorScheme.onSurfaceVariant
      }

  Surface(
      color = containerColor,
      contentColor = contentColor,
      shape = xenonShape(8.dp),
      border = BorderStroke(1.dp, contentColor.copy(alpha = 0.35f)),
      modifier = modifier,
  ) {
    Text(
        text = effectivePlatform.badgeLabel,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
    )
  }
}

@Composable
fun CapabilityChip(
    icon: ImageVector,
    label: String,
    highlighted: Boolean = false,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier,
) {
  val bgColor =
      if (highlighted) accentColor.copy(alpha = 0.14f)
      else MaterialTheme.colorScheme.surfaceContainerHigh
  val fgColor = if (highlighted) accentColor else MaterialTheme.colorScheme.onSurfaceVariant

  Surface(
      color = bgColor,
      contentColor = fgColor,
      shape = xenonShape(10.dp),
      border =
          BorderStroke(
              1.dp,
              if (highlighted) accentColor.copy(alpha = 0.4f)
              else MaterialTheme.colorScheme.outlineVariant,
          ),
      modifier = modifier,
  ) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
      Icon(
          imageVector = icon,
          contentDescription = null,
          modifier = Modifier.size(15.dp),
      )
      Text(
          text = label,
          style = MaterialTheme.typography.bodySmall,
          fontWeight = FontWeight.Medium,
      )
    }
  }
}

@Composable
fun ConnectionPulseDot(status: ConnectionStatus, modifier: Modifier = Modifier) {
  val targetColor =
      when (status) {
        is ConnectionStatus.Connected -> MaterialTheme.colorScheme.primary
        is ConnectionStatus.Connecting -> MaterialTheme.colorScheme.tertiary
        is ConnectionStatus.Reconnecting -> MaterialTheme.colorScheme.tertiary
        is ConnectionStatus.Error -> MaterialTheme.colorScheme.error
        is ConnectionStatus.Disconnected -> MaterialTheme.colorScheme.error
      }
  val color by animateColorAsState(targetValue = targetColor, label = "statusColor")

  Box(
      modifier =
          modifier
              .size(10.dp)
              .clip(CircleShape)
              .background(color)
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupGuideBottomSheet(onDismiss: () -> Unit) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  ModalBottomSheet(
      onDismissRequest = onDismiss,
      sheetState = sheetState,
      containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
  ) {
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
            text = "Setup & Console Requirements",
            style = MaterialTheme.typography.headlineSmall,
        )
        IconButton(onClick = onDismiss, modifier = Modifier.testTag("close_setup_guide_button")) {
          Icon(imageVector = Icons.Outlined.Close, contentDescription = "Close setup guide")
        }
      }

      Text(
          text = "Xenon Pulse talks to your modded Xbox 360 over your home network. Here is what you need.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      SetupStepCard(
          icon = Icons.Outlined.Memory,
          title = "1. A modded Xbox 360",
          body =
              "An RGH or JTAG console running a homebrew dashboard such as Aurora. A stock console can't be monitored.",
      )
      SetupStepCard(
          icon = Icons.Outlined.SettingsEthernet,
          title = "2. Set up XBDM or Aurora (just one)",
          body =
              "You only need one of these on the console, not both.\n\n" +
                  "XBDM (port 730): turn on xbdm.xex in DashLaunch (launch.ini, plugin1 = Hdd:\\Plugins\\xbdm.xex). " +
                  "Shows the running title. It can't show temperatures, memory or your gamertag. Close Xbox 360 Neighborhood on your PC first, it can hold the connection.\n\n" +
                  "Aurora Nova (port 9999): in Aurora, open the Nova web server settings and turn it on. Default login is xboxhttp / xboxhttp. " +
                  "Shows the running title, temperatures, memory, and your gamertag and gamerscore.",
      )
      SetupStepCard(
          icon = Icons.Outlined.Router,
          title = "3. Same network",
          body =
              "Put your phone and the console on the same router. Turn off AP/client isolation and pause any VPN that blocks local traffic.",
      )
      SetupStepCard(
          icon = Icons.Outlined.Lan,
          title = "4. Add your console",
          body =
              "Tap Scan LAN to find it, or enter its IP address. If its IP changes later, Xenon Pulse looks for it again by its console name" +
                  (if (ArpResolver.isSupported) " or MAC address." else ". Your phone doesn't let apps read MAC addresses, so the name is used."),
      )
      SetupStepCard(
          icon = Icons.Outlined.Info,
          title = "5. Original Xbox games",
          body =
              "Original Xbox games running through XeFu are recognised from the console's files. Detection depends on what the console reports, so some titles may show up as a generic Original Xbox game.",
      )
      SetupStepCard(
          icon = Icons.Outlined.Storage,
          title = "6. What works offline",
          body =
              "Box Art and game information are built into the app, so the Library works without internet. " +
                  "Screenshots and YouTube videos need an internet connection. " +
                  "Discord and anything not in the built-in list also need internet.",
      )
      SetupStepCard(
          icon = Icons.Outlined.Info,
          title = "7. Discord (optional)",
          body =
              "Xenon Pulse comes with its own Discord Application ID, so Rich Presence works right away. Turn it on in Settings (the Discord app must be installed). " +
                  "To use your own: go to discord.com/developers, create a New Application, copy its Application ID, then in Settings turn off Use Default and paste it in.",
      )
      SetupStepCard(
          icon = Icons.Outlined.Memory,
          title = "8. Phone as controller (optional)",
          body =
              "Needs the Xenon Pulse plugin (xpad.xex) loaded on the console through DashLaunch. See docs/remote-control.md in the project for the steps. Without the plugin, the controller screen can't send anything.",
      )

      Button(
          onClick = onDismiss,
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("setup_guide_done_button"),
      ) {
        Text("Got It")
      }
    }
  }
}

@Composable
private fun SetupStepCard(icon: ImageVector, title: String, body: String) {
  Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
      Icon(
          imageVector = icon,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.padding(top = 2.dp).size(22.dp),
      )
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = title, style = MaterialTheme.typography.titleSmall)
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
fun LanScanDialog(
    scanProgress: ScanProgress?,
    onStartScan: () -> Unit,
    onSelectConsole: (DiscoveredConsole) -> Unit,
    onDismiss: () -> Unit,
) {
  AlertDialog(
      onDismissRequest = onDismiss,
      containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
      icon = {
        Icon(
            imageVector = Icons.Outlined.WifiFind,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
      },
      title = { Text("LAN Console Scanner", style = MaterialTheme.typography.titleLarge) },
      text = {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          if (scanProgress == null) {
            Text(
                text =
                    "Probes your active Wi-Fi /24 subnet for modded Xbox 360 consoles listening on XBDM (:730) or Aurora Nova (:9999).",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          } else if (scanProgress.subnetPrefix == null) {
            Text(
                text =
                    "No local Wi-Fi IPv4 subnet detected. Connect to your LAN Wi-Fi or enter the console IP manually.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
          } else {
            val fraction =
                if (scanProgress.totalHosts > 0) {
                  scanProgress.scannedHosts.toFloat() / scanProgress.totalHosts
                } else 0f
            Text(
                text =
                    if (scanProgress.isFinished) {
                      "Scanned ${scanProgress.subnetPrefix}.1-254 | Found ${scanProgress.discovered.size} console(s)"
                    } else {
                      "Scanning ${scanProgress.subnetPrefix}.* (${scanProgress.scannedHosts}/${scanProgress.totalHosts})..."
                    },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().clip(xenonShape(4.dp)),
            )

            if (scanProgress.discovered.isEmpty() && scanProgress.isFinished) {
              Text(
                  text =
                      "No consoles responded. Check that xbdm.xex or Aurora Nova is running and client isolation is disabled.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            } else {
              Column(
                  modifier = Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
                  verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                scanProgress.discovered.forEach { console ->
                  Surface(
                      shape = xenonShape(12.dp),
                      color = MaterialTheme.colorScheme.surfaceContainer,
                      border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(0.4f)),
                      modifier =
                          Modifier.fillMaxWidth()
                              .clickable { onSelectConsole(console) }
                              .testTag("discovered_console_${console.ipAddress}"),
                  ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = console.ipAddress,
                            style = MaterialTheme.typography.titleSmall,
                            fontFamily = MonoFontFamily,
                        )
                        val protocols = buildList {
                          if (console.hasAuroraHttp) add("Aurora :${console.auroraPort}")
                          if (console.hasXbdm) add("XBDM :${console.xbdmPort}")
                        }
                        Text(
                            text = protocols.joinToString(" | "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                      }
                      Icon(
                          imageVector = Icons.Outlined.CheckCircle,
                          contentDescription = "Connect to console",
                          tint = MaterialTheme.colorScheme.primary,
                      )
                    }
                  }
                }
              }
            }
          }
        }
      },
      confirmButton = {
        Button(
            onClick = onStartScan,
            enabled = scanProgress == null || scanProgress.isFinished,
            modifier = Modifier.testTag("lan_scan_start_button"),
        ) {
          Text(if (scanProgress == null) "Start Scan" else "Rescan")
        }
      },
      dismissButton = {
        TextButton(onClick = onDismiss, modifier = Modifier.testTag("lan_scan_dismiss_button")) {
          Text("Close")
        }
      },
  )
}

/** `aa-bb-cc-dd-ee-ff`, `AABBCCDDEEFF` or colon form -> `AA:BB:CC:DD:EE:FF`; null when malformed. */
internal fun normalizeMac(raw: String): String? {
  val hex = raw.trim().filter { it != ':' && it != '-' && it != '.' && !it.isWhitespace() }
  if (hex.length != 12 || !hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
  return hex.uppercase().chunked(2).joinToString(":")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConsoleEditorDialog(
    initial: ConsoleProfileEntity? = null,
    onSave: (
        name: String,
        ip: String,
        xbdmPort: Int,
        auroraPort: Int,
        auroraUser: String,
        auroraPass: String,
        mode: ProtocolMode,
        macs: List<String>,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
  var name by remember { mutableStateOf(initial?.name ?: "Living Room RGH") }
  var wiredMac by remember { mutableStateOf("") }
  var wifiMac by remember { mutableStateOf("") }
  var macError by remember { mutableStateOf<String?>(null) }
  var ip by remember { mutableStateOf(initial?.ipAddress ?: "") }
  var xbdmPortText by remember { mutableStateOf((initial?.xbdmPort ?: 730).toString()) }
  var auroraPortText by remember { mutableStateOf((initial?.auroraPort ?: 9999).toString()) }
  var auroraUser by remember { mutableStateOf(initial?.auroraUsername ?: "xboxhttp") }
  var auroraPass by remember { mutableStateOf(initial?.auroraPassword ?: "xboxhttp") }
  var mode by remember { mutableStateOf(initial?.resolvedProtocolMode() ?: ProtocolMode.AUTO) }
  var ipError by remember { mutableStateOf<String?>(null) }

  AlertDialog(
      onDismissRequest = onDismiss,
      containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
      title = {
        Text(
            text = if (initial == null) "Add Modded Xbox 360" else "Edit Console",
            style = MaterialTheme.typography.titleLarge,
        )
      },
      text = {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          OutlinedTextField(
              value = name,
              onValueChange = { name = it },
              label = { Text("Console Name") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("console_name_input"),
          )
          OutlinedTextField(
              value = ip,
              onValueChange = {
                ip = it
                ipError = null
              },
              label = { Text("LAN IP Address (e.g. 192.168.1.50)") },
              isError = ipError != null,
              supportingText = ipError?.let { err -> { Text(err) } },
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
              modifier = Modifier.fillMaxWidth().testTag("console_ip_input"),
          )

          Text(
              text = "Protocol Mode",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            ProtocolMode.entries.forEach { option ->
              FilterChip(
                  selected = mode == option,
                  onClick = { mode = option },
                  label = { Text(option.label, style = MaterialTheme.typography.bodySmall) },
                  modifier = Modifier.testTag("protocol_chip_${option.name}"),
              )
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = xbdmPortText,
                onValueChange = { xbdmPortText = it.filter(Char::isDigit) },
                label = { Text("XBDM Port") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f).testTag("xbdm_port_input"),
            )
            OutlinedTextField(
                value = auroraPortText,
                onValueChange = { auroraPortText = it.filter(Char::isDigit) },
                label = { Text("Aurora Port") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f).testTag("aurora_port_input"),
            )
          }

          if (ArpResolver.isSupported) {
            OutlinedTextField(
                value = wiredMac,
                onValueChange = { wiredMac = it; macError = null },
                label = { Text("Wired MAC (optional)") },
                placeholder = { Text("AA:BB:CC:DD:EE:FF") },
                isError = macError != null,
                supportingText = macError?.let { err -> { Text(err) } },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("wired_mac_input"),
            )
            OutlinedTextField(
                value = wifiMac,
                onValueChange = { wifiMac = it; macError = null },
                label = { Text("Wi-Fi MAC (optional)") },
                placeholder = { Text("AA:BB:CC:DD:EE:FF") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("wifi_mac_input"),
            )
            Text(
                text =
                    "Used to recognise this console if its IP changes. Saved MACs: " +
                        (initial?.macAddresses?.ifBlank { null } ?: "none yet"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

          } else {
            Text(
                text = "This phone can't read device MAC addresses, so the console is recognised by its name if its IP changes.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          if (mode != ProtocolMode.XBDM_TCP) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedTextField(
                  value = auroraUser,
                  onValueChange = { auroraUser = it },
                  label = { Text("Nova User") },
                  singleLine = true,
                  modifier = Modifier.weight(1f).testTag("aurora_user_input"),
              )
              OutlinedTextField(
                  value = auroraPass,
                  onValueChange = { auroraPass = it },
                  label = { Text("Nova Pass") },
                  singleLine = true,
                  visualTransformation = PasswordVisualTransformation(),
                  modifier = Modifier.weight(1f).testTag("aurora_pass_input"),
              )
            }
          }
        }
      },
      confirmButton = {
        Button(
            onClick = {
              val cleanIp = ip.trim()
              if (cleanIp.isEmpty()) {
                ipError = "Enter your console's LAN IP address"
                return@Button
              }
              val typed = listOf(wiredMac, wifiMac).filter { it.isNotBlank() }
              val normalized = typed.mapNotNull { normalizeMac(it) }
              if (normalized.size != typed.size) {
                macError = "Use the format AA:BB:CC:DD:EE:FF"
                return@Button
              }
              onSave(
                  name,
                  cleanIp,
                  xbdmPortText.toIntOrNull() ?: 730,
                  auroraPortText.toIntOrNull() ?: 9999,
                  auroraUser,
                  auroraPass,
                  mode,
                  normalized,
              )
            },
            modifier = Modifier.testTag("save_console_button"),
        ) {
          Text("Save & Connect")
        }
      },
      dismissButton = {
        OutlinedButton(onClick = onDismiss, modifier = Modifier.testTag("cancel_console_button")) {
          Text("Cancel")
        }
      },
  )
}

/**
 * Cover artwork for a game card: the bundled cover when one ships with the app, otherwise real
 * boxart from the network, a per-platform fallback (dashboards and homebrew tools share the same
 * generic art, since neither has boxart), and a controller glyph for anything else.
 */
@Composable
fun GameCover(
    boxartUrl: String?,
    platform: GamePlatform,
    sourceTag: String,
    modifier: Modifier = Modifier,
    iconSize: Dp = 40.dp,
    isXeFuActive: Boolean = false,
    titleId: String? = null,
) {
  val artRes = platformArtRes(platform)
  val isHomebrewShell = sourceTag == "SYSTEM" && platform == GamePlatform.HOMEBREW
  // Legacy rows stored the literal string "null"; genuinely dead catalogue URLs also fall back to art.
  val remoteUrl = boxartUrl?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
  val context = LocalContext.current
  // The bundled 90x128 cover paints instantly and offline; the remote URL is the fallback.
  val localCover = remember(titleId) { CoverStore.localCoverUri(context, titleId) }
  val localBitmap = remember(titleId) { CoverStore.decodeCover(context, titleId) }
  val cover = localCover ?: remoteUrl
  val fallbackPainter = painterResource(id = artRes ?: R.drawable.ic_xbox_logo)
  // A row with a bundled cover should never flash the platform art while its image loads: if the
  // synchronous decode failed somehow, show a neutral surface until Coil paints the same asset.
  val asyncPlaceholder = if (localCover != null) ColorPainter(Color.Transparent) else fallbackPainter

  when {
    localBitmap != null ->
        Image(
            bitmap = localBitmap,
            contentDescription = stringResource(id = R.string.cd_game_cover),
            contentScale = ContentScale.Crop,
            modifier = modifier.fillMaxSize(),
        )
    cover != null ->
        AsyncImage(
            model = cover,
            contentDescription = stringResource(id = R.string.cd_game_cover),
            contentScale = ContentScale.Crop,
            modifier = modifier.fillMaxSize(),
            placeholder = asyncPlaceholder,
            error = asyncPlaceholder,
            fallback = asyncPlaceholder,
        )
    artRes != null ->
        Image(
            painter = painterResource(id = artRes),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.fillMaxSize(),
        )
    isHomebrewShell ->
        Image(
            painter = painterResource(id = R.drawable.ic_xbox_logo),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = modifier.fillMaxSize().padding(iconSize / 2),
        )
    else ->
        Icon(
            imageVector = Icons.Outlined.SportsEsports,
            contentDescription = null,
            tint =
                if (isXeFuActive || platform == GamePlatform.OG_XBOX) {
                  MaterialTheme.colorScheme.secondary
                } else {
                  MaterialTheme.colorScheme.primary
                },
            modifier = modifier.size(iconSize),
        )
  }
}

/** Fallback cover art per platform, used when a title has no boxart to show. */
private fun platformArtRes(platform: GamePlatform): Int? =
    when (platform) {
      GamePlatform.XBOX_360 -> R.drawable.art_xbox360
      GamePlatform.XBLA -> R.drawable.art_xbla
      GamePlatform.INDIE -> R.drawable.art_xbox_sphere
      GamePlatform.OG_XBOX -> R.drawable.art_og_xbox
      GamePlatform.DASHBOARD, GamePlatform.HOMEBREW -> R.drawable.art_dashboard
      else -> null
    }

/**
 * One row of the metadata table. Rows that carry nothing are dropped *before* the stripe index is
 * assigned, so a missing IGDB field never flips the alternation for every row after it.
 */
sealed interface MetaRow {
  val label: String

  fun hasContent(): Boolean

  data class Text(override val label: String, val value: String?) : MetaRow {
    override fun hasContent() = !value.isNullOrBlank()
  }

  /** Several values, one per line (Similar Games, Also Known As). */
  data class Lines(override val label: String, val lines: List<String>) : MetaRow {
    override fun hasContent() = lines.isNotEmpty()
  }

  /** The ESRB row: rating code, its wording, and the badge when one ships with the app. */
  data class Esrb(
      override val label: String,
      val code: String,
      val detail: String,
      val badge: Int?,
  ) : MetaRow {
    override fun hasContent() = code.isNotBlank()
  }

  /** `name to value` pairs, one per line (per-console release dates). */
  data class Pairs(override val label: String, val entries: List<Pair<String, String>>) : MetaRow {
    override fun hasContent() = entries.isNotEmpty()
  }
}

/**
 * Zebra-striped metadata rows. One call renders the whole list, so the striping runs continuously
 * instead of restarting whenever a second table is appended.
 */
@Composable
fun MetadataTable(rows: List<MetaRow>) {
  var stripe = 0
  Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    for (row in rows) {
      if (!row.hasContent()) continue
      MetadataRow(row, striped = stripe % 2 == 1)
      stripe++
    }
  }
}

@Composable
fun MetadataTable(vararg rows: Pair<String, String?>) {
  MetadataTable(rows.map { MetaRow.Text(it.first, it.second) })
}

/**
 * Zebra-striped key/value row. The key is bright and leading; the value is muted and trailing, so
 * long values wrap without colliding with the key.
 */
@Composable
private fun MetadataRow(row: MetaRow, striped: Boolean) {
  Row(
      modifier =
          Modifier.fillMaxWidth()
              .clip(xenonShape(8.dp))
              .background(
                  if (striped) MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f)
                  else Color.Transparent
              )
              .padding(horizontal = 8.dp, vertical = 6.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
        text = row.label,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
    )
    Spacer(modifier = Modifier.width(12.dp))
    when (row) {
      is MetaRow.Text ->
          Text(
              text = row.value.orEmpty(),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.End,
              modifier = Modifier.weight(1f, fill = false),
          )
      is MetaRow.Lines ->
          Column(
              horizontalAlignment = Alignment.End,
              verticalArrangement = Arrangement.spacedBy(2.dp),
              modifier = Modifier.weight(1f),
          ) {
            row.lines.forEach { line ->
              Text(
                  text = line,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  textAlign = TextAlign.End,
              )
            }
          }
      is MetaRow.Esrb ->
          Row(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
          ) {
            if (row.detail.isNotBlank()) {
              Text(
                  text = row.detail,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            row.badge?.let { badgeRes ->
              Image(
                  painter = painterResource(id = badgeRes),
                  contentDescription = null,
                  contentScale = ContentScale.Fit,
                  modifier = Modifier.height(38.dp).width(26.dp),
              )
            }
          }
      is MetaRow.Pairs ->
          Column(
              horizontalAlignment = Alignment.End,
              verticalArrangement = Arrangement.spacedBy(2.dp),
              modifier = Modifier.weight(1f),
          ) {
            row.entries.forEach { (name, value) ->
              Row {
                Text(
                    text = "$name:",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
    }
  }
}

@Composable
fun TextBlock(title: String, body: String) {
  Column(
      modifier =
          Modifier.fillMaxWidth()
              .clip(xenonShape(8.dp))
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


/**
 * The richer IGDB record that ships with the app: ratings breakdown, age rating, engine, series,
 * multiplayer modes, per-region release dates, similar games, a screenshot strip and video links.
 * Everything here is already on disk - nothing is fetched when the card is opened.
 */
@Composable
/** Rating rows (Community, Critic, ESRB) shown near the top of the card. */
fun ratingRows(info: BundledGameInfo): List<MetaRow> =
    buildList {
      info.totalRating?.let {
        add(
            MetaRow.Text(
                "Community Rating",
                String.format(
                    java.util.Locale.US,
                    "%.1f / 100 (%d ratings)",
                    it,
                    info.totalRatingCount ?: 0,
                ),
            )
        )
      }
      info.aggregatedRating?.let {
        add(MetaRow.Text("Critic Rating", String.format(java.util.Locale.US, "%.1f / 100", it)))
      }
      val esrb = info.esrbRating
      val other = info.otherAgeRating
      when {
        esrb != null ->
            add(
                MetaRow.Esrb(
                    label = "ESRB Rating",
                    code = esrb.first,
                    detail = esrb.second,
                    badge = ESRB_BADGES[esrb.first.uppercase(java.util.Locale.US)],
                )
            )
        other != null -> add(MetaRow.Text("${other.first} Rating", other.second))
      }
    }

/**
 * One row per console, earliest date first. Hidden unless the game shipped on two or more consoles
 * with two or more distinct dates - a single console or a single shared date is already covered by
 * the "Release Date" row.
 */
fun releaseDateRows(info: BundledGameInfo): List<MetaRow> {
  val earliest = LinkedHashMap<String, Pair<String, Long>>()
  for (entry in info.releaseDates) {
    val parts = entry.split('|')
    val console = parts.getOrNull(0)?.trim().orEmpty()
    val date = parts.getOrNull(1)?.trim().orEmpty()
    if (console.isEmpty() || date.isEmpty()) continue
    val stamp = parseReleaseDate(date)
    val current = earliest[console]
    if (current == null || (stamp != 0L && (current.second == 0L || stamp < current.second))) {
      earliest[console] = date to stamp
    }
  }
  if (earliest.size < 2) return emptyList()
  val entries = earliest.map { it.key to it.value.first }
  if (entries.map { it.second }.distinct().size < 2) return emptyList()
  return listOf(MetaRow.Pairs("Release Dates", entries))
}

/** Multiplayer, series and engine - the extras between the plain fields and the platform lists. */
fun extraRows(info: BundledGameInfo): List<MetaRow> =
    listOfNotNull(
        humanizeMultiplayer(info.multiplayer)?.let { MetaRow.Text("Multiplayer", it) },
        (info.collection ?: info.franchise)?.let { MetaRow.Text("Series", it) },
        info.engine?.let { MetaRow.Text("Engine", it) },
    )

/** Recommended titles, one per line. */
fun similarRows(info: BundledGameInfo): List<MetaRow> =
    info.similarGames.takeIf { it.isNotEmpty() }?.let { listOf(MetaRow.Lines("Similar Games", it)) }
        ?: emptyList()

/** IGDB dates arrive as "Nov 13, 2012", "Dec 1998" or a bare year. */
private fun parseReleaseDate(text: String): Long {
  for (pattern in listOf("MMM d, yyyy", "MMM yyyy", "yyyy")) {
    val parsed =
        runCatching {
              java.text.SimpleDateFormat(pattern, java.util.Locale.US)
                  .apply { isLenient = true }
                  .parse(text)
            }
            .getOrNull()
    if (parsed != null) return parsed.time
  }
  return 0L
}

/** ESRB code -> the badge that ships with the app. */
private val ESRB_BADGES =
    mapOf(
        "EC" to R.drawable.esrb_ec,
        "E" to R.drawable.esrb_e,
        "E10+" to R.drawable.esrb_e10_,
        "T" to R.drawable.esrb_t,
        "M" to R.drawable.esrb_m,
        "AO" to R.drawable.esrb_ao,
        "RP" to R.drawable.esrb_rp,
    )

/** IGDB stores multiplayer as `key=value` pairs; turn the interesting ones into words. */
private fun humanizeMultiplayer(raw: String?): String? {
  if (raw.isNullOrBlank()) return null
  val labels =
      raw.split(',').mapNotNull { entry ->
        val key = entry.substringBefore('=')
        val value = entry.substringAfter('=', "")
        val flag = value.equals("true", ignoreCase = true)
        when (key) {
          "campaigncoop" -> "Campaign co-op".takeIf { flag }
          "onlinecoop" -> "Online co-op".takeIf { flag }
          "offlinecoop" -> "Offline co-op".takeIf { flag }
          "lancoop" -> "LAN co-op".takeIf { flag }
          "splitscreen" -> "Split screen".takeIf { flag }
          "dropin" -> "Drop-in".takeIf { flag }
          "onlinemax" -> "Up to $value online".takeIf { (value.toIntOrNull() ?: 1) > 1 }
          "offlinemax" -> "Up to $value offline".takeIf { (value.toIntOrNull() ?: 1) > 1 }
          else -> null
        }
      }
  return labels.takeIf { it.isNotEmpty() }?.joinToString(", ")
}


/** Small section caption used above the screenshot and video strips. */
@Composable
fun SectionLabel(text: String) {
  Text(
      text = text,
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.primary,
  )
}

/** Screenshot thumbnails; tapping one opens the fullscreen viewer at that shot. */
@Composable
fun ScreenshotStrip(urls: List<String>, onOpen: (Int) -> Unit, modifier: Modifier = Modifier) {
  if (urls.isEmpty()) return
  SectionLabel("Screenshots")
  Row(
      modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    urls.take(12).forEachIndexed { index, url ->
      AsyncImage(
          model = url,
          contentDescription = null,
          contentScale = ContentScale.Crop,
          modifier =
              Modifier.size(width = 176.dp, height = 99.dp)
                  .clip(xenonShape(8.dp))
                  .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                  .clickable { onOpen(index) },
      )
    }
  }
}

/** Fullscreen slideshow: swipe or use the arrows; the counter reads `3/4`. */
@Composable
fun ScreenshotViewer(urls: List<String>, startIndex: Int, onDismiss: () -> Unit) {
  if (urls.isEmpty()) return
  Dialog(
      onDismissRequest = onDismiss,
      properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    val pagerState =
        rememberPagerState(initialPage = startIndex.coerceIn(0, urls.lastIndex)) { urls.size }
    val scope = rememberCoroutineScope()
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
      HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
        AsyncImage(
            model = urls[page],
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 64.dp),
        )
      }
      Text(
          text = "${pagerState.currentPage + 1}/${urls.size}",
          style = MaterialTheme.typography.titleMedium,
          color = Color.White,
          modifier = Modifier.align(Alignment.TopCenter).padding(top = 20.dp),
      )
      IconButton(
          onClick = onDismiss,
          modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
      ) {
        Icon(Icons.Outlined.Close, contentDescription = "Close", tint = Color.White)
      }
      if (pagerState.currentPage > 0) {
        FilledTonalIconButton(
            onClick = { scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) } },
            modifier = Modifier.align(Alignment.CenterStart).padding(8.dp),
        ) {
          Icon(Icons.Outlined.ChevronLeft, contentDescription = "Previous")
        }
      }
      if (pagerState.currentPage < urls.lastIndex) {
        FilledTonalIconButton(
            onClick = { scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) } },
            modifier = Modifier.align(Alignment.CenterEnd).padding(8.dp),
        ) {
          Icon(Icons.Outlined.ChevronRight, contentDescription = "Next")
        }
      }
    }
  }
}


/** Video thumbnails; tapping one streams it in-app (nothing is downloaded). */
@Composable
fun VideoStrip(
    videoIds: List<String>,
    onPlay: (String) -> Unit,
    modifier: Modifier = Modifier,
    titleId: String? = null,
) {
  if (videoIds.isEmpty()) return
  SectionLabel("Videos")
  val context = LocalContext.current
  Row(
      modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    videoIds.take(6).forEach { id ->
      val thumbUrl =
          remember(titleId, id) {
            MediaStore.localVideoThumbUri(context, titleId, id) ?: VideoLinks.thumbnailUrl(id)
          }
      Box(
          modifier =
              Modifier.size(width = 176.dp, height = 99.dp)
                  .clip(xenonShape(8.dp))
                  .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                  .clickable { onPlay(id) }
      ) {
        AsyncImage(
            model = thumbUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Icon(
            imageVector = Icons.Outlined.PlayCircle,
            contentDescription = "Play",
            tint = Color.White,
            modifier = Modifier.align(Alignment.Center).size(44.dp),
        )
      }
    }
  }
}

/**
 * Streams the video through YouTube's embedded player, hosted by the `android-youtube-player`
 * library (see [VideoLinks] for why a library and not a hand-rolled WebView). Playback is
 * user-initiated - the video is cued, not played - and nothing is downloaded: the WebView plays
 * what YouTube serves.
 */
@Composable
fun VideoPlayerDialog(videoId: String, onDismiss: () -> Unit) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  var isFullscreen by remember { mutableStateOf(false) }
  var message by remember { mutableStateOf<String?>(null) }
  var fullscreenView by remember { mutableStateOf<View?>(null) }
  var exitFullscreen by remember { mutableStateOf<(() -> Unit)?>(null) }

  val player =
      remember(videoId) {
        YouTubePlayerView(context).apply {
          // Options are supplied below, so automatic initialization has to be off.
          enableAutomaticInitialization = false
          addFullscreenListener(
              object : FullscreenListener {
                override fun onEnterFullscreen(view: View, exit: () -> Unit) {
                  fullscreenView = view
                  exitFullscreen = exit
                  isFullscreen = true
                }

                override fun onExitFullscreen() {
                  fullscreenView = null
                  exitFullscreen = null
                  isFullscreen = false
                }
              }
          )
        }
      }

  LaunchedEffect(player, videoId) {
    player.initialize(
        object : AbstractYouTubePlayerListener() {
          override fun onReady(youTubePlayer: YouTubePlayer) {
            // Cue, don't play: the video waits for the play button.
            youTubePlayer.cueVideo(videoId, 0f)
          }

          override fun onStateChange(
              youTubePlayer: YouTubePlayer,
              state: PlayerConstants.PlayerState,
          ) {
            Log.d(VIDEO_TAG, "state: $state")
          }

          override fun onError(youTubePlayer: YouTubePlayer, error: PlayerConstants.PlayerError) {
            Log.w(VIDEO_TAG, "error: $error")
            message = VideoLinks.describeError(error)
          }
        },
        // controls(0): use the library's native control bar instead of the web player's own UI, so
        // there is no zoom/"fill the screen" control to crop the video or shove the controls off the
        // edge. autoplay(0) keeps it paused; the library adds the origin identity YouTube requires.
        IFramePlayerOptions.Builder(context).controls(0).autoplay(0).rel(0).build(),
    )
  }
  DisposableEffect(player) {
    lifecycleOwner.lifecycle.addObserver(player)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(player)
      player.release()
    }
  }

  // Fullscreen is an immersive window, and it rotates with it.
  LaunchedEffect(isFullscreen) {
    context.findActivity()?.requestedOrientation =
        if (isFullscreen) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
  }

  Dialog(
      onDismissRequest = { if (isFullscreen) exitFullscreen?.invoke() else onDismiss() },
      properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    // Pin the cut-out mode while fullscreen: the fullscreen video surface does not inherit the
    // WebView's cut-out handling, so under the default mode the video ends up under the notch.
    val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
    LaunchedEffect(isFullscreen, dialogWindow) {
      val window = dialogWindow ?: return@LaunchedEffect
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val attributes = window.attributes
        attributes.layoutInDisplayCutoutMode =
            if (isFullscreen) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
            else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
        window.attributes = attributes
      }
      WindowCompat.setDecorFitsSystemWindows(window, !isFullscreen)
      val bars = WindowInsetsControllerCompat(window, window.decorView)
      bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
      if (isFullscreen) {
        bars.hide(WindowInsetsCompat.Type.systemBars())
      } else {
        bars.show(WindowInsetsCompat.Type.systemBars())
      }
    }
    Column(
        // No background while fullscreen: the player's video surface is composited below this
        // window, so painting black here would hide it. The video fills the safe area anyway.
        modifier =
            if (isFullscreen) {
              Modifier.fillMaxSize()
            } else {
              Modifier.fillMaxWidth().background(Color.Black).padding(8.dp)
            },
        horizontalAlignment = Alignment.End,
    ) {
      Box(
          modifier =
              if (isFullscreen) {
                Modifier.fillMaxSize()
              } else {
                // Cap the height so the buttons stay reachable when the phone is held sideways.
                Modifier.fillMaxWidth().heightIn(max = 260.dp).aspectRatio(16f / 9f)
              }
      ) {
        // One long-lived Android view: the library owns the WebView, the IFrame API and the playback
        // state, so this composable only decides how big the box is.
        AndroidView(factory = { player }, modifier = Modifier.fillMaxSize())
        fullscreenView?.let { view ->
          // The library hands over the surface to show while fullscreen; the player view stays
          // attached (the library hides it) so playback carries on.
          AndroidView(
              factory = { ctx ->
                FrameLayout(ctx).apply {
                  (view.parent as? ViewGroup)?.removeView(view)
                  addView(view)
                }
              },
              modifier = Modifier.fillMaxSize(),
          )
        }
        if (isFullscreen) {
          TextButton(
              onClick = { exitFullscreen?.invoke() },
              modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
          ) {
            Text("Exit fullscreen", color = Color.White)
          }
        }
      }
      if (!isFullscreen) {
        message?.let { text ->
          Text(
              text = text,
              color = Color.White,
              style = MaterialTheme.typography.bodySmall,
              modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
          )
        }
        TextButton(onClick = onDismiss) { Text("Close", color = Color.White) }
      }
    }
  }
}

/** The dialog's context is a theme wrapper, so walk the chain to reach the activity. */
private fun Context.findActivity(): Activity? {
  var candidate: Context? = this
  while (candidate is ContextWrapper) {
    if (candidate is Activity) return candidate
    candidate = candidate.baseContext
  }
  return null
}

/** Log tag for the YouTube player. */
private const val VIDEO_TAG = "VideoPlayer"

