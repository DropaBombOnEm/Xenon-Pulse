package com.example

import com.example.network.parseTitleMetaName
import com.example.network.parseXbeIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class XbeIdentityParserTest {

  /** Minimal XBE: magic, base address, certificate pointer, then the certificate itself. */
  private fun xbe(
      prefix: ByteArray = ByteArray(0),
      titleId: Int,
      name: String,
      region: Int = 0x7,
      discNumber: Int = 0,
  ): ByteArray {
    val bytes = ByteArray(prefix.size + 640)
    prefix.copyInto(bytes)
    "XBEH".toByteArray(Charsets.US_ASCII).copyInto(bytes, prefix.size)
    writeU32(bytes, prefix.size + 0x104, 0x00010000)
    writeU32(bytes, prefix.size + 0x118, 0x00010184) // base + 0x184
    writeU32(bytes, prefix.size + 0x184 + 8, titleId)
    name.toByteArray(Charsets.UTF_16LE).copyInto(bytes, prefix.size + 0x184 + 12)
    writeU32(bytes, prefix.size + 0x184 + 0xA0, region)
    writeU32(bytes, prefix.size + 0x184 + 0xA8, discNumber)
    return bytes
  }

  private fun writeU32(bytes: ByteArray, offset: Int, value: Int) {
    bytes[offset] = (value and 0xFF).toByte()
    bytes[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    bytes[offset + 2] = ((value ushr 16) and 0xFF).toByte()
    bytes[offset + 3] = ((value ushr 24) and 0xFF).toByte()
  }

  @Test
  fun `reads the OG title id and name from a captured BloodRayne 2 header`() {
    val parsed = parseXbeIdentity(xbe(titleId = 0x4D4A000D, name = "BloodRayne 2"))

    assertEquals("4D4A000D", parsed?.titleId)
    assertEquals("BloodRayne 2", parsed?.title)
  }

  @Test
  fun `skips the xbdm binary response preamble`() {
    val preamble = "203- binary response follows\r\n".toByteArray(Charsets.US_ASCII)

    val parsed = parseXbeIdentity(xbe(prefix = preamble, titleId = 0x56550001, name = "Halo"))

    assertEquals("56550001", parsed?.titleId)
    assertEquals("Halo", parsed?.title)
  }

  @Test
  fun `returns null when the buffer is truncated before the certificate`() {
    val truncated = xbe(titleId = 0x4D4A000D, name = "BloodRayne 2").copyOf(64)

    assertNull(parseXbeIdentity(truncated))
  }

  @Test
  fun `returns null when the certificate carries no title id`() {
    assertNull(parseXbeIdentity(xbe(titleId = 0, name = "Unknown")))
  }

  @Test
  fun `certificate region and disc number are surfaced`() {
    val pal =
        parseXbeIdentity(
            xbe(titleId = 0x5454000E, name = "Grand Theft Auto III", region = 0x4, discNumber = 1)
        )
    assertEquals("PAL", pal?.region)
    assertEquals(1, pal?.discNumber)

    assertEquals(
        "NTSC-U",
        parseXbeIdentity(xbe(titleId = 0x4D4A000D, name = "BloodRayne 2", region = 0x1))?.region,
    )
    assertEquals(
        "Region-free",
        parseXbeIdentity(xbe(titleId = 0x4D4A000D, name = "BloodRayne 2", region = 0x7))?.region,
    )
    assertNull(
        parseXbeIdentity(xbe(titleId = 0x4D4A000D, name = "BloodRayne 2", region = 0))?.region
    )
  }

  @Test
  fun `reads the disc name from title meta`() {
    val meta = "[xbox]\r\nTitleName=BloodRayne 2\r\n"

    assertEquals("BloodRayne 2", parseTitleMetaName(meta))
  }

  @Test
  fun `title meta tolerates the xbdm preamble, spacing and missing keys`() {
    val reply = "203- binary response follows\r\n[xbox]\nTitleName = Jade Empire \n\r\n.\r\n"

    assertEquals("Jade Empire", parseTitleMetaName(reply))
    assertNull(parseTitleMetaName("[xbox]\nTitleId=4d4a000d\n"))
    assertNull(parseTitleMetaName(null))
  }
}
