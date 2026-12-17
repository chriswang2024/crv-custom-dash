<h1 align="center">Dashi</h1>

<p align="center">
  <b>The song that's playing and your next turn, right in the instrument cluster.</b><br>
  Dashi is an experimental Android app for the 2022 Honda CR-V's head unit, fed by CarPlay.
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
  <sub>Animated recreation with made-up songs and routes</sub>
</p>

## What it does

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

### On the head unit

The settings screen, and the setup check that opens the first time. It confirms root access, the cluster display, the car's data and the CarPlay screen, and says what to do about anything that's wrong.

<table>
  <tr>
    <td width="50%"><img src="docs/media/app-home.png" alt="The settings screen: now playing, cluster toggles, setup and updates"></td>
    <td width="50%"><img src="docs/media/setup-check-3.png" alt="The setup check with every item passing"></td>
  </tr>
  <tr>
    <td><img src="docs/media/setup-check-2.png" alt="The setup check running, waiting for root access"></td>
    <td><img src="docs/media/setup-check-4.png" alt="The setup check finding root access denied, with the fix beside it"></td>
  </tr>
</table>

<sub>Captured in the Android emulator at the head unit's 800 × 480.</sub>

## Features

- **Now playing:** title, artist, album, artwork and song progress.
- **Turn directions:** the arrow, distance and street name from Apple Maps over CarPlay, shown next to the music.
- **Climate screen (experimental):** the factory climate screen redrawn in a CarPlay Ultra style. The buttons still go to the factory controls underneath. It reads the screen with root, so a few single-pixel dots may show.
- **Dashi Home launcher (experimental):** open **Head unit → Dashi Home launcher → Set Dashi as Home**, then select **Dashi Home → Always** in Android’s launcher picker. Dashi opens factory apps from its own tiles, shows driver and passenger setpoints and brief volume feedback in its status strip, and uses the same bottom fan bubble as CarPlay. Use **Restore factory Home** in the launcher menu to return to Honda’s launcher.
- **Climate and volume bubbles (experimental):** over CarPlay, the fan, temperature and volume changes appear as small bubbles at the bottom instead of the factory bar that covers the top of the map. Both are off until you turn them on in the app.
- **Runs by itself:** Dashi appears when the car is on and can be switched off in the app.
- **Updates over Wi-Fi:** the **Update** button installs the newest release from GitHub. **Update automatically** does it each time the car starts.

## Safety

Dashi is drawn on top of the factory cluster display, and its effect on factory warnings **has not been tested**. Do not rely on it for driving information, and test only while parked.

Some factory popups do appear over Dashi, such as Brake Hold and Auto Engine Start/Stop Off. That doesn't mean forward collision or other safety warnings will. I haven't tested those (partly because I'm not trying to get into a collision), so assume Dashi could hide them. I'll update this description if I find out.

This is beta software, provided as is. Using it is at your own risk.

## Requirements

- A 2022 Honda CR-V head unit running Android 4.2.2.
  - I've only tested it on a 2022 CR-V (one `MY16ADA` unit with the 7-inch head unit), but it should at least work on any 5th-gen, 7-inch CR-V head unit. Other Hondas have head units with Android 4.2.2 too, but I don't know whether the app works on them. Feel free to try and adapt it to your own! Pull requests are appreciated.
- A rooted head unit (you can try Honda Hack or something else). Turn directions, the volume bar, the skip animations and updates all use root. I haven't tried the app without it, so I don't know what else works.
- A way to install APKs. I use ADB (I turned on USB debugging in my car's developer settings), but you may be able to install from a USB drive instead. I haven't tried that.

## Install a release

If you just want to try out Dashi, you don't need to build anything.

### 1. Root the head unit and turn on ADB

Dashi needs a rooted head unit and a way to install APKs. If you aren't familiar with what rooting or an APK is, I recommend doing some research before you try this. Here is how I did it.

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
3. Open Dashi once (see below).

Once installed, Dashi can update itself over Wi-Fi (see [Updates](#updates)), so you only need to do this once.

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

A first install over ADB may be refused by Honda's app whitelist. If so, copy the APK to the head unit and install it with the preinstalled Honda Installer.

Open Dashi once after installing (the app icon has no label, so look for the speedometer icon). The setup check opens by itself: park the car, turn it on, connect your iPhone, and press **Start check**. Then select the Navigation page on the cluster. **Show demo** previews the layout without CarPlay. **Check setup** on the main screen runs the check again.

I use ADB over Wi-Fi, since wired CarPlay takes up the USB port. I connect my laptop and head unit to my iPhone's hotspot, then run `adb connect <head-unit-ip>:5555`. It works great! Only do this on a network you trust.

## Updates

Each push to `main` that changes the app builds a new [release](https://github.com/chriswang2024/crv-custom-dash/releases). With the car on Wi-Fi, tap **Update** in the app to install it. This needs root access.

Switch on **Update automatically** and the app checks GitHub each time the car starts, about 30 seconds after the ignition goes on. If Wi-Fi isn't up yet, it tries once a minute for 10 minutes. A newer version is installed without opening the app, and the card restarts for a few seconds. It checks at most once every 10 minutes, and skips while wireless CarPlay is running. The switch is off until you turn it on.

Android only accepts an update signed with the same key as the installed app, so the button works if you installed the APK from a release. If you build your own, change the address in `Updater.java` to your fork and add your signing key as described in `.github/workflows/release.yml`.

## Project layout

| Path | Contents |
| --- | --- |
| `src/main/java/com/crv/dash/` | The app |
| `src/main/assets/` | Font and the small label images used to find the directions |
| `.github/workflows/release.yml` | Builds and publishes each release |
| `docs/render/` | Makes the animations above: a replica of the cluster that runs in a browser, and the scripts that capture it |
| `build.ps1` | Builds and signs the APK on Windows or macOS, without Gradle |

To use a font of your own, save it as `local/assets/fonts/personal.otf` before building.

## License

The code is released under the [MIT License](LICENSE). Bundled and third-party material keeps its own terms.

## Credits

Text is set in [Inter](https://github.com/rsms/inter), under the [SIL Open Font License](src/main/assets/fonts/LICENSE.txt).

Updates use [Conscrypt](https://github.com/google/conscrypt), under the [Apache License 2.0](src/main/assets/licenses/conscrypt.txt).

This project is not affiliated with or endorsed by Honda or Apple. CarPlay and Apple Maps are trademarks of Apple Inc.

Claude Code was used to write and iterate on this project.
