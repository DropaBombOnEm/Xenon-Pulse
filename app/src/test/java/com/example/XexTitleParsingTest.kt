package com.example

import com.example.network.parseXexTitleId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class XexTitleParsingTest {

  private fun be32(bytes: ByteArray, offset: Int, value: Int) {
    bytes[offset] = ((value ushr 24) and 0xFF).toByte()
    bytes[offset + 1] = ((value ushr 16) and 0xFF).toByte()
    bytes[offset + 2] = ((value ushr 8) and 0xFF).toByte()
    bytes[offset + 3] = (value and 0xFF).toByte()
  }

  /** Mirrors a real package XEX: 16 optional headers, execution info at 0x2A00. */
  private fun xex(titleId: Int, prefix: ByteArray = ByteArray(0), includeExecInfo: Boolean = true): ByteArray {
    val headerSize = 0x18 + 16 * 8
    val execInfo = 0x400
    val bytes = ByteArray(prefix.size + execInfo + 0x40)
    prefix.copyInto(bytes)
    val magic = prefix.size
    "XEX2".toByteArray(Charsets.US_ASCII).copyInto(bytes, magic)
    be32(bytes, magic + 0x10, headerSize)
    be32(bytes, magic + 0x14, 16)
    // Junk entries first, then the one we care about, exactly like retail titles.
    for (i in 0 until 15) {
      be32(bytes, magic + 0x18 + i * 8, 0x000002FF)
      be32(bytes, magic + 0x18 + i * 8 + 4, 0x100 + i)
    }
    if (includeExecInfo) {
      be32(bytes, magic + 0x18 + 15 * 8, 0x00040006)
      be32(bytes, magic + 0x18 + 15 * 8 + 4, execInfo)
      be32(bytes, magic + execInfo, 0x6CEC3389) // media id
      be32(bytes, magic + execInfo + 4, 4) // version base
      be32(bytes, magic + execInfo + 8, 4) // version
      be32(bytes, magic + execInfo + 0x0C, titleId)
    }
    return bytes
  }

  @Test
  fun `reads the title id from execution info`() {
    assertEquals("584114AD", parseXexTitleId(xex(0x584114AD)))
  }

  @Test
  fun `ignores the xbdm response preamble`() {
    val preamble = "203- binary response follows\r\n".toByteArray(Charsets.US_ASCII)
    assertEquals("4D5307D5", parseXexTitleId(xex(0x4D5307D5, prefix = preamble)))
  }

  @Test
  fun `returns null without an execution info entry`() {
    assertNull(parseXexTitleId(xex(0x584114AD, includeExecInfo = false)))
  }

  @Test
  fun `returns null for truncated or non xex data`() {
    assertNull(parseXexTitleId(xex(0x584114AD).copyOf(0x20)))
    assertNull(parseXexTitleId("not an xex".toByteArray()))
  }
}
