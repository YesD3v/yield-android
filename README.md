<p align="center"><img src="docs/banner.png" alt="Yield" width="720"></p>

<p align="center">
  <a href="https://github.com/YesD3v/yield-android/releases/latest/download/Yield.apk"><b>Download the APK</b></a> ·
  <a href="https://github.com/YesD3v/Yield">Yield for Windows and Linux</a> ·
  <a href="https://yesdev.net/yield/">Website</a> ·
  <a href="https://discord.gg/P2DFbPX3Qh">Discord</a>
</p>

Yield for Android: a native music player, all in Kotlin.

All of YouTube Music, and your playlists from Spotify, Apple Music, YouTube Music, Amazon Music, SoundCloud and Deezer. No
account, no ads, unlimited skips. It looks and works like [Yield on the desktop](https://github.com/YesD3v/Yield), in both of
its looks, Halftone and Liquid glass, laid out for a phone.

**Device Sync:** attach your phone and your PC once, and your likes, playlists and history stay the same on both, and your look too if you want. The phone can
control what plays on the PC, and the PC can control the phone. It goes straight from device to device in your own Wi-Fi, encrypted, without a server and
without an account.

The interface is drawn with Jetpack Compose, songs are played with Media3, and what's done to the sound (speed, pitch,
equalizer, reverb, 8D, the same loudness for every song) is Yield's own. No web view.

## Getting it

Android 8.0 or newer (the frosted glass and the blurred lyrics need Android 12): download `Yield.apk` and open it. Android asks
once whether it may install apps from there. New versions come in through the app: Settings, About.

## Building it

With the Android SDK (platform 37.2) and a JDK from version 21 on:

```
./gradlew :app:assembleRelease
```

- `:app:assembleDev` is as quick as the release but isn't shrunk, for trying things out. It can be sent straight to a page or a
  setting from a computer, see `Trying.kt`.
- `:app:testDebugUnitTest` runs the tests.
- `keystore.properties` (not in this repository: `storeFile`, `storePassword`, `keyAlias`, `keyPassword`) says which key it's signed
  with. Without it, that's the debug key of the computer it's built on.
- `yield.build=D:/somewhere` in `local.properties` keeps what's built out of this folder.

## Releasing

Yield updates itself from this repository's releases. Each needs

- a tag with its version: `v2026.12.24`, or `v2026.12.24.2` for a second one that day,
- the app as `Yield.apk`, built with the same version (`version` in `app/build.gradle.kts`, or
  `YIELD_VERSION=2026.12.24.2 ./gradlew :app:assembleRelease`) and **signed with the same key as the one before**: Android refuses
  any other,
- its news under a heading that starts with "New in".

Yield compares what it downloads with GitHub's checksum and with its own key before Android gets to see it. Drafts and
pre-releases are left out.

## License

Copyright © 2026 YesD3v. All rights reserved. What's allowed is in the [Yield License 3.0](LICENSE). Yield is
source-available, not Open Source:

- **Look, learn, fork and edit** it freely, in private. Forks to send improvements here are welcome.
- **Don't publish** Yield, a rebranded version, a competing product made from it, or its code in another app.
- **No money**: no paid or ad-supported apps.
- Breaking the rules ends your rights at once, and all copies must be destroyed.

More in [NOTICE.md](NOTICE.md). What it's built with is credited in [THIRD-PARTY-NOTICES.txt](THIRD-PARTY-NOTICES.txt).
