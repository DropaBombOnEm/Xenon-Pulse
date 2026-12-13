package com.example.network

import com.example.model.ConsolePollResult
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class XbdmRunningInfo(
    val executablePath: String?,
    val titleId: String?,
    val timestampHex: String?,
    val checksumHex: String?,
    val isXeFu: Boolean,
)

class XbdmClient {

  suspend fun probePort(ip: String, port: Int, timeoutMs: Int = 450): Boolean =
      withContext(Dispatchers.IO) {
        try {
          Socket().use { socket ->
            socket.connect(InetSocketAddress(ip, port), timeoutMs)
            socket.soTimeout = timeoutMs
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val banner = reader.readLine().orEmpty()
            banner.startsWith("20") || banner.isNotBlank()
          }
        } catch (_: Exception) {
          false
        }
      }

  suspend fun diagnose(ip: String, port: Int): Pair<Boolean, String> =
      withContext(Dispatchers.IO) {
        try {
          Socket().use { socket ->
            socket.connect(InetSocketAddress(ip, port), 2000)
            socket.soTimeout = 2000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream()))
            val banner = reader.readLine().orEmpty()
            writer.write("xbeinfo running\r\n")
            writer.flush()
            val lines = readMultiLineResponse(reader)
            val parsed = parseXbeInfoLines(lines)
            if (parsed.titleId != null || parsed.executablePath != null) {
              true to
                  "XBDM connected (${banner.ifBlank { "201" }}) • Title ID ${parsed.titleId ?: "unknown"}"
            } else {
              true to "Port $port responded (${banner.ifBlank { "OK" }}), idle or no active XEX"
            }
          }
        } catch (e: Exception) {
          false to (e.message ?: "Unable to connect on TCP port $port")
        }
      }

  suspend fun pollRunningGame(ip: String, port: Int = 730): Result<ConsolePollResult> =
      withContext(Dispatchers.IO) {
        runCatching {
          Socket().use { socket ->
            socket.connect(InetSocketAddress(ip, port), 2500)
            socket.soTimeout = 2500
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream()))

            // Consume initial greeting banner if sent immediately (e.g., "201- connected")
            val banner = reader.readLine().orEmpty()
            if (banner.startsWith("4") || banner.startsWith("5")) {
              throw IllegalStateException("XBDM rejected connection: $banner")
            }

            writer.write("xbeinfo running\r\n")
            writer.flush()
            val xbeLines = readMultiLineResponse(reader)
            var info = parseXbeInfoLines(xbeLines)

            // Fallback query for titleid if xbeinfo omitted it
            if (info.titleId.isNullOrBlank()) {
              writer.write("titleid\r\n")
              writer.flush()
              val titleLines = readMultiLineResponse(reader)
              val fallbackTitleId = parseTitleIdFallback(titleLines)
              if (!fallbackTitleId.isNullOrBlank()) {
                info = info.copy(titleId = fallbackTitleId)
              }
            }

            runCatching {
              writer.write("bye\r\n")
              writer.flush()
            }

            val resolvedTitleId = normalizeTitleId(info.titleId) ?: "00000000"
            ConsolePollResult(
                activeProtocolLabel = "XBDM :$port",
                titleId = resolvedTitleId,
                executablePath = info.executablePath,
                isXeFuActive = info.isXeFu || resolvedTitleId == "FFFE07D1",
            )
          }
        }
      }

  private fun readMultiLineResponse(reader: BufferedReader): List<String> {
    val lines = mutableListOf<String>()
    while (true) {
      val line = reader.readLine() ?: break
      lines += line
      val trimmed = line.trim()
      if (trimmed == "." ||
          trimmed.equals("200- ok", ignoreCase = true) ||
          trimmed.startsWith("200 ") ||
          trimmed.startsWith("4") ||
          trimmed.startsWith("5")) {
        break
      }
      if (lines.size >= 40) break
    }
    return lines
  }

  internal fun parseXbeInfoLines(lines: List<String>): XbdmRunningInfo {
    var name: String? = null
    var titleId: String? = null
    var timestamp: String? = null
    var checksum: String? = null

    for (raw in lines) {
      val cleaned = raw.removePrefix("200-").trim()
      if (cleaned.equals("ok", ignoreCase = true) || cleaned == ".") continue

      // Key/value tokens on line (e.g. name="Hdd:\Games\Halo 3\default.xex" titleid=4D5307E6)
      val nameMatch = Regex("""name="([^"]+)"""", RegexOption.IGNORE_CASE).find(cleaned)
      if (nameMatch != null) {
        name = nameMatch.groupValues[1]
      } else if (cleaned.startsWith("name=", ignoreCase = true)) {
        name = cleaned.substringAfter("=").trim().trim('"')
      }

      val titleMatch =
          Regex("""titleid=(?:0x)?([0-9a-fA-F]{1,8})""", RegexOption.IGNORE_CASE).find(cleaned)
      if (titleMatch != null) {
        titleId = titleMatch.groupValues[1]
      }

      val tsMatch =
          Regex("""timestamp=(?:0x)?([0-9a-fA-F]+)""", RegexOption.IGNORE_CASE).find(cleaned)
      if (tsMatch != null) {
        timestamp = tsMatch.groupValues[1]
      }

      val csMatch =
          Regex("""checksum=(?:0x)?([0-9a-fA-F]+)""", RegexOption.IGNORE_CASE).find(cleaned)
      if (csMatch != null) {
        checksum = csMatch.groupValues[1]
      }
    }

    val lowerPath = name.orEmpty().lowercase()
    val isXeFu =
        lowerPath.contains("xefu") ||
            lowerPath.endsWith(".xbe") ||
            lowerPath.contains("\\compatibility\\")

    return XbdmRunningInfo(
        executablePath = name,
        titleId = normalizeTitleId(titleId),
        timestampHex = timestamp,
        checksumHex = checksum,
        isXeFu = isXeFu,
    )
  }

  private fun parseTitleIdFallback(lines: List<String>): String? {
    for (raw in lines) {
      val match = Regex("""(?:0x)?([0-9a-fA-F]{8})""").find(raw)
      if (match != null) return normalizeTitleId(match.groupValues[1])
    }
    return null
  }

  companion object {
    fun normalizeTitleId(raw: String?): String? {
      if (raw.isNullOrBlank()) return null
      val hex = raw.trim().removePrefix("0x").removePrefix("0X").uppercase()
      if (!hex.matches(Regex("[0-9A-F]{1,8}"))) return null
      return hex.padStart(8, '0')
    }
  }
}
