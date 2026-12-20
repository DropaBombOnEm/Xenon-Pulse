package com.example.data

import android.content.Context
import com.example.data.local.GameMetadataEntity
import com.example.model.GamePlatform

/** Which console family a title id belongs to, when the bundled registries can tell. */
enum class IdFamily { OG, X360 }

/**
 * Every title id a game is known by, restricted to ids of the game's own console family: an Original
 * Xbox game must not list the id of its Xbox 360 re-release, and the reverse.
 */
object GameTitleIds {
  fun forDisplay(context: Context, game: GameMetadataEntity): List<String> =
      forDisplay(game) { familyOf(context, it) }

  /** [familyOf] returns null for ids no registry knows; those are kept (a mismatch is unproven). */
  internal fun forDisplay(game: GameMetadataEntity, familyOf: (String) -> IdFamily?): List<String> {
    val platform = game.resolvedPlatform()
    val wanted =
        if (platform == GamePlatform.OG_XBOX || game.isBackwardsCompatOg) IdFamily.OG else IdFamily.X360
    val alternates = game.alternateTitleIds.split(',')
    return (listOf(game.titleId) + alternates)
        .map { it.trim().uppercase() }
        .filter { it.isNotEmpty() }
        .distinct()
        .filter { id -> id == game.titleId.uppercase() || familyOf(id).let { it == null || it == wanted } }
  }

  private fun familyOf(context: Context, id: String): IdFamily? =
      when {
        TitleMetadata.forTitle(context, id)?.platform == "11" -> IdFamily.OG
        TitleMetadata.forTitle(context, id) != null -> IdFamily.X360
        OgTitleRegistry.nameFor(context, id) != null -> IdFamily.OG
        GameTitleRegistry.nameFor(context, id) != null -> IdFamily.X360
        else -> null
      }

  /** "A", "A & B" or "A, B & C". */
  fun label(ids: List<String>): String =
      when (ids.size) {
        0 -> ""
        1 -> ids[0]
        2 -> "${ids[0]} & ${ids[1]}"
        else -> ids.dropLast(1).joinToString(", ") + " & " + ids.last()
      }
}
