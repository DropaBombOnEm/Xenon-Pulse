# In-app updates

Xenon Pulse checks <https://github.com/DropaBombOnEm/Xenon-Pulse/releases> for a newer version. In Settings > App updates you can
press **Check for updates**, turn automatic checks off, or choose how often they run (6 hours, 12 hours, daily by default,
3 days, weekly). Automatic checks run when the app is opened and the chosen time has passed since the last check.

When a newer release exists, the app shows its notes and offers **Download and install**. Android then asks you to confirm the
install (and, the first time, to allow installs from Xenon Pulse). **Skip this version** hides that release from automatic checks.

## Publishing a release the updater understands

1. In `app/build.gradle.kts` raise `versionName` (for example `1.1`) and `versionCode`, then build the signed release APKs with the
   same upload key as before (a different key cannot update an installed app).
2. On GitHub create a release tagged `v1.1` (the tag must match `versionName`; a leading `v` is ignored). Draft and pre-releases are not offered.
3. Attach the per-CPU APKs. The updater picks the one whose file name contains the phone's CPU type: `arm64-v8a`, `armeabi-v7a` or `x86_64`
   (for example `XenonPulse-arm64-v8a-release.apk`). A file with `universal` in its name is the fallback.
4. Write the release notes in the description; they are shown in the update dialog.

Only download links on `https://github.com/` are used.
