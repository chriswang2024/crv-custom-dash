<h1 align="center">Dashi</h1>

<p align="center">
  <b>Dashi is a beta Android app for the 2022 Honda CR-V. It features CarPlay music and directions in the cluster, redesigned climate controls, and experimental Wireless CarPlay on the head unit.</b><br>
</p>

<p align="center">
  <a href="https://github.com/chriswang2024/crv-custom-dash/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/chriswang2024/crv-custom-dash?style=flat-square&color=81d4ff"></a>
  <a href="LICENSE"><img alt="MIT license" src="https://img.shields.io/github/license/chriswang2024/crv-custom-dash?style=flat-square&color=8bd8a2"></a>
  <img alt="Android 4.2.2" src="https://img.shields.io/badge/Android-4.2.2-3ddc84?style=flat-square&logo=android&logoColor=white">
  <img alt="Honda CR-V 2022" src="https://img.shields.io/badge/Honda-CR--V%202022-cc0000?style=flat-square">
</p>

<p align="center">
  <img src="docs/media/dash-demo.gif" width="800" alt="Animation of a CR-V instrument cluster. The speedometer and tachometer move while Dashi's card shows turn directions on the left and the playing song on the right. Directions count down, the song is skipped forward and back, and the volume changes.">
</p>

<p align="center">
  <sub>Animated recreation</sub>
</p>

## Instrument cluster

Scroll to the **Navigation** page on the instrument cluster to see your next Apple Maps turn alongside the song's title, artist, album art and progress.

<table>
  <tr>
    <td align="center" width="50%"><img src="docs/media/clip-directions.gif" alt="Distance to the turn counting down from 0.4 to 0.2 miles"><br><b>Directions follow Apple Maps</b></td>
    <td align="center" width="50%"><img src="docs/media/clip-next.gif" alt="The progress bar fills and the next song slides in"><br><b>Next song</b></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/media/clip-previous.gif" alt="A streak runs back along the progress bar and the previous song slides in"><br><b>Previous song</b></td>
    <td align="center"><img src="docs/media/clip-volume.gif" alt="A volume bar replaces the progress bar as the volume rises from 12 to 20"><br><b>Volume</b></td>
  </tr>
</table>

## Climate on the head unit

Both climate features are experimental and off by default. Open Dashi and turn them on individually under **Head unit**.

<table>
  <tr>
    <td align="center" width="50%"><img src="docs/media/climate-bubbles.gif" alt="Driver and passenger temperatures, fan speed, and volume appear briefly in bubbles at the bottom of the CarPlay app grid."><br><b>Climate and volume bubbles</b></td>
    <td align="center" width="50%"><img src="docs/media/climate-screen.gif" alt="Dashi's climate screen shows the two seat temperatures. The fan bar fills as the speed rises, then the airflow mode, driver temperature and A/C selection change."><br><b>Climate screen</b></td>
  </tr>
</table>

- **Climate and volume bubbles** replace the factory pop-up bar (that usually shows at the top) while CarPlay is on screen. Driver and passenger temperatures appear at the lower corners. Fan speed and volume appear in the center. The bubbles disappear after a few seconds.
- **Climate screen** redraws the screen you open with Honda's climate controls. Touches go through to the factory controls, and the screen works with or without CarPlay. The seat displays show the last temperatures Dashi heard.

## Settings and setup check

The setup check opens the first time you run Dashi. It checks root access, the cluster display, vehicle data and the CarPlay screen, and shows what to check if anything fails.

<table>
  <tr>
    <td width="50%"><img src="docs/media/app-home.png" alt="The Dashi settings screen with now playing, the cluster controls, setup, demo and updates"></td>
    <td width="50%"><img src="docs/media/setup-check-3.png" alt="The setup check with every item passing"></td>
  </tr>
  <tr>
    <td><img src="docs/media/setup-check-2.png" alt="The setup check running, waiting for root access"></td>
    <td><img src="docs/media/setup-check-4.png" alt="The setup check finding root access denied, with the fix beside it"></td>
  </tr>
</table>

<sub>Android emulator screenshots at the head unit's 800 × 480 resolution.</sub>

## Wireless CarPlay

The 2022 CR-V's head unit only does CarPlay over USB. Dashi's **Wireless CarPlay** switch makes the head unit start its
own Wi-Fi network and tell your iPhone that it can use CarPlay wirelessly. It takes about 30 seconds to connect and wired CarPlay stays available.

**It is experimental and not a Dashi-only install:** it needs extra files on the head unit, and it can fail to connect or
send sound to HandsFreeLink bluetooth instead of CarPlay. Read [the Wireless CarPlay guide](wireless/README.md) for the
requirements, the installer, what to expect and the risks before you try it.

## Safety

Dashi draws over parts of the factory display. Brake Hold, Auto Engine Start/Stop Off, and Door Open messages have appeared over the cluster card in testing. Collision warnings and rear camera visibility with the climate overlay enabled are unverified. Test only while parked, and use the factory instruments for driving information.

## Requirements

- A 2022 Honda CR-V with the 7-inch `MY16ADA` head unit running Android 4.2.2. That's the unit tested so far, but it should work on other 5th gen CR-V 7-inch head units. Compatibility with other models and head units is unverified, but I know many other Hondas run Android 4.2.2 head units, so feel free to try and adapt Dashi to your vehicle! Pull requests appreciated.
- Root access on the head unit and a way to install APKs, such as ADB or Honda Installer.
- An iPhone connected over wired CarPlay for now playing, Apple Maps directions and the head unit bubbles. **Wireless CarPlay** is experimental and needs its own [install](wireless/README.md). The climate screen can be used without an iPhone.

## Install a release

The GitHub release includes a ready-to-install APK.

### 1. Root the head unit and turn on ADB

Dashi needs a rooted head unit and a way to install APKs. If you aren't familiar with what rooting, what an APK is, or what ADB is, I recommend doing some research before you try this. Here is how I did it.

**No guarantee this will work on your head unit or your computer. Do this at your own risk.**

- I rooted my head unit with [this guide on the XDA forums](https://xdaforums.com/t/guide-how-to-enter-developer-mode-on-2017-honda-civic-and-now-root-install-apps.3621582/). [This video](https://www.youtube.com/watch?v=M30YYQloRFU) may also help, since it shows the same process. Follow it until the rooting finishes. It goes on to install other things, such as Google Play Services, that Dashi doesn't need. Dashi only needs root access.
- My CR-V doesn't have the "Menu" button that the video uses to open some of the developer menus. [This video](https://www.youtube.com/watch?v=2yqIgqwpFcU) shows how to open the same menus with different button combinations.
- To enable developer options on my head unit, I had to tap these items in this order:
  1. Kernel version
  2. Model number
  3. Build number (again!)
  4. Status (the top item on the page)
- After rooting, leave USB debugging turned on. This lets you use ADB over Wi-Fi.
- Wired CarPlay stopped working for me after I used the driver-side USB port to root the head unit. Two things fixed it. First, switch the head unit's USB back to "Host" mode. If that doesn't work, reboot the head unit by pressing and holding the VOL/Power knob.
- Find the head unit's IP address: open the head unit's settings, go to Wi-Fi and tap your network. The IP address is shown there.

### 2. Install Dashi

1. Download [custom-dash.apk](https://github.com/chriswang2024/crv-custom-dash/releases/latest/download/custom-dash.apk).
2. With ADB, connect to the head unit and install it:

   ```sh
   adb connect <head-unit-ip>:5555
   adb install -r custom-dash.apk
   ```

   Or copy the APK to the head unit and open it with the preinstalled Honda Installer. You may also be able to install it from a USB drive plugged into the head unit, but I haven't tried that.
3. Follow [first launch](#first-launch) to run the setup check.

## First launch

1. While parked, turn on the car and connect your iPhone to CarPlay.
2. Open Dashi on the head unit. Look for the speedometer icon. When the setup check opens, press **Start check**.
3. Select **Navigation** on the instrument cluster. **Show card at car start** is on by default.

Use **Show demo** to preview the cluster card without CarPlay, or **Check setup** to run the checks again.

## Diagnostic logs

Dashi keeps a rolling log of up to 20 MB in `/sdcard/crv-dash/logs` on the head unit, so that a problem such as a failed wireless connection can be looked into after it happens. It records timings and states from the CarPlay, Bluetooth and Wi-Fi software, not the audio or your music. Bluetooth addresses, phone names and Wi-Fi names are masked as they are written, and lines that could hold a password or a song title are dropped. Nothing leaves the head unit unless you copy the files off and send them. Look through them before you post them. Turn **Keep diagnostic logs** off in Dashi to stop recording, or tap **Clear logs** to delete them.

## Updates

Each push to `main` that changes the app builds a new [release](https://github.com/chriswang2024/crv-custom-dash/releases). Connect the head unit to Wi-Fi and tap **Update now** in Dashi to install the latest release. This needs root access.

With **Update automatically** on, Dashi checks about 30 seconds after the car starts and retries once a minute if it can't reach GitHub, up to 10 attempts. It waits at least 10 minutes between successful checks and defers while experimental wireless CarPlay is active. Installing an update briefly restarts the cluster card. Your settings are kept: a toggle that was on or off stays that way after an update. Automatic updates are off by default.

Android only accepts an update signed with the same key as the installed app, so the button works if you installed the APK from a release. If you build your own, change the address in `Updater.java` to your fork and add your signing key as described in `.github/workflows/release.yml`.

## Project layout

| Path | Contents |
| --- | --- |
| `src/main/java/com/crv/dash/` | The app |
| `src/main/assets/` | Font and the small label images used to find the directions |
| `wireless/` | Wireless CarPlay: installer, on-unit scripts, helper app and receiver library source ([guide](wireless/README.md)) |
| `.github/workflows/release.yml` | Builds and publishes each release |
| `docs/media/` | README demos and screenshots |
| `docs/render/` | Browser preview and capture scripts for the cluster animations |
| `build.ps1` | Builds and signs the APK on Windows or macOS, without Gradle |

## Build and install

Build it yourself if you want to change the code, use your own font, or publish updates from your own fork. Otherwise, [install a release](#install-a-release) instead.

You'll need Windows or macOS (on macOS, install PowerShell 7), a JDK (the one in Android Studio works), and Android SDK Platform 34, Build-Tools 35.0.0 and Platform-Tools.

Install the SDK packages in Android Studio's SDK Manager. Enable **Show Package Details** under **SDK Tools** to select Build-Tools 35.0.0.

On Windows, run these commands from the project root.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\build.ps1
adb install -r .\build\custom-dash.apk
```

On macOS, run these commands from the project root.

```sh
pwsh -NoProfile -File ./build.ps1
"$HOME/Library/Android/sdk/platform-tools/adb" install -r ./build/custom-dash.apk
```

If the script can't find your SDK or JDK, pass `-AndroidSdk <path>` or `-JavaHome <path>`.

The first build creates `build/custom-dash-test.jks`. Keep this signing key private and copy it to the same location before building on a new computer so that new APKs can update the installed app.

A first install over ADB may be refused by Honda's app whitelist. If so, copy the APK to the head unit and install it with the preinstalled Honda Installer. Then follow [first launch](#first-launch).

To use a font of your own, save it as `local/assets/fonts/personal.otf` before building. For APKs you plan to share, build with `-NoLocalAssets` to use the bundled Inter font.

## License

The code is released under the [MIT License](LICENSE). Bundled and third-party material keeps its own terms.

## Credits

Text is set in [Inter](https://github.com/rsms/inter), under the [SIL Open Font License](src/main/assets/fonts/LICENSE.txt).

Updates use [Conscrypt](https://github.com/google/conscrypt), under the [Apache License 2.0](src/main/assets/licenses/conscrypt.txt).

Wireless CarPlay's receiver library includes [libopus](https://opus-codec.org/), under the [BSD license](wireless/receiver/licenses/opus-COPYING.txt). Its protocol notes draw on community projects such as [MHI2Q_WiFi_CarPlay](https://github.com/congobg/MHI2Q_WiFi_CarPlay).

This project is not affiliated with or endorsed by Honda or Apple. CarPlay and Apple Maps are trademarks of Apple Inc.

Claude Code and OpenAI Codex were used to write and iterate on this project.
