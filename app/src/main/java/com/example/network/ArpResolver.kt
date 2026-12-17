package com.example.network

import java.io.File

/**
 * Resolves a LAN neighbour's MAC straight from the kernel's ARP table. Rootless and read-only: our
 * own probes populate the cache, so a host we just contacted is normally listed here. Only the
 * interface a console is actively using shows up (wired MAC when on ethernet, a different Wi-Fi MAC
 * when wireless), so callers keep every MAC they ever see for a profile.
 */
object ArpResolver {
  /** Returns the uppercase `AA:BB:CC:DD:EE:FF` for [ip], or null when the kernel has no entry. */
  fun resolve(ip: String): String? =
      runCatching {
            val sought = ip.trim().substringBefore("/")
            val lines = File("/proc/net/arp").readLines()
            for (line in lines) {
              if (line.isBlank()) continue
              val parts = line.trim().split(Regex("\\s+"))
              if (parts.size < 4) continue
              if (parts[0].substringBefore("/") != sought) continue
              val mac = parts[3].trim().uppercase()
              if (mac.isNotEmpty() && mac != "00:00:00:00:00:00") return mac
            }
            null
          }
          .getOrNull()

  /**
   * Merges [fresh] MACs into [existing] (comma-separated): deduped, uppercased, capped at 6, with
   * broadcast/missing entries dropped. Wired and Wi-Fi each keep their own MAC, so both can be held
   * for one console and re-acquisition matches either.
   */
  fun merge(existing: String, fresh: Iterable<String>): String =
      (existing.split(',') + fresh)
          .map { it.trim().uppercase() }
          .filter { it.isNotEmpty() && it != "00:00:00:00:00:00" }
          .distinct()
          .take(6)
          .joinToString(",")
}