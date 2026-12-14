package com.example

import com.example.data.GameTitleNormalizer
import org.junit.Assert.assertEquals
import org.junit.Test

class GameTitleNormalizerTest {

  @Test
  fun `disc suffix is dropped case-insensitively`() {
    assertEquals("Foo", GameTitleNormalizer.stripDiscSuffix("Foo (Disc 1)"))
    assertEquals("Foo", GameTitleNormalizer.stripDiscSuffix("Foo (disc 2)"))
    assertEquals("Foo (Multiplayer)", GameTitleNormalizer.stripDiscSuffix("Foo (Disc 2) (Multiplayer)"))
    assertEquals("Foo", GameTitleNormalizer.stripDiscSuffix("  Foo (Disc 1)  "))
  }

  @Test
  fun `run-together words are split`() {
    assertEquals("Assassins Creed IV Black Flag", GameTitleNormalizer.normalize("Assassins CreedIV Black Flag"))
    assertEquals("Creed IV", GameTitleNormalizer.normalize("CreedIV"))
  }

  @Test
  fun `title case respects small words and edge words`() {
    assertEquals("Lord of the Rings", GameTitleNormalizer.titleCase("lord of the rings"))
    assertEquals("The Last of Us", GameTitleNormalizer.normalize("the last of us"))
  }

  @Test
  fun `acronyms and roman numerals are preserved`() {
    assertEquals("NBA 2K16", GameTitleNormalizer.normalize("NBA 2K16"))
    assertEquals("Sid Meier's Civilization IV", GameTitleNormalizer.titleCase("sid meier's civilization iv"))
  }

  @Test
  fun `scene hyphen separator becomes a colon`() {
    assertEquals("Duke Nukem: Manhattan", GameTitleNormalizer.normalize("Duke Nukem - Manhattan"))
  }

  @Test
  fun `region and format tags are stripped`() {
    assertEquals("Fatal Frame", GameTitleNormalizer.stripJunkTags("Fatal Frame (NTSC)"))
    assertEquals(
        "Dreamfall: The Longest Journey",
        GameTitleNormalizer.stripJunkTags("Dreamfall: The Longest Journey (NTSC)"),
    )
    assertEquals("Soul Calibur II", GameTitleNormalizer.stripJunkTags("Soul Calibur II (J)"))
    assertEquals(
        "Morrowind Game of the Year Edition",
        GameTitleNormalizer.stripJunkTags("Morrowind Game of the Year (GotY) Edition"),
    )
    assertEquals(
        "The Godfather (The Godfather)",
        GameTitleNormalizer.stripJunkTags("The Godfather (The Godfather)"),
    )
  }
}