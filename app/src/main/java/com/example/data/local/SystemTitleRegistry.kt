package com.example.data.local

import com.example.model.GamePlatform

/**
 * Built-in system/dashboard Title IDs (Xbox 360 kernel/dashboard & common homebrew dashboards)
 * so the app immediately recognizes dashboard/emulator states offline before catalog sync.
 */
object SystemTitleRegistry {

  val systemEntries: List<GameMetadataEntity> =
      listOf(
          GameMetadataEntity(
              titleId = "FFFE07D1",
              title = "Xbox 360 Dashboard",
              platform = GamePlatform.DASHBOARD.name,
              developer = "Microsoft",
              publisher = "Microsoft",
              shortDescription =
                  "Official Xbox 360 system shell or XeFu backwards-compatibility host environment.",
              sourceTag = "SYSTEM",
              isDetailsCached = true,
          ),
          GameMetadataEntity(
              titleId = "00000166",
              title = "Aurora Dashboard",
              platform = GamePlatform.DASHBOARD.name,
              developer = "Phoenix / Team",
              publisher = "Homebrew",
              shortDescription =
                  "Modded Xbox 360 homebrew dashboard with Nova HTTP web server, LiNK, and cover management.",
              supportsSystemLink = true,
              sourceTag = "SYSTEM",
              isDetailsCached = true,
          ),
          GameMetadataEntity(
              titleId = "F5D20000",
              title = "Freestyle Dash 3",
              platform = GamePlatform.DASHBOARD.name,
              developer = "Team FSD",
              publisher = "Homebrew",
              shortDescription =
                  "Classic Xbox 360 RGH/JTAG replacement dashboard supporting LiNK and HTTP monitoring.",
              supportsSystemLink = true,
              sourceTag = "SYSTEM",
              isDetailsCached = true,
          ),
          GameMetadataEntity(
              titleId = "FFFF0055",
              title = "XeXMenu",
              platform = GamePlatform.HOMEBREW.name,
              developer = "Homebrew Community",
              publisher = "Homebrew",
              shortDescription =
                  "Xbox 360 executable file browser and FTP launcher for RGH/JTAG consoles.",
              sourceTag = "SYSTEM",
              isDetailsCached = true,
          ),
          GameMetadataEntity(
              titleId = "FFFE07DF",
              title = "Avatar Editor / Kinect Setup",
              platform = GamePlatform.DASHBOARD.name,
              developer = "Microsoft",
              publisher = "Microsoft",
              shortDescription = "Xbox 360 system avatar and peripheral configuration utility.",
              sourceTag = "SYSTEM",
              isDetailsCached = true,
          ),
      )
}
