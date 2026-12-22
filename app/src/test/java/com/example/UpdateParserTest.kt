package com.example

import com.example.data.update.CheckResult
import com.example.data.update.UpdateParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateParserTest {
  @Test
  fun comparesVersionsNumerically() {
    assertTrue(UpdateParser.isNewer("1.1", "1.0"))
    assertTrue(UpdateParser.isNewer("v1.10", "1.9"))
    assertTrue(UpdateParser.isNewer("2", "1.9.9"))
    assertFalse(UpdateParser.isNewer("1.0", "1.0.0"))
    assertFalse(UpdateParser.isNewer("1.0", "1.1"))
    assertFalse(UpdateParser.isNewer("nightly", "1.0"))
  }

  @Test
  fun picksTheApkForThePhonesCpu() {
    val assets =
        listOf(
            UpdateParser.Asset("XenonPulse-armeabi-v7a-release.apk", "https://github.com/a", 1),
            UpdateParser.Asset("XenonPulse-arm64-v8a-release.apk", "https://github.com/b", 2),
            UpdateParser.Asset("notes.txt", "https://github.com/c", 3),
        )
    assertEquals("https://github.com/b", UpdateParser.pickAsset(assets, listOf("arm64-v8a", "armeabi-v7a"))?.url)
    assertEquals("https://github.com/a", UpdateParser.pickAsset(assets, listOf("armeabi-v7a"))?.url)
    assertNull(UpdateParser.pickAsset(assets, listOf("x86_64")))
  }

  private val release =
      """
      {"tag_name":"v1.2","html_url":"https://github.com/DropaBombOnEm/Xenon-Pulse/releases/tag/v1.2","body":"Fixes",
       "assets":[
         {"name":"app-arm64-v8a-release.apk","size":1234,"browser_download_url":"https://github.com/x/arm64.apk"},
         {"name":"evil-arm64-v8a.apk","size":1,"browser_download_url":"https://example.com/evil.apk"}]}
      """

  @Test
  fun parsesANewerRelease() {
    val result = UpdateParser.parseRelease(release, "1.0", listOf("arm64-v8a"))
    val info = (result as CheckResult.Available).info
    assertEquals("1.2", info.version)
    assertEquals("Fixes", info.notes)
    assertEquals("https://github.com/x/arm64.apk", info.apkUrl)
    assertEquals(1234L, info.apkSize)
  }

  @Test
  fun sameOrOlderReleaseIsUpToDate() {
    assertTrue(UpdateParser.parseRelease(release, "1.2", listOf("arm64-v8a")) is CheckResult.UpToDate)
    assertTrue(UpdateParser.parseRelease(release, "2.0", listOf("arm64-v8a")) is CheckResult.UpToDate)
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsANonVersionTag() {
    UpdateParser.parseRelease("""{"tag_name":"nightly"}""", "1.0", emptyList())
  }
}
