package com.example.data

import com.example.data.local.ConsoleProfileEntity
import com.example.model.DiscoveredConsole

/** How strongly a discovered host is believed to be a saved console, strongest first. */
enum class MatchKind { MAC, IDENTITY, IP }

/**
 * Decides whether a scan hit is a saved console. A MAC or console-name match survives an IP change;
 * an IP match is only a fallback for profiles that never captured either.
 */
object ConsoleMatcher {
  fun macs(raw: String): Set<String> =
      raw.split(',').map { it.trim().uppercase() }.filter { it.isNotEmpty() }.toSet()

  fun kind(profile: ConsoleProfileEntity, found: DiscoveredConsole): MatchKind? {
    val wanted = macs(profile.macAddresses)
    if (wanted.isNotEmpty() && found.macAddresses.any { it.trim().uppercase() in wanted }) {
      return MatchKind.MAC
    }
    if (profile.identityKey.isNotBlank() &&
        profile.identityKey.equals(found.identityKey, ignoreCase = true)) {
      return MatchKind.IDENTITY
    }
    if (profile.ipAddress == found.ipAddress) return MatchKind.IP
    return null
  }

  /** The best saved profile for [found], or null when it is a console we have not seen. */
  fun find(profiles: List<ConsoleProfileEntity>, found: DiscoveredConsole): ConsoleProfileEntity? =
      profiles
          .mapNotNull { p -> kind(p, found)?.let { p to it } }
          .minByOrNull { it.second.ordinal }
          ?.first

  /** True when [found] is the same console as [profile] regardless of where it now lives. */
  fun isSameConsole(profile: ConsoleProfileEntity, found: DiscoveredConsole): Boolean =
      kind(profile, found).let { it == MatchKind.MAC || it == MatchKind.IDENTITY }

  /**
   * Picks the host that is [profile] after it moved. A MAC or name match wins. Otherwise (Aurora-only
   * consoles and phones that cannot read MACs have neither) the console is the only unclaimed host
   * on the network: it must not belong to another saved console or carry a different name.
   */
  fun pickRelocated(
      profile: ConsoleProfileEntity,
      discovered: List<DiscoveredConsole>,
      others: List<ConsoleProfileEntity>,
  ): DiscoveredConsole? {
    discovered.firstOrNull { isSameConsole(profile, it) }?.let { return it }
    val candidates =
        discovered.filter { host ->
          val differentName =
              profile.identityKey.isNotBlank() && host.identityKey.isNotBlank() &&
                  !profile.identityKey.equals(host.identityKey, ignoreCase = true)
          val claimed = others.any { kind(it, host) != null }
          !differentName && !claimed
        }
    return candidates.singleOrNull()
  }
}
