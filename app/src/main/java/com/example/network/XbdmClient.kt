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
            // Close the session politely so xbdm.xex frees the connection slot immediately.
            runCatching {
              BufferedWriter(OutputStreamWriter(socket.getOutputStream())).run {
                write("bye\r\n")
                flush()
              }
            }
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
            if (parsed.executablePath != null) {
              true to
                  "XBDM connected (${banner.ifBlank { "201" }}) • Running ${parsed.executablePath}"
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
            // 4s read timeout: a busy dashboard can take a moment to answer xbeinfo.
            socket.soTimeout = 4000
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
            // Retail xbdm.xex returns name/timestamp/checksum only: there is no `titleid`
            // command (it answers "407- unknown command"), so title IDs come from Nova.
            val info = parseXbeInfoLines(xbeLines)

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

  companion object {
    fun normalizeTitleId(raw: String?): String? {
      if (raw.isNullOrBlank()) return null
      val hex = raw.trim().removePrefix("0x").removePrefix("0X").uppercase()
      if (!hex.matches(Regex("[0-9A-F]{1,8}"))) return null
      return hex.padStart(8, '0')
    }
  }
}

data class XefuDiscIdentity(val titleId: String?, val title: String?)

/**
 * Parses an XBE certificate out of a `GAME:\default.xbe` read.
 *
 * While XeFu runs, the console reports the 360 compat host (FFFE07D2), never the OG title. The
 * mounted BC disc still carries the original data, so the XBE header is the only place a BC session
 * exposes the real title id and name.
 */
internal fun parseXbeIdentity(bytes: ByteArray): XefuDiscIdentity? {
  val magic = indexOfAscii(bytes, "XBEH")
  if (magic < 0 || bytes.size < magic + 0x11C) return null
  val base = readU32Le(bytes, magic + 0x104)
  val certVa = readU32Le(bytes, magic + 0x118)
  if (base == 0u || certVa < base) return null
  val cert = magic + (certVa - base).toInt()
  if (cert < 0 || cert + 92 > bytes.size) return null
  val titleId = readU32Le(bytes, cert + 8)
  if (titleId == 0u) return null
  val name =
      String(bytes.copyOfRange(cert + 12, cert + 92), Charsets.UTF_16LE)
          .substringBefore(Char(0))
          .trim()
  return XefuDiscIdentity(
      titleId = titleId.toString(16).uppercase().padStart(8, '0'),
      title = name.ifBlank { null },
  )
}

private fun indexOfAscii(bytes: ByteArray, needle: String): Int {
  val target = needle.toByteArray(Charsets.US_ASCII)
  if (target.isEmpty() || bytes.size < target.size) return -1
  outer@ for (i in 0..bytes.size - target.size) {
    for (j in target.indices) {
      if (bytes[i + j] != target[j]) continue@outer
    }
    return i
  }
  return -1
}

private fun readU32Le(bytes: ByteArray, offset: Int): UInt =
    (bytes[offset].toUInt() and 0xFFu) or
        ((bytes[offset + 1].toUInt() and 0xFFu) shl 8) or
        ((bytes[offset + 2].toUInt() and 0xFFu) shl 16) or
        ((bytes[offset + 3].toUInt() and 0xFFu) shl 24)

/** Reads one text reply (up to the terminating dot). */
private fun readTextReply(input: java.io.InputStream, maxBytes: Int = 8192): String {
  val buffer = java.io.ByteArrayOutputStream()
  val chunk = ByteArray(1024)
  val started = System.currentTimeMillis()
  while (buffer.size() < maxBytes && System.currentTimeMillis() - started < 2500) {
    val n = try { input.read(chunk) } catch (_: Exception) { break }
    if (n <= 0) break
    buffer.write(chunk, 0, n)
    if (buffer.toString("ISO-8859-1").contains(".\r\n")) break
  }
  return buffer.toString("ISO-8859-1")
}

/**
 * Identifies the OG Xbox game mounted for a XeFu session by reading GAME:\default.xbe.
 *
 * XBDM only serves file reads when the drive is addressed with its colon (`GAME:\...`); absolute
 * \Device\... paths answer 414. Only ~1.5 KB is read, then the socket is closed. If the
 * certificate cannot be parsed, `TitleMeta.xbx` still names the game (without a title id).
 */
suspend fun readXefuDiscIdentity(ip: String, port: Int = 730): XefuDiscIdentity? =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
      val fromXbe = readXbeCertificate(ip, port)
      if (fromXbe != null && !fromXbe.title.isNullOrBlank()) return@withContext fromXbe
      // Read on its own connection: the certificate read is abandoned mid-file, so the first socket
      // still has megabytes of XBE queued behind it.
      val metaName = readTitleMetaName(ip, port)
      when {
        fromXbe != null -> fromXbe.copy(title = metaName)
        metaName != null -> XefuDiscIdentity(titleId = null, title = metaName)
        else -> null
      }
    }

private fun readXbeCertificate(ip: String, port: Int): XefuDiscIdentity? =
    runCatching {
          java.net.Socket().use { socket ->
            socket.connect(java.net.InetSocketAddress(ip, port), 2500)
            socket.soTimeout = 2500
            val input = socket.getInputStream()
            val out = socket.getOutputStream()
            readTextReply(input) // greeting banner
            out.write("dirlist name=\"GAME:\\\"\r\n".toByteArray(Charsets.US_ASCII))
            out.flush()
            if (!readTextReply(input).contains("default.xbe", ignoreCase = true)) return@use null
            out.write("getfile name=\"GAME:\\default.xbe\" offset=0 length=4096\r\n".toByteArray(Charsets.US_ASCII))
            out.flush()
            val buffer = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(2048)
            var identity: XefuDiscIdentity? = null
            while (buffer.size() < 4096) {
              val n = try { input.read(chunk) } catch (_: Exception) { break }
              if (n <= 0) break
              buffer.write(chunk, 0, n)
              identity = parseXbeIdentity(buffer.toByteArray())
              if (identity != null) break
            }
            identity
          }
        }
        .getOrNull()

private fun readTitleMetaName(ip: String, port: Int): String? =
    runCatching {
          java.net.Socket().use { socket ->
            socket.connect(java.net.InetSocketAddress(ip, port), 2500)
            socket.soTimeout = 2500
            val input = socket.getInputStream()
            val out = socket.getOutputStream()
            readTextReply(input) // greeting banner
            out.write("getfile name=\"GAME:\\TitleMeta.xbx\" offset=0 length=512\r\n".toByteArray(Charsets.US_ASCII))
            out.flush()
            parseTitleMetaName(readTextReply(input))
          }
        }
        .getOrNull()

/**
 * OG discs carry a plain-text `TitleMeta.xbx` (`[xbox]` header followed by `TitleName=...`) that the
 * Original Xbox dash used for the disc label. It survives the compat layer, so it names a game whose
 * certificate is unreadable — it just cannot supply a title id.
 */
internal fun parseTitleMetaName(text: String?): String? {
  if (text.isNullOrBlank()) return null
  return text
      .lineSequence()
      .map { it.trim() }
      .firstOrNull { line -> line.startsWith("TitleName", ignoreCase = true) && line.contains('=') }
      ?.substringAfter('=')
      ?.trim()
      ?.takeIf { it.isNotEmpty() }
}