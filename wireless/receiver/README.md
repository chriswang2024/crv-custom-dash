# The receiver library (`libwcp.so`)

[Wireless CarPlay](../README.md)

`libwcp.so` is loaded into Honda's CarPlay receiver (`/system/bin/jmcs`) with `LD_PRELOAD`, through a wrapper script that
is bind-mounted over the receiver. It does nothing in any other process. On Bluetooth iAP2 links only, it:

- adds the wireless CarPlay transport to the receiver's identification message (`wcp_msg.c`, `wcp.c`),
- answers the iPhone's request for the Wi-Fi details (`0x5702` → `0x5703`) and its CarPlay start-session request with
  the network name, passphrase and channel from `/data/local/crv-wcp/wcp.conf`, which `wireless.sh` writes for each
  start. The same config selects the interface used to find the hotspot's IPv6 link-local address (`wlan0` by
  default, or `dashiap0` when keeping home Wi-Fi connected).
- patches the receiver's AirPlay audio setup in memory: AAC-LC and Opus decoders, the extra audio formats and the
  main-audio routing (`wcp_audio.c`, `wcp_aac.c`, `wcp_opus.c`),
- checks the bytes it is about to patch against a table made for the tested receiver, and changes nothing if one
  does not match (`wcp_patch.c`, `wcp_offsets.h`).

USB links (wired CarPlay) pass through untouched.

## Build

The shipped `bin/libwcp.so` was built with Android NDK r23c, the last release that supports API 17 (the head unit
runs Android 4.2.2), for 32-bit ARM:

```sh
armv7a-linux-androideabi16-clang -O2 -mthumb -Wall -Wextra -shared -fPIC -I<opus-1.5.2>/include \
    -o libwcp.so wcp.c wcp_msg.c wcp_patch.c wcp_aac.c wcp_audio.c wcp_opus.c \
    -L<folder with libopus.a> -lopus -llog -ldl -lm -Wl,--gc-sections
```

`libopus.a` is [libopus 1.5.2](https://downloads.xiph.org/releases/opus/opus-1.5.2.tar.gz) built fixed-point in plain C
with the settings in `opus/config.h`. Its licence is in `licenses/opus-COPYING.txt`. The Opus build script is not included. A
rebuild is not expected to be byte-identical to the shipped file, and the controller only accepts the shipped one
(it checks the MD5 sum listed in `../MANIFEST`). To use your own build, change that sum in `../device/wireless.sh`
(`checked_files`) and `../MANIFEST`.

`wifi-ap.c` builds the separate interface helper. The install includes a static ARM build, using Zig 0.15.2:

```sh
zig cc -target arm-linux-musleabi -mcpu=cortex_a9 -Os -static -s -Wall -Wextra -Werror wifi-ap.c -o wifi-ap
```

Update its checksum in the same two files when replacing the binary.

## What it patches

`wcp_offsets.h` lists the receiver functions it hooks, their offsets in the factory `/system/bin/jmcs`, and the first
eight bytes expected at each. The audio patches are in `wcp_audio.c`. It only works on the exact receiver with MD5
`e0fcd24263738804ee29702e61924896`.

The one-byte change to Honda's media library (`libmedia_core_service_jni.so`) is not in this library. The installer
makes it on the head unit, at file offset 170894 (`0x29b8e`): the value `jniIAPauthStart` returns when no USB connection
is pending changes from `0x32` (failure) to `0`, so that starting authentication succeeds with no iPhone on USB.
