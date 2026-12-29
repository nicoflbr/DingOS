# Setup and way back

Out of the box, the CF106F starts into the manufacturer's app. This guide makes DingOS the home screen. Nothing is deleted and the system partition stays unchanged.

> [!WARNING]
> Install the new app first, then disable the manufacturer app. Without a home screen the frame hangs while booting. Everything is at your own risk.

## 1. Back up your photos

```sh
adb pull /sdcard/ backup/
```

## 2. Install and check the app

```sh
adb install -r -g dingos-1.16.apk
adb shell am start -n de.nico.dingos/.MainActivity
```

## 3. Disable the manufacturer app

Without root, Android refuses to disable it. The CF106F ships with `su`.

```sh
adb shell "su -c 'pm disable com.cloudhearing.byjoywe.neutral.frame.android'"
adb shell "sleep 15; sync"
adb reboot
```

Android saves the change with a delay, a restart right away can lose it. After the restart DingOS appears directly. The manufacturer's phone app can no longer send photos after that.

## Way back

```sh
adb shell "su -c 'pm enable com.cloudhearing.byjoywe.neutral.frame.android'"
adb shell "sleep 15; sync"
adb reboot
```

Android then asks which app should be the home screen. Your photos are kept in any case.

## Updates on the frame

New versions can be installed without a PC, in the settings under "Updates". Your photos and settings are kept.

Android 6 only allows this if unknown sources are permitted. If it blocks the installation, open the settings from that message, allow unknown sources, go back to DingOS and tap "Installieren" in the row "Updates" again. This is needed only once.

DingOS restarts after the update. Installing with `adb install -r` keeps working as before.

## Updating from 1.11 or older

Version 1.12 has a new package name (`de.nico.dingos`), so it installs as a separate app next to the old one. Settings, favorites and the rotation of PNG and WEBP files are not carried over and have to be set again. Photos are kept, because they are in internal storage.

1. Install the current version and start it. Grant storage access when asked.
2. Check that your photos are there.
3. Only then remove the old app: `adb uninstall de.nico.bilderrahmen`. If the manufacturer app is disabled, the new version is now the only home screen and starts on its own.

## Troubleshooting

| Problem | Solution |
|---|---|
| The frame hangs while starting | `adb shell am start -n de.nico.dingos/.MainActivity` |
| No clock after power-on | The frame does not remember the time. The clock appears once it is set over Wi-Fi |
| "GitHub ist nicht erreichbar" | Check the Wi-Fi connection, then try again later |
| An update is rejected | The APK was signed with a different key, see [README](../README.md#build-it-yourself) |

## Security

The frame is rooted out of the box and runs an old Android version. It belongs in a trusted home network only and should not be reachable from the internet.
