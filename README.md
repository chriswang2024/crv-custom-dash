<h1 align="center">CR-V Cluster Display</h1>

<p align="center">
  <b>The song that's playing and your next turn, right in the instrument cluster.</b><br>
  An experimental Android app for the 2022 Honda CR-V's head unit, fed by CarPlay.
</p>

<p align="center">
  <a href="https://github.com/chriswang2024/crv-custom-dash/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/chriswang2024/crv-custom-dash?style=flat-square&color=81d4ff"></a>
  <a href="LICENSE"><img alt="MIT license" src="https://img.shields.io/github/license/chriswang2024/crv-custom-dash?style=flat-square&color=8bd8a2"></a>
  <img alt="Android 4.2.2" src="https://img.shields.io/badge/Android-4.2.2-3ddc84?style=flat-square&logo=android&logoColor=white">
  <img alt="Honda CR-V 2022" src="https://img.shields.io/badge/Honda-CR--V%202022-cc0000?style=flat-square">
</p>

<p align="center">
  <img src="docs/media/dash-demo.gif" width="800" alt="Animation of a CR-V instrument cluster. The speedometer and tachometer move while the app's card shows turn directions on the left and the playing song on the right. Directions count down, the song is skipped forward and back, and the volume changes.">
</p>

<p align="center">
  <sub>An animated recreation with made-up songs and routes, not a photo. The card follows the app's own layout and timing.<br>The gauges around it only illustrate where the card sits.</sub>
</p>

## What it does

<table>
  <tr>
    <td align="center" width="50%"><img src="docs/media/clip-directions.gif" alt="Distance to the turn counting down from 0.4 to 0.2 miles"><br><b>Directions follow Apple Maps</b><br><sub>The arrow, distance and street are copied from the CarPlay screen as it changes.</sub></td>
    <td align="center" width="50%"><img src="docs/media/clip-next.gif" alt="The progress bar fills and the next song slides in"><br><b>Next song</b><br><sub>The wheel's Next button answers at once. The new song slides in when it's reported.</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/media/clip-previous.gif" alt="A streak runs back along the progress bar and the previous song slides in"><br><b>Previous song</b><br><sub>A streak runs back to the start, and the earlier song slides in from the left.</sub></td>
    <td align="center"><img src="docs/media/clip-volume.gif" alt="A volume bar replaces the progress bar as the volume rises from 12 to 20"><br><b>Volume</b><br><sub>The progress row becomes a volume bar for three seconds, then returns.</sub></td>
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

<sub>Captured in the Android emulator at the head unit's 800 × 480. The check results in the last three are scripted, because an emulator has no root or car.</sub>

### Straight from the app

These two were rendered by the app itself on an emulator, with made-up sample data.

![Music card](docs/music-card.png)

![Navigation and music](docs/navigation-card.png)

## Features

- **Now playing:** title, artist, album, artwork and progress from CarPlay. Bluetooth supplies text without times. Android Auto and iPod are handled in code but untested.
- **Turn directions:** the arrow, distance and street name from Apple Maps over CarPlay, shown next to the music.
- **Runs by itself:** the card appears when the car is on and can be switched off in the app.
- **Updates over Wi-Fi:** the **Update** button installs the newest release from GitHub. **Update automatically** does it each time the car starts.

## Safety

The card is drawn on top of the factory cluster display, and its effect on factory warnings **has not been tested**. Do not rely on it for driving information, and test only while parked.

Some factory popups do appear over the card, such as Brake Hold and Auto Engine Start/Stop Off. That doesn't mean forward collision or other safety warnings will. I haven't tested those (partly because I'm not trying to get into a collision), so assume the card could hide them. I'll update this description if I find out.

This is a personal project, provided as is. Using it is at your own risk.

## Requirements

- A 2022 Honda CR-V head unit running Android 4.2.2 (tested on one `MY16ADA` unit; other models and software versions may differ). It could work on similar Honda head units, but I haven't tested. Feel free to try and adapt it to your own!
- ADB access to the head unit for installing, and root access for turn directions.
- To build it yourself (not needed to install a release): Windows or macOS, a JDK (the one in Android Studio works), and Android SDK Platform 34, Build-Tools 35.0.0 and Platform-Tools. On macOS, install PowerShell 7.

## Install a release

You don't need to build anything. Download [custom-dash.apk](https://github.com/chriswang2024/crv-custom-dash/releases/latest/download/custom-dash.apk) and install it on the head unit with `adb install -r custom-dash.apk`, or copy it to the head unit and open it with the preinstalled Honda Installer. Then open the app once (see below). Later versions arrive through the app's own updates.

## Build and install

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

Open the app once after installing (it has no name, so look for the speedometer icon). The setup check opens by itself: park the car, turn it on, connect your iPhone, and press **Start check**. Then select the Navigation page on the cluster. **Show demo** previews the layout without CarPlay. **Check setup** on the main screen runs the check again.

I use ADB over Wi-Fi, since wired CarPlay takes up the USB port. I connect my laptop and head unit to my iPhone's hotspot, then run `adb connect <head-unit-ip>:5555`. It works great! Only do this on a network you trust.

## Updates

Each push to `main` that changes the app builds a new [release](https://github.com/chriswang2024/crv-custom-dash/releases). With the car on Wi-Fi, tap **Update** in the app to install it. This needs root access.

Switch on **Update automatically** and the app checks GitHub each time the car starts, about 30 seconds after the ignition goes on. If Wi-Fi isn't up yet, it tries once a minute for 10 minutes. A newer version is installed without opening the app, and the card restarts for a few seconds. It checks at most once every 10 minutes, and skips while wireless CarPlay is running. The switch is off until you turn it on.

Android only accepts an update signed with the same key as the installed app, so the button works if you installed the APK from a release. If you build your own, change the address in `Updater.java` to your fork and add your signing key as described in `.github/workflows/release.yml`.

## How it works

The app draws an Android `Presentation` on the head unit's second display, which appears in the cluster. Song data comes from the factory audio service.

CarPlay does not pass route data to Android on this unit, so the app captures the CarPlay screen and copies the pixels of the direction banner onto the cluster. No text is recognized, and frames stay in memory. This depends on the current iOS layout and an English-language phone.

## Project layout

| Path | Contents |
| --- | --- |
| `src/main/java/com/crv/dash/` | The app |
| `src/main/assets/` | Font and the small label images used to find the directions |
| `.github/workflows/release.yml` | Builds and publishes each release |
| `docs/render/` | Makes the animations above: a replica of the cluster that runs in a browser, and the scripts that capture it |
| `build.ps1` | Builds and signs the APK on Windows or macOS, without Gradle |

To use a font of your own, save it as `local/assets/fonts/personal.otf` before building.

## Regenerating the animations

`docs/render/dash.html` is a scripted replica of the cluster. Open it in a browser to watch the loop. To remake the GIFs in `docs/media/`:

```sh
cd docs/render
npm install puppeteer-core            # needs Chrome; set CHROME if it is not in the usual place
node render.mjs frames 20             # captures one loop at 20 frames a second
pip install pillow
python3 gifs.py frames ../media
```

## License

The code is released under the [MIT License](LICENSE). Bundled and third-party material keeps its own terms.

## Credits

Text is set in [Inter](https://github.com/rsms/inter), under the [SIL Open Font License](src/main/assets/fonts/LICENSE.txt).

Updates use [Conscrypt](https://github.com/google/conscrypt), under the [Apache License 2.0](src/main/assets/licenses/conscrypt.txt).

This project is not affiliated with or endorsed by Honda or Apple. CarPlay and Apple Maps are trademarks of Apple Inc.

Claude Code was used to write and iterate on this project.
