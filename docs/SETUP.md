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
adb install -r -g dingos-1.11.apk
adb shell am start -n de.nico.bilderrahmen/.MainActivity
```

## 3. Disable the manufacturer app

Without root, Android refuses to disable it. The CF106F ships with `su`.

```sh
adb shell "su -c 'pm disable com.cloudhearing.byjoywe.neutral.frame.android'"
adb reboot
```

After the restart DingOS appears directly. The manufacturer's phone app can no longer send photos after that.

## Way back

```sh
adb shell "su -c 'pm enable com.cloudhearing.byjoywe.neutral.frame.android'"
adb reboot
```

Android then asks which app should be the home screen. Your photos are kept in any case.

## Troubleshooting

| Problem | Solution |
|---|---|
| The frame hangs while starting | `adb shell am start -n de.nico.bilderrahmen/.MainActivity` |
| The clock starts at 01:00 | The frame does not remember the time, it needs Wi-Fi after power-on |
| An update is rejected | The APK was signed with a different key, see [README](../README.md#build-it-yourself) |

## Security

The frame is rooted out of the box and runs an old Android version. It belongs in a trusted home network only and should not be reachable from the internet.
