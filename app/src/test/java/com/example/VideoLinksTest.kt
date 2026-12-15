package com.example

import com.example.data.VideoLinks
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants.PlayerError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoLinksTest {

  private val videoId = "RjQ6ZtyXoA0"

  @Test
  fun `thumbnail url is the youtube image`() {
    assertEquals(
        "https://img.youtube.com/vi/$videoId/hqdefault.jpg",
        VideoLinks.thumbnailUrl(videoId),
    )
  }

  @Test
  fun `thumbnail url trims an id from the catalogue`() {
    assertEquals(VideoLinks.thumbnailUrl(videoId), VideoLinks.thumbnailUrl(" $videoId "))
  }

  @Test
  fun `errors read as sentences`() {
    assertTrue(
        VideoLinks.describeError(PlayerError.VIDEO_NOT_PLAYABLE_IN_EMBEDDED_PLAYER)
            .contains("does not allow this video to be embedded")
    )
    assertTrue(VideoLinks.describeError(PlayerError.VIDEO_NOT_FOUND).contains("unavailable"))
    assertTrue(
        VideoLinks.describeError(PlayerError.REQUEST_MISSING_HTTP_REFERER)
            .contains("could not identify the app")
    )
    assertTrue(VideoLinks.describeError(PlayerError.INVALID_PARAMETER_IN_REQUEST).contains("bad video id"))
    assertTrue(VideoLinks.describeError(PlayerError.UNKNOWN).contains("Playback failed"))
  }
}


