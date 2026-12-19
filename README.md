<p align="center">
	<img src=".github/readme/demo.avif" alt="sview demo" width="600" />
</p>

<div class="header" align="center">

# sview
Built for jailbroken Amazon Echo Shows to display Spotify now-playing info

</div>

> [!IMPORTANT]
> Requires Spotify to be installed and logged in on the device

## What it does
- Shows currently playing track/artist/artwork from Spotify
- Fetches lyrics from [LRCLIB](https://lrclib.net/) API and displays them

## What it doesn’t do
- No audio playback, casting, or transport outside what Spotify already provides

## PC companion (optional)
Tired of high latency and buggy a Spotify connection on the Echo? Plug in a micro-USB cable from the Echo to your PC and run the lightweight companion app.

1. Download `sview-companion.exe` from the [latest release](https://github.com/okdargy/sview/releases/latest)
> [!IMPORTANT]
> You need to have `adb` installed and in your PATH for the companion to work. You can get it from [Android Studio](https://developer.android.com/studio) or [platform-tools](https://developer.android.com/studio/releases/platform-tools).
2. Plug the Echo into the PC and accept USB debugging (check **Always allow from this computer**)
3. Launch the companion and your Echo should automatically connect

## Building
```bash
./gradlew :app:assembleRelease
```
The GitHub Action in `.github/workflows/android-apk.yml` also produces a signed release APK when provided with signing secrets

## Requirements
- Android 11+ (minSdk 30) on a jailbroken Amazon Echo Show
> Find out how to jailbreak your Echo Show on [XDA Forums](https://xdaforums.com/f/amazon-echo.6148/)
- Spotify app installed and logged in
