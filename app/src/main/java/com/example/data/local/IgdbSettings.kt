package com.example.data.local

/**
 * IGDB (Twitch) credentials for OG metadata. Stored locally only; the lookup is skipped while either
 * field is empty, so the app works without an account.
 */
data class IgdbSettings(
    val clientId: String = "",
    val clientSecret: String = "",
) {
  val isConfigured: Boolean
    get() = clientId.isNotBlank() && clientSecret.isNotBlank()
}
