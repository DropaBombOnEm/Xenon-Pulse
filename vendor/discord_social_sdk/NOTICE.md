# Vendored Discord Social SDK — licence notice

`lib/android/discord_partner_sdk.aar` and the headers in `include/` are **Discord's closed-source
partner SDK** (the "Discord Social SDK"). They are **not** covered by this project's licence.

- Copyright belongs to Discord Inc.
- Obtained through Discord's partner programme; see `License-Notices.txt` in this folder.
- Distribution is restricted by Discord's terms. This repository is **private** and this binary
  must not be published, mirrored, or redistributed in any public build, fork, or release.
- To build this project you need the AAR at the path above. If you are not the repository owner,
  obtain the SDK from Discord yourself.

## What this project adds

Everything else in `app/src/main/cpp/discord/` (the JNI bridge) and
`app/src/main/java/com/example/data/discord/` is original code for Xenon Pulse, written against
the public `discordpp.h` API. It is not derived from other applications' bridges.

## Presence-only integration

The SDK targets games and declares microphone capture plus a microphone foreground service. Xenon
Pulse uses only the rich-presence path, so `AndroidManifest.xml` removes:

- `android.permission.RECORD_AUDIO`
- `android.permission.FOREGROUND_SERVICE_MICROPHONE`
- `android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK`
- `android.permission.MODIFY_AUDIO_SETTINGS`
- `android.permission.BLUETOOTH` / `android.permission.BLUETOOTH_CONNECT`
- `com.discord.socialsdk.ForegroundService`
- `com.discord.socialsdk.AuthenticationActivity`

There is no token, OAuth, bot account, or account linking in this integration: presence is
published over local IPC by the Discord app installed on the same device.
