<h1 align="center">Dashi</h1>

<p align="center">
  Dashi is a beta Android app for the 2022 Honda CR-V. It brings numerous quality-of-life upgrades to the instrument cluster and head unit.<br>
</p>

<p align="center">
  <img src="docs/media/dash-demo.gif" width="800" alt="Animation of a CR-V instrument cluster. The speedometer and tachometer move while Dashi's card shows turn directions on the left and the playing song on the right. Directions count down, the song is skipped forward and back, and the volume changes.">
</p>

<p align="center">
  <sub>Animated recreation</sub>
</p>

## Dashi in the instrument cluster

Select the **Navigation** page on the instrument cluster to see your next Apple Maps turn beside the music. Dashi can also replace Honda's factory overlay whenever you change volume or skip a song!

<table>
  <tr>
    <td align="center" width="50%"><img src="docs/media/draft/clip-directions.gif" alt="The distance to a right turn on Juniper Way counts down beside the playing song."><br><b>Apple Maps directions</b></td>
    <td align="center" width="50%"><img src="docs/media/draft/clip-next.gif" alt="The progress bar fills in blue and the next song slides in from the right."><br><b>Next song</b></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/media/draft/clip-previous.gif" alt="A blue streak travels back along the bar and the previous song slides in from the left."><br><b>Previous song</b></td>
    <td align="center"><img src="docs/media/draft/clip-volume.gif" alt="The volume rises and falls, then the song progress bar returns."><br><b>Volume</b></td>
  </tr>
  <tr>
    <td colspan="2" align="center"><img src="docs/media/range-corner.png" width="50%" alt="The instrument cluster card with a fuel pump icon and 388 miles of range at the bottom left, level with the outside temperature, odometer and clock."><br><b>Vehicle range</b><br><sub>Shows distance to empty in the bottom left</sub></td>
  </tr>
</table>

## Dashi on the head unit

<table>
  <tr>
    <td width="58%"><img src="docs/media/draft/climate-bubbles.gif" alt="Temperature, fan speed and volume bubbles appear along the bottom of the CarPlay app grid."></td>
    <td><b>Climate and volume bubbles</b><br><br>Adjust the temperature and a bubble appears on that side of the screen. Fan speed and volume appear in the middle. This replaces the annoying bar that Honda displays (the one that covers the top of CarPlay) whenever there is a volume or climate change. </td>
  </tr>
  <tr>
    <td><img src="docs/media/draft/spotify-jam.gif" alt="A sample Jam code expands over the queue, then shrinks back when dismissed."></td>
    <td><b>Spotify Jam</b><br><br>Open <b>Queue &amp; Jam</b> in Spotify on CarPlay. Tap the QR code to enlarge it so passengers can scan from their seats. Tap outside the code to return to the queue.</td>
  </tr>
</table>

### Dynamic Loudness Compensation

Boosts bass around 55 Hz in wired CarPlay at low volumes. Choose **Low**, **Med**, **High**, or **Extra High**. The boost tapers to zero at Honda media volume 15.

### Custom EQ

In **Head unit**, turn on **Custom EQ** and choose **Adjust EQ bands**. Use the **Preset** dropdown to compare **Flat**, **Bass Boost**, **Rock**, **Vocal**, **Bright**, and **Reduce Rattle** while music plays. The **+** and **−** buttons move each band by 0.5 dB, up to 6 dB in either direction. Adjusting a band saves the resulting curve as **Custom**, which you can return to after trying any preset.

Custom EQ processes wired CarPlay music on Honda firmware `1.F1A7.11` and can be used with Dynamic Loudness Compensation. If Dashi asks you to unplug the iPhone, reconnect it once the receiver is ready. To find a door rattle, center Honda’s tone controls, turn off Dynamic Loudness Compensation while tuning, and try small cuts at 63, 100, and 160 Hz one at a time on a song that reliably rattles the door.

## Wireless CarPlay

The 2022 CR-V's only supports CarPlay wired over USB, but Dashi can add wireless capability.

**It is experimental and requires extra installation. Only installing the Dashi app will not provide Wireless CarPlay automatically.** Read [the Wireless CarPlay guide](wireless/README.md) for the requirements, the installer, what to expect and the risks before you try it.

Current state: usable with some known bugs. Read [the Wireless CarPlay guide](wireless/README.md) for more information.

## Safety

Dashi draws over parts of the factory display. **It is possible that certain factory messages may not appear over Dashi.** I've personally seen Brake Hold, Auto Engine Start/Stop Off, and Door Open messages appear over Dashi in the instrument cluster while testing. I haven't tested Forward Collision Warnings (mostly because I'm not trying to crash).

It's unlikely that Dashi will cause damage to or brick your head unit. Rooting the head unit likely carries the largest risk in the installation process.

## Requirements

- A 2022 Honda CR-V with the 7-inch `MY16ADA` head unit running Android 4.2.2. Dashi should work on other 5th gen CR-V 7-inch head units (but I haven't tested them). Compatibility with other models and head units is unverified, but I know many other Hondas run Android 4.2.2 head units, so feel free to try and adapt Dashi to your vehicle! Pull requests appreciated.
- Root access on the head unit and a way to install APKs, such as ADB or Honda Installer.
- An iPhone connected over CarPlay.

## Install a release

The GitHub release includes a ready-to-install APK.

### 1. Root the head unit and turn on ADB

Dashi needs a rooted head unit and a way to install APKs. If you aren't familiar with what rooting, what an APK is, or what ADB is, I recommend doing some research before you try this. Here is how I did it.

**No guarantee this will work on your head unit or your computer. Do this at your own risk.**

(I hear Honda Hack works too for rooting certain Honda head units, I think it's much simpler than this process, but not free.)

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

Use **Show demo** to preview the instrument cluster card without CarPlay, or **Check setup** to run the checks again.

To show your distance to empty, park, then tap **Install range reader** under **Instrument cluster** and turn on **Show vehicle range**. Honda only gives the range to system apps, so the reader is a small system app that Dashi adds to the head unit's system partition. Writing to the system partition carries some risk. Tap **Uninstall range reader** to remove it. Do this before uninstalling Dashi or the reader will stay on the head unit.

## Diagnostic logs

Dashi can keep diagnostic logs of up to 20 MB in `/sdcard/crv-dash/logs` on the head unit to aid with development. Turn **Keep diagnostic logs** off in Dashi to stop recording, or tap **Clear logs** to delete them.

### Civic Diagnostic Tool

**The `civic-alpha` branch is currently in testing for use on the 10th generation Civic. CR-V users should use the `beta` branch.** On `civic-alpha`, park and open **Diagnostics → Diagnostic Tool**. Dashi walks you through various steps and generates diagnostic logs.

When **Diagnostic report ready** appears, use **Copy report** or run this command from a computer connected to the head unit over ADB. It saves the report in the current folder.

```sh
adb pull /sdcard/crv-dash/diagnostics/civic-report.txt .
```

## Updates

Each push to `beta` that changes the app builds a new [release](https://github.com/chriswang2024/crv-custom-dash/releases). The `civic-alpha` branch publishes experimental Civic builds as prereleases. 

Connect the head unit to Wi-Fi and tap **Update now** to install the latest build on your current channel. Use **Switch to civic-alpha** or **Switch to beta** in **Updates** to install the other branch and keep your settings.

With **Update automatically** on, Dashi checks about 30 seconds after the car starts and retries once a minute if it can't reach GitHub, up to 10 attempts.

Android only accepts an update signed with the same key as the installed app, so the button works if you installed the APK from a release. If you build your own, change the address in `Updater.java` to your fork and add your signing key as described in `.github/workflows/release.yml`.

## Project layout

| Path | Contents |
| --- | --- |
| `src/main/java/com/crv/dash/` | The app |
| `src/main/assets/` | Font, the small label images used to find the directions and the range reader's install script |
| `src/reader/` | The range reader, a second app packed into Dashi |
| `wireless/` | Wireless CarPlay: installer, on-unit scripts, helper app and receiver library source ([guide](wireless/README.md)) |
| `.github/workflows/release.yml` | Builds and publishes each release |
| `docs/media/` | README demos and screenshots |
| `docs/render/` | Browser preview and capture scripts for the instrument cluster animations |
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
