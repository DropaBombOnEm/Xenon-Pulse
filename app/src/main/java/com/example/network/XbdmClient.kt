package com.example.network

import com.example.data.GameTitleNormalizer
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

  /** Path -> title id, so the XEX certificate is fetched once per installed title. */
  private val xexTitleIdCache = java.util.concurrent.ConcurrentHashMap<String, String>()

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

  /**
   * Reads the console's XBDM debug name (`dbgname`). It is user-set and survives DHCP changes, so it
   * identifies a console when the ARP table (and therefore its MAC) is unreadable.
   */
  suspend fun readDebugName(ip: String, port: Int = 730, timeoutMs: Int = 1500): String? =
      withContext(Dispatchers.IO) {
        runCatching {
              Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs)
                socket.soTimeout = timeoutMs
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream()))
                reader.readLine()
                writer.write("dbgname\r\n")
                writer.flush()
                val lines = readMultiLineResponse(reader)
                runCatching {
                  writer.write("bye\r\n")
                  writer.flush()
                }
                parseDebugName(lines)
              }
            }
            .getOrNull()
      }

  internal fun parseDebugName(lines: List<String>): String? =
      lines
          .map { it.trim() }
          .firstOrNull { it.startsWith("200-") }
          ?.removePrefix("200-")
          ?.trim()
          ?.removePrefix("name=")
          ?.trim('"', ' ')
          ?.takeIf { it.isNotBlank() && !it.equals("ok", ignoreCase = true) && it != "." }
          ?.take(64)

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

            // Retail xbdm.xex omits titleid, so the id is recovered from the path (installed content)
            // or, when the path has no id (package/disc launches), from the running XEX certificate.
            val primaryTitleId =
                normalizeTitleId(info.titleId)
                    ?: titleIdFromExecutablePath(info.executablePath)
                    ?: "00000000"
            val path = info.executablePath
            val xexTitleId =
                if (primaryTitleId == "00000000" &&
                    !path.isNullOrBlank() &&
                    path.endsWith(".xex", ignoreCase = true)) {
                  xexTitleIdCache[path]
                      ?: readXexTitleId(ip, port, path)?.also { xexTitleIdCache[path] = it }
                } else {
                  null
                }
            val resolvedTitleId = xexTitleId ?: primaryTitleId
            val route =
                when {
                  normalizeTitleId(info.titleId) != null -> "XBDM xbeinfo titleid"
                  primaryTitleId != "00000000" -> "XBDM path title id"
                  xexTitleId != null -> "XBDM XEX certificate"
                  else -> null
                }
            ConsolePollResult(
                activeProtocolLabel = "XBDM :$port",
                titleId = resolvedTitleId,
                executablePath = path,
                identificationRoute = route,
                isXeFuActive = info.isXeFu || resolvedTitleId == "FFFE07D1",
            )
          }
        }
      }

  /**
   * Lists a directory's subfolder names over XBDM `dirlist`. Used to enumerate the Content, Games and
   * "Games (OG Xbox)" folders; the caller filters out non-game rows. Blocking — call from IO.
   */
  internal fun listDirectory(ip: String, port: Int, path: String): List<String> =
      runCatching {
            java.net.Socket().use { socket ->
              socket.connect(InetSocketAddress(ip, port), 2500)
              socket.soTimeout = 4000
              val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
              val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream()))
              val banner = reader.readLine().orEmpty()
              if (banner.startsWith("4") || banner.startsWith("5")) {
                throw IllegalStateException("XBDM rejected connection: $banner")
              }
              writer.write("dirlist name=\"$path\"\r\n")
              writer.flush()
              val names = readDirectory(reader)
              runCatching {
                writer.write("bye\r\n")
                writer.flush()
              }
              names
            }
          }
          .getOrDefault(emptyList())

  private fun readDirectory(reader: BufferedReader): List<String> {
    val names = mutableListOf<String>()
    while (true) {
      val line = reader.readLine() ?: break
      val trimmed = line.trim()
      if (trimmed == "." || trimmed.startsWith("200 ") || trimmed.startsWith("4") || trimmed.startsWith("5")) break
      // Only folders are game titles; loose files (name.txt, .ini, .xex) are ignored.
      if (!line.contains("directory")) continue
      Regex("""name="([^"]+)"""").find(line)?.let { names += it.groupValues[1] }
      if (names.size >= 2000) break
    }
    return names
  }

  /** Reads an Original Xbox title id out of the first 4 KB of the XBE at [path]. Blocking — call from IO. */
  internal fun readXbeTitleId(
      ip: String,
      port: Int,
      path: String,
      soTimeoutMs: Int = 3000,
      maxReadBytes: Int = 8 * 1024,
  ): String? =
      runCatching {
            java.net.Socket().use { socket ->
              socket.connect(InetSocketAddress(ip, port), 2500)
              socket.soTimeout = soTimeoutMs
              val input = socket.getInputStream()
              val out = socket.getOutputStream()
              out.write("getfile name=\"$path\" offset=0 length=4096\r\n".toByteArray(Charsets.US_ASCII))
              out.flush()
              val buffer = java.io.ByteArrayOutputStream()
              val chunk = ByteArray(2048)
              var id: String? = null
              var preview = ""
              while (buffer.size() < maxReadBytes) {
                val n = try { input.read(chunk) } catch (_: Exception) { break }
                if (n <= 0) break
                buffer.write(chunk, 0, n)
                preview = buffer.toString(Charsets.US_ASCII).replace('\r', ' ').replace('\n', ' ').take(120)
                id = parseXbeIdentity(buffer.toByteArray())?.titleId
                if (id != null) break
                // A missing/denied XBE answers a short "414- access denied" (no XE magic); bail instead
                // of blocking on the socket read timeout for a file body that will never arrive.
                val text = buffer.toString(Charsets.US_ASCII)
                if (text.contains("denied") || text.contains("not found") ||
                    XBDM_ERROR_REGEX.containsMatchIn(text)
                ) {
                  break
                }
              }
              if (id == null) {
                val b = buffer.toByteArray()
                val magic = indexOfAscii(b, "XBEH")
                var cert = "magic=$magic buf=${b.size}"
                if (magic >= 0 && b.size >= magic + 0x11C) {
                  val base = readU32Le(b, magic + 0x104)
                  val certVa = readU32Le(b, magic + 0x118)
                  cert += " base=$base certVa=$certVa rel=${if (base != 0u) certVa - base else 0u}"
                }
                android.util.Log.d("IndexRead", "xbe no-id $path :: $cert :: $preview")
              }
              runCatching { out.write("bye\r\n".toByteArray(Charsets.US_ASCII)); out.flush() }
              id
            }
          }
          .getOrNull()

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
      val nameMatch = NAME_REGEX.find(cleaned)
      if (nameMatch != null) {
        name = nameMatch.groupValues[1]
      } else if (cleaned.startsWith("name=", ignoreCase = true)) {
        name = cleaned.substringAfter("=").trim().trim('"')
      }

      val titleMatch = TITLEID_REGEX.find(cleaned)
      if (titleMatch != null) {
        titleId = titleMatch.groupValues[1]
      }

      val tsMatch = TIMESTAMP_REGEX.find(cleaned)
      if (tsMatch != null) {
        timestamp = tsMatch.groupValues[1]
      }

      val csMatch = CHECKSUM_REGEX.find(cleaned)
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
    private val NAME_REGEX = Regex("""name="([^"]+)"""", RegexOption.IGNORE_CASE)
    private val TITLEID_REGEX = Regex("""titleid=(?:0x)?([0-9a-fA-F]{1,8})""", RegexOption.IGNORE_CASE)
    private val TIMESTAMP_REGEX = Regex("""timestamp=(?:0x)?([0-9a-fA-F]+)""", RegexOption.IGNORE_CASE)
    private val CHECKSUM_REGEX = Regex("""checksum=(?:0x)?([0-9a-fA-F]+)""", RegexOption.IGNORE_CASE)
    private val TITLEID_HEX_REGEX = Regex("[0-9A-F]{1,8}")

    fun normalizeTitleId(raw: String?): String? {
      if (raw.isNullOrBlank()) return null
      val hex = raw.trim().removePrefix("0x").removePrefix("0X").uppercase()
      if (!hex.matches(TITLEID_HEX_REGEX)) return null
      return hex.padStart(8, '0')
    }
  }
}

private val XBDM_ERROR_REGEX = Regex("""[45]\d\d[ -]""")

data class XefuDiscIdentity(
    val titleId: String?,
    val title: String?,
    /** Region flags from the certificate: "NTSC-U", "NTSC-J", "PAL", "Region-free" or null. */
    val region: String? = null,
    /** Disc number as stored in the certificate (0-based), or null when unreadable. */
    val discNumber: Int? = null,
)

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
      GameTitleNormalizer.sanitize(
          String(bytes.copyOfRange(cert + 12, cert + 92), Charsets.UTF_16LE)
              .substringBefore(Char(0)))
  // Region and disc number follow the media-type word. The ratings word is not exposed: repacked
  // XBEs carry values that do not match the ESRB table, so it would be a guess.
  var region: String? = null
  var discNumber: Int? = null
  if (cert + 0xB0 <= bytes.size) {
    region = regionLabel(readU32Le(bytes, cert + 0xA0).toInt())
    discNumber = readU32Le(bytes, cert + 0xA8).toInt().takeIf { it in 0..15 }
  }
  return XefuDiscIdentity(
      titleId = titleId.toString(16).uppercase().padStart(8, '0'),
      title = name.ifBlank { null },
      region = region,
      discNumber = discNumber,
  )
}

private fun regionLabel(flags: Int): String? {
  if (flags == 0) return null
  if (flags and 0x7 == 0x7) return "Region-free"
  val parts =
      buildList {
        if (flags and 0x1 != 0) add("NTSC-U")
        if (flags and 0x2 != 0) add("NTSC-J")
        if (flags and 0x4 != 0) add("PAL")
      }
  return parts.joinToString("/").ifBlank { null }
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
            runCatching { out.write("bye\r\n".toByteArray(Charsets.US_ASCII)); out.flush() }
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
            val name = parseTitleMetaName(readTextReply(input))
            runCatching { out.write("bye\r\n".toByteArray(Charsets.US_ASCII)); out.flush() }
            name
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
  val raw =
      text
          .lineSequence()
          .map { it.trim() }
          .firstOrNull { line -> line.startsWith("TitleName", ignoreCase = true) && line.contains('=') }
          ?.substringAfter('=')
          ?.trim()
          ?.takeIf { it.isNotEmpty() }
  // A null stays null (no TitleName line); only real names are cleaned of stray control bytes.
  return raw?.let { GameTitleNormalizer.sanitize(it) }?.takeIf { it.isNotEmpty() }
}
/** Title ids embedded in installed-content paths, e.g. `...\Content\0000000000000000\58410A25\...`. */
internal fun titleIdFromExecutablePath(path: String?): String? {
  val segments = pathSegments(path)
  for (i in 1 until segments.size) {
    val segment = segments[i]
    val parent = segments[i - 1]
    val isTitleSegment =
        segment.length == 8 && segment.all { it.isHexDigit() } &&
            parent.length == 16 && parent.all(Char::isDigit)
    if (isTitleSegment) return segment.uppercase()
  }
  return null
}

/**
 * Human-readable name for paths that carry one (`...\Games\Halo 3\default.xex`). Installed and XBLA
 * content only has numeric folders, so they yield null and the catalogue supplies the name instead.
 */
internal fun titleFromExecutablePath(path: String?): String? {
  val segments = pathSegments(path)
  if (segments.isEmpty()) return null
  val fileIndex =
      segments.indexOfLast {
        it.endsWith(".xex", ignoreCase = true) || it.endsWith(".xbe", ignoreCase = true)
      }
  val folder =
      segments.getOrNull(if (fileIndex > 0) fileIndex - 1 else segments.lastIndex) ?: return null
  val isNumeric = folder.matches(Regex("[0-9A-Fa-f]{8}")) || folder.all(Char::isDigit)
  /** A null stays null: only real folder names are sanitized and returned. */
  return folder.takeIf {
        it.isNotBlank() &&
            !isNumeric &&
            it.lowercase() !in SYSTEM_FOLDERS &&
            !it.startsWith("Package_", ignoreCase = true) &&
            !it.contains('.')
      }
      ?.let { GameTitleNormalizer.sanitize(it) }
}

private val SYSTEM_FOLDERS =
    setOf(
        "compatibility",
        "systempartition",
        "content",
        "cache",
        "games",
        "game",
        "partition1",
        "partition2",
        "partition3",
        "hdd",
        "hddx",
        "cdrom0",
        "harddisk0",
        "muint",
        "usb0",
        "d",
    )

private fun pathSegments(path: String?): List<String> =
    path.orEmpty().split('\\', '/').map { it.trim() }.filter { it.isNotEmpty() }

private fun Char.isHexDigit(): Boolean = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

/**
 * Reads the running .xex over XBDM and pulls its title id out of the XEX2 execution info. This is the
 * only way to identify package or disc launches, whose paths carry no title id.
 */
    internal fun readXexTitleId(
      ip: String,
      port: Int,
      path: String,
      soTimeoutMs: Int = 2500,
      maxReadBytes: Int = 64 * 1024,
  ): String? =
      runCatching {
            java.net.Socket().use { socket ->
              socket.connect(InetSocketAddress(ip, port), 2500)
              socket.soTimeout = soTimeoutMs
              val input = socket.getInputStream()
              val out = socket.getOutputStream()
              out.write("getfile name=\"$path\" offset=0 length=4096\r\n".toByteArray(Charsets.US_ASCII))
              out.flush()
              val buffer = java.io.ByteArrayOutputStream()
              val chunk = ByteArray(8192)
              var titleId: String? = null
              var preview = ""
              while (buffer.size() < maxReadBytes) {
                val n = try { input.read(chunk) } catch (_: Exception) { break }
                if (n <= 0) break
                buffer.write(chunk, 0, n)
                preview = buffer.toString(Charsets.US_ASCII).replace('\r', ' ').replace('\n', ' ').take(120)
                titleId = parseXexTitleId(buffer.toByteArray())
                if (titleId != null) break
                val text = buffer.toString(Charsets.US_ASCII)
                if (text.contains("denied") || text.contains("not found") ||
                    XBDM_ERROR_REGEX.containsMatchIn(text)
                ) {
                  break
                }
              }
              if (titleId == null) {
                val b = buffer.toByteArray()
                val magic = indexOfAscii(b, "XEX2")
                var hdr = "magic=$magic buf=${b.size}"
                if (magic >= 0 && b.size >= magic + 0x18) {
                  hdr += " hdrCount=${readU32Be(b, magic + 0x14)}"
                }
                android.util.Log.d("IndexRead", "xex no-id $path :: $hdr :: $preview")
              }
              runCatching { out.write("bye\r\n".toByteArray(Charsets.US_ASCII)); out.flush() }
              titleId
            }
          }
          .getOrNull()

/**
 * Parses an XEX2 header and returns its title id.
 *
 * The optional header table (at 0x18, sized by the count at 0x14) maps keys to file offsets; key
 * 0x00040006 points at the execution-info block, whose title id sits at +0x0C. All fields are
 * big-endian.
 */
internal fun parseXexTitleId(bytes: ByteArray): String? {
  val magic = indexOfAscii(bytes, "XEX2")
  if (magic < 0 || bytes.size < magic + 0x18) return null
  val headerCount = readU32Be(bytes, magic + 0x14)
  if (headerCount == 0u || headerCount > 96u) return null
  for (i in 0 until headerCount.toInt()) {
    val entry = magic + 0x18 + i * 8
    if (entry + 8 > bytes.size) return null
    if (readU32Be(bytes, entry) != 0x00040006u) continue
    val executionInfo = magic + readU32Be(bytes, entry + 4).toInt()
    if (executionInfo < 0 || executionInfo + 0x10 > bytes.size) return null
    val titleId = readU32Be(bytes, executionInfo + 0x0C)
    if (titleId == 0u) return null
    return titleId.toString(16).uppercase().padStart(8, '0')
  }
  return null
}

private fun readU32Be(bytes: ByteArray, offset: Int): UInt =
    ((bytes[offset].toUInt() and 0xFFu) shl 24) or
        ((bytes[offset + 1].toUInt() and 0xFFu) shl 16) or
        ((bytes[offset + 2].toUInt() and 0xFFu) shl 8) or
        (bytes[offset + 3].toUInt() and 0xFFu)