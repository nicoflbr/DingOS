<div align="center">

# DingOS

**A calm slideshow app for the CF106F digital photo frame.**<br>
Photos, clock and weather. No cloud, no account, no ads.

[![Build](https://github.com/nicoflbr/DingOS/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/nicoflbr/DingOS/actions/workflows/build.yml)
![Android 6.0+](https://img.shields.io/badge/Android-6.0%2B-6B6050)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0-6B6050)
[![License: MIT](https://img.shields.io/badge/License-MIT-6B6050)](LICENSE)

[Download](https://github.com/nicoflbr/DingOS/releases/latest) · [Setup and way back](docs/SETUP.md) · [Changelog](CHANGELOG.md)

<img src="docs/images/slideshow.png" width="820" alt="Slideshow: the photo on the left, a beige panel with analog clock, date and weather on the right">

<sub>The photo is a drawn sample image.</sub>

</div>

> [!NOTE]
> The app itself is currently in German only. See [Changing the language](#changing-the-language) if you want to adapt it.

## Features

- **Slideshow** with soft transitions, shuffled or in order. Photos that do not fill the screen get a blurred background.
- **Add photos** via USB from a PC or over Wi-Fi from a phone: scan the QR code, pick photos, send.
- **Manage photos** right on the frame: albums, favorites, rotate, move, delete. JPG files are rotated losslessly.
- **Capture date and place**, but only from real camera data. A mere file date is never shown. With the panel hidden, both stay on the photo as a small line, which can be turned off.
- **Memories:** photos taken on this day in earlier years come first and are marked "Heute vor ... Jahren", followed by photos from the same month. Applies to shuffled order.
- **Personal greeting** on the full screen after power-on, in the morning and on Christmas and New Year. From December 24 to 26 the welcome screen shows falling snow and "Schöne Weihnachten".
- **Weather and forecast for today** from Open-Meteo, the German Weather Service (DWD), MET Norway or your own JSON address.
- **Night mode** with adjustable times, as a dimmed clock or completely dark.
- **Updates** from this repository, on request or automatically. Off by default, see [Updates](#updates).

## Screenshots

<table>
<tr>
<td align="center" width="50%"><img src="docs/images/christmas.gif" alt="Falling snow with the text Schöne Weihnachten, Anna und Ben"><br><sub>Welcome screen from December 24 to 26</sub></td>
<td align="center" width="50%"><img src="docs/images/welcome.png" alt="Greeting Hallo Anna und Ben on a beige background"><br><sub>Welcome screen on all other days</sub></td>
</tr>
<tr>
<td align="center" width="50%"><img src="docs/images/memories.png" alt="Slideshow with holiday greeting, clock, weather and Heute vor 15 Jahren, Königssee"><br><sub>Memories, capture place and greeting</sub></td>
<td align="center" width="50%"><img src="docs/images/forecast.png" alt="Forecast until midnight with sky, chance of rain and temperature"><br><sub>Forecast until midnight</sub></td>
</tr>
<tr>
<td align="center" width="50%"><img src="docs/images/albums.png" alt="Album overview with four albums"><br><sub>Albums</sub></td>
<td align="center" width="50%"><img src="docs/images/send.png" alt="QR code with three steps for sending photos"><br><sub>Send photos from a phone</sub></td>
</tr>
<tr>
<td align="center" width="50%"><img src="docs/images/settings.png" alt="Settings page with Wi-Fi, weather, display time and night mode"><br><sub>Settings</sub></td>
<td align="center" width="50%"><img src="docs/images/night.png" alt="Dimmed analog clock on black"><br><sub>Night mode</sub></td>
</tr>
<tr>
<td align="center" width="50%"><img src="docs/images/fullscreen.png" alt="Full screen photo with Königssee and 24. Dezember 2011 at the bottom left"><br><sub>Panel hidden, place and date stay on the photo</sub></td>
</tr>
</table>

<sub>All photos are drawn sample images, names and network are made up.</sub>

## Install

1. Enable USB debugging on the frame and connect it to your PC via USB.
2. Install the APK from the [latest release](https://github.com/nicoflbr/DingOS/releases/latest):
   ```sh
   adb install -r -g dingos-1.16.apk
   ```
3. Open DingOS and choose Wi-Fi ("WLAN") and the place for the weather ("Ort für das Wetter") in the settings.

For the frame to start straight into this app after power-on, the manufacturer app has to be disabled. [Setup and way back](docs/SETUP.md) explains how to do that and how to undo it.

> [!NOTE]
> Developed and tested on a single device: CF106F, Android 6.0.1, 1280 x 800. The interface is designed for this resolution.

## Updates

The settings have a row "Updates" at the bottom:

- **Nach Updates suchen** looks for a new version right away and offers to install it.
- **The switch** turns on automatic updates. The frame then looks twice a day and loads a new version in the background. The next time somebody uses the slideshow during the day, Android asks whether to install it. This happens at most once a day and three times per version, after that the settings still show the new version.

The app cannot install anything without this confirmation, and it does not use the root access of the frame for it. Every download is checked against the SHA-256 published by GitHub, the package name and the signing key of the installed app. If Android blocks the first installation, allow unknown sources once, see [Setup](docs/SETUP.md#updates-on-the-frame).

## Usage

| Gesture | Effect |
|---|---|
| Tap the photo | Show or hide the panel |
| Tap the weather | Forecast until midnight |
| Tap the rest of the panel, or long press | Control bar |
| Swipe | Next or previous photo |

Photos live in the `DingOS` folder in internal storage. Every subfolder is an album. Loose photos appear under "Alle Fotos" (all photos). JPG, PNG and WEBP are supported, Android 6 cannot read HEIC.

The settings page greets you with "Hallo,". Long press the greeting to set your own. There is no visible button, so it feels like part of the frame. Names after "Hallo" are also used for the other greetings, "Hallo Anna," becomes "Guten Morgen, Anna".

## Privacy

There is no server of our own and no analytics. Photos never leave the frame. Only this is transmitted:

| Service | What | When |
|---|---|---|
| Selected weather source | Coordinates of the configured place | While weather is enabled |
| Open-Meteo | Search term | When searching for a place |
| Open-Meteo | Coordinates of the configured place | For the forecast, if the source lacks data |
| OpenStreetMap (Nominatim) | Capture location, rounded to about 1 km | Once per area |
| GitHub | Only the app name "DingOS" | When searching for or loading an update, twice a day if automatic updates are on (off by default) |

Receiving from a phone only works while the page with the QR code is open, and every address contains a new random key. The transfer over Wi-Fi is unencrypted (HTTP), so use it only on your own home network.

## Build it yourself

You need JDK 17 and the Android SDK (platform 35). Set the SDK path in `ANDROID_HOME` or `local.properties`.

```sh
./gradlew assembleRelease
```

The APK ends up in `app/build/outputs/apk/release/`. `./gradlew testReleaseUnitTest` runs the tests.

For the frame to find a release, the tag has to be `v<version>` and the file `dingos-<version>.apk`, with a higher `versionCode`. Forks: please put your own repository in `Update.kt`.

> [!IMPORTANT]
> The APK is signed with your local key `~/.android/debug.keystore`. Android only accepts updates signed with the same key, so your own build can only be installed after uninstalling the release version, and vice versa.

### Changing the language

The texts are not in resource files but directly in the source: `MainActivity.kt`, `Photos.kt`, `UploadServer.kt`, `Weather.kt`, `Update.kt` and the phone upload page `app/src/main/assets/send.html`. Place names are requested in German via `language=de` and `accept-language=de` in `Weather.kt`.

<details>
<summary><b>Source code layout</b></summary>

| File | Purpose |
|---|---|
| `MainActivity.kt` | Interface, slideshow, albums, settings |
| `Snow.kt` | Falling snow for the Christmas welcome screen |
| `PhotoView.kt` | Draws the photo and the blurred background |
| `Photos.kt` | Find, load, rotate, move and delete photos |
| `Exif.kt` | Read camera data, write orientation losslessly |
| `Weather.kt` | Weather sources, forecast, place names |
| `UploadServer.kt` | Receives photos from the phone |
| `Update.kt` | Finds, checks and installs new versions |

`targetSdk` deliberately stays at 23 and ZXing at 3.3.3 so that everything runs on Android 6.

</details>

## License and thanks

The source code is available under the [MIT License](LICENSE). Fonts, library and data services have their own terms, see [Third-party notices](THIRD-PARTY-NOTICES.md).

Thanks to [TomaT3/bilderrahmen](https://github.com/TomaT3/bilderrahmen) for the groundwork on the CF106F.

This is a private hobby project and not affiliated with the manufacturer of the frame.
