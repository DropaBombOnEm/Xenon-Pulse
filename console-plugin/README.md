# xpad console plugin

Receives the Xenon Pulse controller packets (see ../docs/remote-control.md) and overlays them on `XamInputGetState`.

- `xsdk/` - the plugin, C, built with the open-source xsdk toolchain. Build and install steps: `BUILD.md`.
- `legacy-xdk/` - an earlier version for the Microsoft XDK; superseded, kept for reference.
- `sha256.h` / `test_sha256.c` - HMAC-SHA256, verified against Python on a PC (the same header is copied into `xsdk/`).

**Untested on a console.** The hook finds xam.xex's export table through assumed memory layouts and refuses to patch unless
they check out; the log says which.
