# Building xpad.xex (xsdk route, no Microsoft SDK)

Status: compiles with xsdk (a prebuilt `out/xpad.xex` is in the repo) and has been tested on a console, where it works as expected. If something differs on your setup, read the log (see "Check it worked" below).

You need a PC with Windows 10/11 + WSL 2 (or Linux), ~10 GB free, and an RGH/JTAG console running Aurora with
DashLaunch. Everything below runs inside WSL Debian. From Windows PowerShell: `wsl --install -d Debian`, reboot if asked,
then open "Debian" from the Start menu.

## 1. One-time: xsdk and its compiler (~10-30 min)
```
sudo apt update
sudo apt install build-essential bison flex texinfo libgmp-dev libmpfr-dev libmpc-dev curl xz-utils patch python3 cmake ninja-build git
git clone https://github.com/xenosworks/xsdk.git ~/xsdk
cd ~/xsdk && PREFIX=$HOME/xsdk-gcc WORK=$HOME/xsdk-gcc-work JOBS=$(nproc) tools/toolchain/build.sh
cd ~/xsdk && make -j$(nproc)          # builds build/libxsdk_plugin.a, which the plugin links
```

## 2. Build the plugin
Copy this repo's `console-plugin/xsdk/` folder into Debian (e.g. `~/xpad`; builds are much faster outside `/mnt/c`), then:
```
cd ~/xpad
cmake -S . -B build -G Ninja -DCMAKE_TOOLCHAIN_FILE=$HOME/xsdk/cmake/xsdk.cmake -DXSDK_TOOLCHAIN=$HOME/xsdk-gcc \
      -DXPAD_PORT=7301
cmake --build build
```
Result: `build/xpad.xex`. Packets are signed with a built-in key that the app also has, so no setup is needed (it is not a
real secret).

`tools/check_plugin.py` runs automatically and fails the build if the code contains floating-point/VMX instructions. If the
build fails with a link error about `memcpy`/`memset`/`strlen`, paste it to me.

## 3. Install
1. Copy `xpad.xex` to the console, e.g. `Hdd:\Plugins\xpad.xex` (FTP via Aurora).
2. In `launch.ini` (DashLaunch), under `[Plugins]`, add `plugin1 = Hdd:\Plugins\xpad.xex` (next free number).
3. Reboot the console.
4. Make sure the console and phone are on the same network and the app's console IP is right.

## 4. Check it worked
- `xpad.log` should appear at the root of the console's hard-disk partition 1 (`\Device\Harddisk0\Partition1\xpad.log`).
  Good: `xpad: hooked XamInputGetState (...)` and `xpad: listening`.
- If you see `layout assumption wrong`, `refusing to patch` or `not parsed`, the hook was NOT installed (by design, nothing was
  written). Send me the log.
- In the app: open Controller. The chip should change from "plugin not detected" to "plugin connected".
- The hook only affects titles launched **after** the plugin loaded. Relaunch the game from Aurora after the console boots.
