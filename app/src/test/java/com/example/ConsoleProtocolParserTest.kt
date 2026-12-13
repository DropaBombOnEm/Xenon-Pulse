package com.example

import com.example.data.isIdleTitleId
import com.example.data.local.SystemTitleRegistry
import com.example.network.AuroraNovaClient
import com.example.network.XbdmClient
import com.example.network.cleanOptionalString
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Fixtures mirror captures from a retail RGH console running DashLaunch xbdm.xex and Aurora Nova.
 * A real 360 answers xbeinfo with a 202 multiline block and never emits a titleid field.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ConsoleProtocolParserTest {

  private val xbdmClient = XbdmClient()
  private val auroraClient = AuroraNovaClient()

  @Test
  fun `parseXbeInfoLines reads the real 202 multiline payload`() {
    val lines =
        listOf(
            "202- multiline response follows",
            "timestamp=0x00000000 checksum=0x00000000",
            "name=\"\\Device\\Harddisk0\\Partition1\\Homebrew\\Aurora\\Aurora.xex\"",
            ".",
        )

    val parsed = xbdmClient.parseXbeInfoLines(lines)
    assertEquals(
        "\\Device\\Harddisk0\\Partition1\\Homebrew\\Aurora\\Aurora.xex",
        parsed.executablePath,
    )
    assertNull("Retail xbdm.xex never reports a title id", parsed.titleId)
    assertFalse(parsed.isXeFu)
  }

  @Test
  fun `parseXbeInfoLines detects OG Xbox XeFu backwards compatibility`() {
    val lines =
        listOf(
            "202- multiline response follows",
            "name=\"\\Device\\Harddisk0\\Partition1\\Compatibility\\xefu7.xex\"",
            ".",
        )

    val parsed = xbdmClient.parseXbeInfoLines(lines)
    assertTrue(parsed.isXeFu)
  }

  @Test
  fun `unknown command reply never yields a title id`() {
    // This is exactly what xbdm returns for the non-existent `titleid` command.
    val parsed = xbdmClient.parseXbeInfoLines(listOf("407- unknown command"))
    assertNull(parsed.titleId)
  }

  @Test
  fun `normalizeTitleId pads and uppercases hex strings`() {
    assertEquals("00000166", XbdmClient.normalizeTitleId("0x166"))
    assertEquals("4D5307E6", XbdmClient.normalizeTitleId("4d5307e6"))
    assertEquals("00000000", XbdmClient.normalizeTitleId("0x00000000"))
  }

  @Test
  fun `aurora parser handles the real nova title payload`() {
    val json =
        JSONObject()
            .put("path", "\\Device\\Harddisk0\\Partition1\\Homebrew\\Aurora\\Aurora.xex")
            .put("titleid", "0x00000000")
            .put("mediaid", "0x00000000")
            .put("disc", JSONObject().put("current", 0).put("count", 0))
            .put("tuver", 0)

    assertEquals("00000000", auroraClient.parseAuroraTitleJson(json))
  }

  @Test
  fun `idle title id detection skips catalog lookups`() {
    assertTrue(isIdleTitleId("0x00000000"))
    assertTrue(isIdleTitleId("00000000"))
    assertFalse(isIdleTitleId("0x58410ACB"))
    assertFalse(isIdleTitleId(null))
  }

  @Test
  fun `aurora parser handles a running game title id`() {
    val json = JSONObject().put("titleid", "0x4D5307E6")
    assertEquals("4D5307E6", auroraClient.parseAuroraTitleJson(json))
  }

  @Test
  fun `dashboard executables resolve to their system title ids`() {
    assertEquals(
        "00000166",
        SystemTitleRegistry.titleIdForExecutablePath(
            "\\Device\\Harddisk0\\Partition1\\Homebrew\\Aurora\\Aurora.xex"
        ),
    )
    assertEquals(
        "F5D20000",
        SystemTitleRegistry.titleIdForExecutablePath(
            "\\Device\\Harddisk0\\Partition1\\FSD\\default.xex"
        ),
    )
    assertEquals(
        "FFFF0055",
        SystemTitleRegistry.titleIdForExecutablePath("Hdd:\\Apps\\XeXMenu\\default.xex"),
    )
    assertNull(
        "Installed game packages carry no title id in their path",
        SystemTitleRegistry.titleIdForExecutablePath(
            "\\Device\\Package_AA9D8F0A70C02BBFDAF3DE8A7BED13C3\\default.xex"
        ),
    )
    assertNull(SystemTitleRegistry.titleIdForExecutablePath(null))
  }

  @Test
  fun `json null placeholders become absent artwork`() {
    assertNull(cleanOptionalString("null"))
    assertNull(cleanOptionalString(" NuLl "))
    assertNull(cleanOptionalString("   "))
    assertNull(cleanOptionalString(null))
    assertEquals("http://x/boxart.jpg", cleanOptionalString("  http://x/boxart.jpg  "))
  }
}