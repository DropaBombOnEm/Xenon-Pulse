package com.example.model

enum class ProtocolMode(val label: String, val shortLabel: String = label) {
  AUTO("Auto (Aurora + XBDM)", "Auto"),
  AURORA_HTTP("Aurora HTTP (Port 9999)"),
  XBDM_TCP("XBDM Plugin (Port 730)"),
}

enum class GamePlatform(val badgeLabel: String) {
  XBOX_360("Xbox 360"),
  XBLA("XBLA"),
  INDIE("Indie"),
  OG_XBOX("OG Xbox"),
  HOMEBREW("Homebrew / Tool"),
  DASHBOARD("Dashboard"),
  UNKNOWN("Unknown Title");

  /** Titles whose rich metadata can come from IGDB (XBLA and XBLIG/Indie are Xbox 360 entries there). */
  val isIgdbEligible: Boolean
    get() = this == OG_XBOX || this == XBOX_360 || this == XBLA || this == INDIE

  companion object {
    /**
     * Best-effort classification for a title the catalogue has never seen. XBLA lives in Microsoft's
     * 5841xxxx block (the same rule the online catalogue uses), everything else on a 360 is a disc
     * or Games-on-Demand title.
     */
    fun fromTitleId(titleId: String?): GamePlatform {
      val tid = titleId?.trim()?.uppercase().orEmpty()
      return when {
        tid.startsWith("5841") -> XBLA
        // 5855xxxx is Microsoft's Xbox Live Indie Games block; 5850xxxx is the early XNA set.
        tid.startsWith("5855") || tid.startsWith("5850") -> INDIE
        else -> XBOX_360
      }
    }
  }
}

data class ConsoleTelemetry(
    val cpuTempC: Double? = null,
    val gpuTempC: Double? = null,
    val caseTempC: Double? = null,
    val memoryTempC: Double? = null,
    val ramFreeMb: Int? = null,
    val ramTotalMb: Int? = null,
    val gamertag: String? = null,
    val gamerscore: Int? = null,
    val kernelVersion: String? = null,
    val motherboard: String? = null,
)

data class ConsolePollResult(
    val activeProtocolLabel: String,
    val titleId: String,
    val mediaId: String? = null,
    val executablePath: String? = null,
    val titleUpdateVersion: String? = null,
    val discInfo: String? = null,
    val isXeFuActive: Boolean = false,
    val auroraReportedName: String? = null,
    /** How the title id was recovered, shown in the UI so a wrong classification is diagnosable. */
    val identificationRoute: String? = null,
    /** OG discs: region flags from the XBE certificate ("NTSC-U", "PAL", "Region-free"). */
    val discRegion: String? = null,
    /** OG discs: 0-based disc number from the certificate. */
    val discNumber: Int? = null,
    val telemetry: ConsoleTelemetry? = null,
    val polledAtEpochMs: Long = System.currentTimeMillis(),
)

data class DiscoveredConsole(
    val ipAddress: String,
    val hasXbdm: Boolean,
    val hasAuroraHttp: Boolean,
    val xbdmPort: Int = 730,
    val auroraPort: Int = 9999,
    val macAddresses: List<String> = emptyList(),
    /** XBDM debug name when the console answered; stable across IP changes. */
    val identityKey: String = "",
)

data class DiagnosticResult(
    val xbdmReachable: Boolean,
    val xbdmDetail: String,
    val auroraReachable: Boolean,
    val auroraDetail: String,
)

sealed interface ConnectionStatus {
  data object Disconnected : ConnectionStatus

  data object Connecting : ConnectionStatus

  data class Connected(val protocolLabel: String) : ConnectionStatus

  /** A poll failed, but a previous poll succeeded recently, so keep the last data on screen. */
  data class Reconnecting(val message: String) : ConnectionStatus

  data class Error(val message: String, val troubleshootingHint: String) : ConnectionStatus
}

data class CatalogSyncProgress(
    val isSyncing: Boolean = false,
    val stageLabel: String = "",
    val progressFraction: Float = 0f,
    val syncedCount: Int = 0,
    val errorMessage: String? = null,
)

data class EnrichProgress(
    val isRunning: Boolean = false,
    val stageLabel: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val unresolvedCount: Int = 0,
    val errorMessage: String? = null,
)
