# Discord presence: how it works and how to debug it

## How a publish travels

1. `MonitorViewModel` publishes twice per game change: once from the cached catalog row
   (instant text + boxart), once after enrichment (IGDB/XboxUnity, canonical OG name).
2. `DiscordPresence` diffs the payload (key + 5 s floor) and hands the newest state to
   `libxenonpulse_discord_jni.so`.
3. The native worker keeps only the **newest** queued state, so the two Kotlin publishes
   collapse into a single IPC write per window. That is expected, not a bug.
4. The SDK writes the activity into the Discord client over its local RPC channel.

## Invariant: do NOT call `Client::Connect()`

The SDK header states that while the client is *not* connected, `UpdateRichPresence`
still "sets the rich presence in the current user's Discord client when available", and
that on connect presence is **cleared**. An earlier attempt to "fix" a blank card by
calling `Connect()` produced only:

```
status changed: 2 error 0 detail 0     Connected
status changed: 0 error 2 detail 4004  Disconnected   <- Discord: authentication failed
```

i.e. an auth storm against a third-party client, plus a cleared card. The app publishes
in the documented disconnected mode on purpose.

## Blank card checklist

Work down this list; each step is cheaper than the next.

1. Is the app actually sending? `adb logcat -s DiscordJni DiscordPresence` should show
   `sending activity details='…'` at least every 90 s (heartbeat). If not, the process is
   probably frozen because the screen is off - a backgrounded app on ColorOS is frozen
   within seconds, which also kills `PollIdentity` logs.
2. Discord -> Settings -> Privacy & Safety -> **Activity Status** must be on.
3. **Clear the Discord client's cache.** This has resolved a blank card that no code
   change could explain: the client persists per-app RPC state (session/registry entry,
   cached app metadata, last rendered activity), and that state goes stale when the game
   is force-stopped mid-session, reinstalled, or when a `Connect()` attempt fails auth.
   Until it is dropped, the client accepts writes and renders nothing.
   - Android Settings -> Apps -> (Discord client) -> Storage -> **Clear cache**
     (not "Clear data": that logs the client out for no benefit).
4. Confirm the target package in Settings -> Discord matches what is installed
   (`app.valenced`, service `app.valenced/com.discord.socialrpc.DiscordRpcService`).

## Testing hygiene

- Never `am force-stop` either the app or the Discord client while checking the card;
  let both idle, or force-stop *both* and restart from cold.
- One `sending activity` line per 90 s heartbeat means the pipeline is alive end to end.
