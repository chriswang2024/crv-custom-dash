# CR-V Cluster Display

An experimental Android app that puts the current song and Apple Maps turn directions on the instrument cluster of a 2022 Honda CR-V.

![Music card](docs/music-card.png)

![Navigation and music](docs/navigation-card.png)

*Rendered on an emulator with made-up sample data.*

## Features

- **Now playing:** title, artist, album, artwork and progress from CarPlay. Bluetooth supplies text without times. Android Auto and iPod are handled in code but untested.
- **Turn directions:** the arrow, distance and street name from Apple Maps over CarPlay, shown next to the music.
- **Runs by itself:** the card appears when the car is on and can be switched off in the app.
- **Updates over Wi-Fi:** the **Update** button in the app installs the newest release from GitHub.

## Safety

The card is drawn on top of the factory cluster display, and its effect on factory warnings **has not been tested**. Do not rely on it for driving information, and test only while parked.

Some factory popups do appear over the card, such as Brake Hold and Auto Engine Start/Stop Off. That doesn't mean forward collision or other safety warnings will. I haven't tested those (partly because I'm not trying to get into a collision), so assume the card could hide them. I'll update this description if I find out.

This is a personal project, provided as is. Using it is at your own risk.

## Requirements

- A 2022 Honda CR-V head unit running Android 4.2.2 (tested on one `MY16ADA` unit; other models and software versions may differ). It could work on similar Honda head units, but I haven't tested. Feel free to try and adapt it to your own!
- ADB access to the head unit for installing, and root access for turn directions.
- To build: Windows or macOS, a JDK (the one in Android Studio works), and Android SDK Platform 34, Build-Tools 35.0.0 and Platform-Tools. On macOS, install PowerShell 7.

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

Open the app once after installing (it has no name, so look for the speedometer icon), then select the Navigation page on the cluster. **Show demo** previews the layout without CarPlay.

I use ADB over Wi-Fi, since wired CarPlay takes up the USB port. I connect my laptop and head unit to my iPhone's hotspot, then run `adb connect <head-unit-ip>:5555`. It works great! Only do this on a network you trust.

## Updates

Each push to `main` that changes the app builds a new [release](https://github.com/chriswang2024/crv-custom-dash/releases). With the car on Wi-Fi, tap **Update** in the app to install it. This needs root access.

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
| `build.ps1` | Builds and signs the APK on Windows or macOS, without Gradle |

To use a font of your own, save it as `local/assets/fonts/personal.otf` before building.

## License

The code is released under the [MIT License](LICENSE). Bundled and third-party material keeps its own terms.

## Credits

Text is set in [Inter](https://github.com/rsms/inter), under the [SIL Open Font License](src/main/assets/fonts/LICENSE.txt).

Updates use [Conscrypt](https://github.com/google/conscrypt), under the [Apache License 2.0](src/main/assets/licenses/conscrypt.txt).

This project is not affiliated with or endorsed by Honda or Apple. CarPlay and Apple Maps are trademarks of Apple Inc.

Claude Code was used to write and iterate on this project.
