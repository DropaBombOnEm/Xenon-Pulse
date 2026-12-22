# Remote control (controller over the network)

Xenon Pulse can send controller input to a modded Xbox 360 from an on-screen pad and/or any gamepad
connected to the phone (Xbox 360 wired, Xbox One/Series over Bluetooth or USB, most others).

## Step 0 findings: does Aurora or XBDM already accept input?

Not established. Neither the app's existing Aurora Nova client (`/title`, `/system`, `/temperature`,
`/memory`, `/profile`) nor XBDM (`xbeinfo`, `dirlist`, `getfile`, `dbgname`) exposes input, and a web
search found no public documentation of input injection in either. Things worth probing on a real
console before relying on the plugin: Nova routes such as `/input` or `/controller`, and the XBDM
reply to `help`/unknown commands. Record results here. Until one exists, input needs the plugin below.

## Console plugin

`console-plugin/` holds the source of a DashLaunch plugin, built with the open-source xsdk toolchain
(steps in `console-plugin/BUILD.md`). A prebuilt `console-plugin/out/xpad.xex` is included; review the
source and build it yourself if you prefer, for your own console. The plugin has been tested on a
console and works as expected. The Android side is tested against `tools/mock-console/xpad_mock_server.py`.

Load it from `launch.ini` (DashLaunch's `[Plugins]` section, which takes logical paths):

```
[Plugins]
plugin1 = Hdd:\Plugins\xpad.xex
```

Packets are signed with a built-in key (`xenon-pulse-remote-v1`), the same in the app and the plugin, so there is nothing to set up.
It is not a real secret (it is in the source): it keeps stray and casual packets out but not someone targeting you. The port is
`-DXPAD_PORT`.

## Protocol v1 (UDP, 32 bytes, little-endian)

| Offset | Size | Field |
|---|---|---|
| 0 | 4 | magic `XPAD` |
| 4 | 1 | version = 1 |
| 5 | 1 | type: 0 state, 1 hello (phone to console), 2 ack (console to phone), 3 open Guide (phone to console, experimental) |
| 6 | 1 | player 0-3 |
| 7 | 1 | flags: bit0 = authenticated |
| 8 | 4 | sequence (u32, wraps; the plugin drops older ones) |
| 12 | 2 | buttons (XInput bits) |
| 14 | 1 | left trigger 0-255 |
| 15 | 1 | right trigger 0-255 |
| 16 | 8 | LX, LY, RX, RY as i16 (up/right positive) |
| 24 | 8 | tag = first 8 bytes of HMAC-SHA256(secret, bytes 0..23); zeros if unauthenticated |

* The phone sends a hello once a second until it receives an ack, then state packets at about 65 Hz (each change is sent again on the next two ticks; a 10 Hz keep-alive otherwise)
  while anything changes and 10 Hz as keep-alive. With no state for ~250 ms the plugin returns the
  pad to neutral. Closing the app screen sends neutral packets for every slot.
* With a secret set the plugin must drop packets whose tag does not match. Without one, anyone on
  the LAN who can reach the port can press buttons, so set one.
* The plugin adds a per-player change counter (not the packet sequence) to the pad's `packet_number`, so keep-alive packets
  with an unchanged state never look like new input to the console (a quick tap is one press, not two).
* A program that reads key events (Aurora, the dashboard) gets the phone's input as key events only, not also through the polled
  state; getting both made one tap act twice. Other titles still get the polled state.
* Original Xbox layout: Black and White are sent as LB and RB (what the 360 compat layer expects).
* Rumble feedback is not part of v1.

## Type 3: open Guide (experimental)

The Guide button is not part of the pad state games read; xam handles it internally. Type 3 asks the plugin to call xam's
`XamShowGuideUI` (ordinal 772, confirmed in xkelib's export lists and Xenia's table). The **signature is unverified**: the plugin
calls it as `(user, 0, 0)`. Same 32-byte layout and HMAC rules as state packets; `player` is the user index; payload ignored; no
reply. The plugin acts at most once per 2 s and logs `xpad: guide user=N rc=XXXXXXXX`. Test with `tools/mock-console/send_guide.py`.
Build it out with `-DXPAD_GUIDE=0`.
