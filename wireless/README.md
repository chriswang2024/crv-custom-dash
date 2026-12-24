# Wireless CarPlay for the 2022 CR-V

[Back to the main README](../README.md)

Wireless CarPlay on the 2022 Honda CR-V's 7-inch `MY16ADA` head unit, which only supports CarPlay over USB from the factory. When you
switch it on in Dashi, the head unit starts its own Wi-Fi network and tells your iPhone it can use CarPlay wirelessly.
Your iPhone joins the network and CarPlay appears on the screen, with sound through the car.

**This is experimental.** It was developed and tested on one car. It changes how the head unit's own CarPlay software
runs (only while it is switched on, and without writing to the head unit's system files), and parts of it are
fragile. Read [what to expect](#what-to-expect) and [the risks](#risks) before you install it.

**No guarantee this will work on your head unit. Do this at your own risk.**

## Requirements

- Everything in the main README's [requirements](../README.md#requirements): the rooted 2022 CR-V, ADB over Wi-Fi
  and Dashi installed and opened once.
- The head unit must be the same hardware and firmware as the tested one. The installer checks this and refuses
  otherwise: `ro.product.device` is `vcm30t30`, and `/system/bin/jmcs` and
  `/system/vendor/lib/libmedia_core_service_jni.so` have the MD5 sums listed under [what is on the unit](#what-is-on-the-unit).
- An iPhone paired with the car over Bluetooth (HandsFreeLink), with Wi-Fi and Bluetooth on and Personal Hotspot off.
- A computer with `adb`. On Windows, run the scripts from Git Bash or WSL.

## Install

1. Get this `wireless` folder: on the repository page, **Code → Download ZIP**, or `git clone`.
2. Connect to the head unit and run the installer from the folder:

   ```sh
   adb connect <head-unit-ip>:5555
   sh install.sh <head-unit-ip>
   ```

   It checks the bundle and the head unit, installs a small helper app (`com.crv.wcp`), copies the scripts and the
   receiver library to `/data/local/crv-wcp/`, and makes the patched media library from the head unit's own copy.
   It prints `setup: ok` when it is done. It does not touch `/system`, and it does not switch anything on.
3. If it says the helper app did not install, Honda's installer refused the `adb install`. Copy `bin/helper.apk` to
   the head unit and open it with the preinstalled Honda Installer, then run `install.sh` again.

### Keep home Wi-Fi connected (experimental)

Install with `sh install.sh --keep-home-wifi <head-unit-ip>`. Join your home Wi-Fi from Honda's Wi-Fi settings before
switching Wireless CarPlay on. Dashi starts the CarPlay hotspot on a second interface using the same channel, so
you can keep using ADB at the head unit's home-network address. When the head unit has no Wi-Fi client connection
at startup, Dashi uses the standalone hotspot.

This mode accepts channels 1–11, 149, 153, 157, 161, and 165. It needs the CarPlay subnet, `192.168.43.0/24`,
available. If the second hotspot cannot start while home Wi-Fi is connected, the controller restores wired CarPlay.
To switch back to the standalone hotspot, turn Wireless CarPlay off and remove `/data/local/crv-wcp/keep-home-wifi`
as root.

## Use

1. Park. Pair your iPhone with HandsFreeLink, leave Bluetooth and Wi-Fi on, and unplug USB.
2. Open Dashi on the head unit and switch **Wireless CarPlay** on. Dashi's status line under the switch shows
   progress.
3. After about half a minute the CarPlay screen appears and the sound plays through the car. From then on Dashi
   starts it again at every ignition-on while the switch stays on.

Plugging an iPhone into the driver-side CarPlay USB port gives wired CarPlay priority. If the wired screen does not
open after the handoff, unplug and reconnect the driver-side cable. The passenger port is charge-only while Wireless
CarPlay runs. Its USB data connection returns when Wireless CarPlay stops.

## What to expect

Measured on the tested car, from the moment Dashi starts it:

| Situation | Time to screen and sound |
| --- | --- |
| Switch on while the car is running | About 26 to 31 seconds |
| Ignition off for a minute or more, then on again (the head unit resumes from sleep) | About 35 to 45 seconds |

- **The head unit resumes from sleep and does not cold-boot at key-off**, with Wireless CarPlay left on. Early
  versions made the unit cold-boot every time. The cleanup now puts the head unit's Wi-Fi back before Honda
  switches it off about 8 seconds after key-off, or defers it to the next wake.
- **Sound sometimes comes out of HandsFreeLink** instead of CarPlay after the screen appears. Choose **CarPlay** in
  the iPhone's AirPlay output menu (or the Control Center audio output) and the sound moves over.
- **Some starts do not connect.** After a negotiation timeout, a dropped session, or a receiver or hotspot process
  exit during negotiation or playback, Dashi restores the factory receiver and tries again. It also retries when it
  cannot find a ready hands-free phone. It makes up to three retries, waiting 5, 15 and 30 seconds between cleanup
  and the next attempt. A stable connection resets the retry count. Key-off, switching Wireless CarPlay off or
  plugging the iPhone into the driver-side port cancels retries. If Dashi gives up, toggle Wireless CarPlay or
  use the driver-side USB port.
- **The standalone hotspot disconnects Wi-Fi ADB** when it starts. Use the experimental home Wi-Fi option above
  if you need both connections. Dashi's self-updates wait while Wireless CarPlay is active.
- Calls: it will not start while a call is active or a second phone is on hands-free.

## Risks

- **The network is not hidden from ADB.** The head unit's ADB over Wi-Fi has no key. While Wireless CarPlay runs,
  anyone who joins its network (name `CRV-Test`) can reach it. The password is random, made once on the head unit and
  saved by Dashi. Keep it to yourself and do not share the network with other people's devices.
- It uses the 5 GHz band, channel 149, with the US country code. Check that is lawful where you drive.
- It changes the head unit's running CarPlay software while it is on. Everything is a temporary mount that a reboot
  clears, but if something goes wrong a stuck CarPlay screen or a missing receiver is possible. See
  [recovery](#if-something-goes-wrong).
- It does not change Honda's files, but it is not endorsed by Honda or Apple.

## If something goes wrong

- Switch **Wireless CarPlay** off in Dashi. Wait until the status says CarPlay is USB only. That restores the factory
  receiver on its own.
- If CarPlay over USB does not come back, reboot the head unit: press and hold the VOL/Power knob. Turning the car off
  only puts the head unit to sleep and keeps temporary changes. A full reboot removes all of them.
- To keep a log for a bug report, run `sh collect.sh <head-unit-ip>`. It saves `wireless-log-<time>.txt`. It does not
  contain the Wi-Fi password, but it does contain your phone's Bluetooth address. Read it before posting it.

## Uninstall

Switch Wireless CarPlay off in Dashi, then run:

```sh
sh uninstall.sh <head-unit-ip>
```

It puts the factory receiver back if needed, removes the files from `/data/local/crv-wcp/` and uninstalls the helper
app. Dashi, its other features and wired CarPlay are not affected.

## What is on the unit

| File on the unit | Source |
| --- | --- |
| `/data/local/crv-wcp/wireless.sh` | `device/wireless.sh`. Dashi runs it at ignition-on and key-off. It starts the Wi-Fi access point, applies the receiver and watches the session. |
| `/data/local/crv-wcp/apply.sh`, `revert.sh` | Start and stop the receiver with the library loaded. They bind-mount; they do not write to `/system`. |
| `/data/local/crv-wcp/wrapper.sh` | Mounted over `/system/bin/jmcs` to load `libwcp.so`. |
| `/data/local/crv-wcp/dispatch.sh` | Reaches the system's shared mount namespace through the head unit's own ADB client on `127.0.0.1:5555`. |
| `/data/local/crv-wcp/libwcp.so` | `bin/libwcp.so`, built from [`receiver/`](receiver/). Tells the iPhone the car supports wireless CarPlay, answers its Wi-Fi request, and adds the audio formats the wireless protocol needs. |
| `/data/local/crv-wcp/wifi-ap` | `bin/wifi-ap`, a statically built helper that creates and removes the separate CarPlay hotspot interface. |
| `/data/local/crv-wcp/libmedia_core_service_jni.so` | Honda's media library from this head unit with one byte changed. Made by the installer. |
| `com.crv.wcp` | The helper app, `bin/helper.apk`, built from [`helper/`](helper/). It checks the live phone and call state, drops Bluetooth audio and reconnects hands-free so Honda's own service opens CarPlay. |

The installer refuses unless these factory files are present:

| Factory file | MD5 |
| --- | --- |
| `/system/bin/jmcs` | `e0fcd24263738804ee29702e61924896` |
| `/system/vendor/lib/libmedia_core_service_jni.so` | `2470d8b83c1a157278d9ed1f61db622e` |

The patched media library must come out as `39c7a4ba84575332fe4aec5b591fdf61`, or the installer stops. `MANIFEST`
lists the other checksums, and the controller checks them again every time it starts.

## Contributing

Pull requests that make this work on other Honda head units are welcome. Everything specific to the tested unit
(the two factory MD5 sums, the patched byte's offset, the function offsets in `receiver/wcp_offsets.h`) sits in
`device/setup.sh`, `device/wireless.sh` and `receiver/`. The [receiver notes](receiver/README.md) explain how the
library is built and what it patches.
