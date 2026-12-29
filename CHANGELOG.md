# Changelog

Based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/). Versions 1.0 to 1.10 predate this public repository, there are no commits or downloads for them.

## [1.17] - 2026-12-29

- Automatic updates, off by default. When switched on in the settings, the frame looks for a new version on GitHub twice a day, loads and checks it in the background, and Android asks for confirmation the next time somebody uses the slideshow during the day. At most once a day and three times per version.
- "Nach Updates suchen" in the settings looks for a new version right away. A found version is shown there.
- Downloads come only from GitHub over HTTPS and must match GitHub's SHA-256, the package name and the signing key of the installed app
- First unit tests, for the update checks

## [1.16] - 2026-12-23

- With the panel hidden, capture place and date stay on the photo as a small line at the bottom left. Can be turned off in the settings.
- The question on the settings page now fits one person as well as several

## [1.15] - 2026-12-23

- From December 24 to 26 the welcome screen is a winter evening with falling snow and "Schöne Weihnachten" with the names from the greeting. Right after power-on the date is not known yet, then the last known day counts (December 20 to 26). So it also works without Wi-Fi.
- Greetings in the panel are now a small, muted line

## [1.14] - 2026-12-23

- Welcome screen with the greeting after power-on, it covers the time until photo and clock are ready
- "Guten Morgen" in the panel for three hours after night mode ends, holiday greetings on December 24 to 26, December 31 and January 1. Names come from the greeting.
- Shuffled order prefers photos from this day in earlier years, marked "Heute vor ... Jahren", then photos from the same month

## [1.13] - 2026-12-23

- The greeting can be changed on the frame: long press it on the settings page. The build option `-Pgreeting` is gone.
- After power-on, clock and date stay hidden until the time is set, instead of showing January 1, 01:00. Night mode also waits for a valid time.
- Weather loads as soon as the time is set, and capture dates are no longer dropped before that

## [1.12] - 2026-12-22

- The photo folder is now called `DingOS`. An existing `Bilderrahmen` folder is renamed automatically on the first start, photos and albums are kept.
- New package name `de.nico.dingos`. The app installs as a new app next to 1.11, so settings, favorites and the rotation of PNG and WEBP files have to be set again. Photos are kept because they are in internal storage.

## [1.11] - 2026-12-22

- First public release
- Neutral greeting in the settings, your own can be set at build time
- Requests to weather and map services identify the app with version and project address
- Documentation and code comments in English, the app itself stays in German

## 1.10 - 2026-12-22

- Photo order adjustable: shuffled (as before) or in order
- The app is now called DingOS on the frame as well. Package name and photo folder `Bilderrahmen` stay the same so that settings and photos are kept.

## 1.9 - 2026-12-22

- Forecast until midnight when tapping the weather, with chance of rain

## 1.8 - 2026-12-22

- Greeting in the settings
- Night mode with adjustable times, optionally completely dark

## 1.7 - 2026-12-22

- App can be selected as home screen

## 1.6 - 2026-12-22

- Photo grid keeps its position while selecting and managing

## 1.5 - 2026-12-22

- Rotate photos, "no album" as a move target

## 1.4 - 2026-12-22

- Reworked animations

## 1.3 - 2026-12-22

- New design and photo management

## 1.2 - 2026-12-22

- Capture location from the camera data

## 1.1 - 2026-12-22

- Selectable weather source

## 1.0 - 2026-12-22

- First version

[1.11]: https://github.com/nicoflbr/DingOS/releases/tag/v1.11
[1.17]: https://github.com/nicoflbr/DingOS/releases/tag/v1.17
[1.16]: https://github.com/nicoflbr/DingOS/releases/tag/v1.16
[1.15]: https://github.com/nicoflbr/DingOS/releases/tag/v1.15
[1.14]: https://github.com/nicoflbr/DingOS/releases/tag/v1.14
[1.13]: https://github.com/nicoflbr/DingOS/releases/tag/v1.13
[1.12]: https://github.com/nicoflbr/DingOS/releases/tag/v1.12
