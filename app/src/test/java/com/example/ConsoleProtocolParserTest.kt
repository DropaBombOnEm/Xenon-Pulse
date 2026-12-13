package com.example

import com.example.network.AuroraNovaClient
import com.example.network.XbdmClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ConsoleProtocolParserTest {

  private val xbdmClient = XbdmClient()
  private val auroraClient = AuroraNovaClient()

  @Test
  fun `parseXbeInfoLines extracts Xbox 360 titleId and executable`() {
    val lines =
        listOf(
            """200- name="Hdd:\Games\Halo 3\default.xex"""",
            "200- timestamp=46e6b850",
            "200- checksum=0012a4f0",
            "200- titleid=4d5307e6",
            "200- ok",
        )

    val parsed = xbdmClient.parseXbeInfoLines(lines)
    assertEquals("4D5307E6", parsed.titleId)
    assertEquals("""Hdd:\Games\Halo 3\default.xex""", parsed.executablePath)
    assertFalse(parsed.isXeFu)
  }

  @Test
  fun `parseXbeInfoLines detects OG Xbox XeFu backwards compatibility`() {
    val lines =
        listOf(
            """200- name="HddX:\Compatibility\xefu7.xex" titleid=0x4D530064""",
            "200- ok",
        )

    val parsed = xbdmClient.parseXbeInfoLines(lines)
    assertEquals("4D530064", parsed.titleId)
    assertTrue(parsed.isXeFu)
  }

  @Test
  fun `normalizeTitleId pads and uppercases hex strings`() {
    assertEquals("00000166", XbdmClient.normalizeTitleId("0x166"))
    assertEquals("4D5307E6", XbdmClient.normalizeTitleId("4d5307e6"))
  }

  @Test
  fun `aurora parser handles common titleid field variants`() {
    val json = JSONObject().put("title_id", "58410b16")
    assertEquals("58410B16", auroraClient.parseAuroraTitleJson(json))
  }
}
