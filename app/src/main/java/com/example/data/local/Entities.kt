package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.model.GamePlatform
import com.example.model.ProtocolMode

@Entity(tableName = "console_profiles")
data class ConsoleProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val ipAddress: String,
    val xbdmPort: Int = 730,
    val auroraPort: Int = 9999,
    val auroraUsername: String = "xboxhttp",
    val auroraPassword: String = "xboxhttp",
    val protocolMode: String = ProtocolMode.AUTO.name,
    val macAddresses: String = "",
    val lastConnectedAtMs: Long? = null,
    /** Stable console fingerprint (XBDM debug name) used to re-find the console after an IP change. */
    val identityKey: String = "",
) {
  fun resolvedProtocolMode(): ProtocolMode =
      ProtocolMode.entries.firstOrNull { it.name == protocolMode } ?: ProtocolMode.AUTO
}

@Entity(
    tableName = "games",
    indices =
        [
          Index(value = ["installedOnConsole"]),
          Index(value = ["platform"]),
          Index(value = ["title"]),
        ],
)
data class GameMetadataEntity(
    @PrimaryKey val titleId: String,
    val title: String,
    val platform: String = GamePlatform.XBOX_360.name,
    val developer: String? = null,
    val publisher: String? = null,
    val releaseDate: String? = null,
    val genres: String = "",
    val shortDescription: String? = null,
    val fullDescription: String? = null,
    val userRating: String? = null,
    val boxartUrl: String? = null,
    val backgroundUrl: String? = null,
    val bannerUrl: String? = null,
    val mediaIds: String = "",
    val supportsSystemLink: Boolean = false,
    val titleUpdatesCount: Int = 0,
    val isBackwardsCompatOg: Boolean = false,
    val isDetailsCached: Boolean = false,
    val sourceTag: String = "ONLINE",
    // IGDB extras: comma-separated labels, mirroring `genres`.
    val themes: String = "",
    val gameModes: String = "",
    val playerPerspectives: String = "",
    val platforms: String = "",
    val keywords: String = "",
    val alternateTitles: String = "",
    val storyline: String? = null,
    val igdbRating: Double? = null,
    val igdbUrl: String? = null,
    /** Other catalogue title ids that resolve to this same game (the asset's deduped aliases). */
    val alternateTitleIds: String = "",
    /** Set true for titles found on the console during "Index Console". */
    val installedOnConsole: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
  fun resolvedPlatform(): GamePlatform =
      GamePlatform.entries.firstOrNull { it.name == platform } ?: GamePlatform.UNKNOWN

  fun genreList(): List<String> =
      genres.split(",").map { it.trim() }.filter { it.isNotEmpty() }

  fun mediaIdList(): List<String> =
      mediaIds.split(",").map { it.trim() }.filter { it.isNotEmpty() }
}
