<h1 align="center">
  <img src="docs/images/logo.svg" width="96" alt=""><br>
  DoReMeDoReDo
</h1>

<p align="center">
  A minimalist offline music player for Android 8.0+
</p>

<p align="center">
  <a href="https://github.com/odyyyy/DoReMeDoReDo/releases/latest"><img src="https://img.shields.io/badge/Download_APK-24292f?style=for-the-badge&amp;logo=android&amp;logoColor=3DDC84" alt="Download APK from the latest GitHub release"></a>
</p>

<p align="center">
  <a href="#install">Install</a> &nbsp;·&nbsp;
  <a href="#features">Features</a> &nbsp;·&nbsp;
  <a href="#first-listen">First listen</a> &nbsp;·&nbsp;
  <a href="#supported-files">Supported files</a> &nbsp;·&nbsp;
  <a href="#build-from-source">Build from source</a>
</p>

<p align="center">
  <a href="docs/images/tracks.png"><img src="docs/images/tracks.png" width="24%" alt="All tracks with search and sorting controls"></a>
  <a href="docs/images/albums.png"><img src="docs/images/albums.png" width="24%" alt="Album grid with cover art"></a>
  <a href="docs/images/album-tracks.png"><img src="docs/images/album-tracks.png" width="24%" alt="Low Water by Tide Atlas with Last Ferry highlighted"></a>
  <a href="docs/images/now-playing.png"><img src="docs/images/now-playing.png" width="24%" alt="Last Ferry playing from Low Water"></a>
</p>

<p align="center">
  <sub><em>These screenshots feature fictional albums with original cover art</em></sub>
</p>

## Install

1. Open the [latest GitHub release](https://github.com/odyyyy/DoReMeDoReDo/releases/latest) on your Android device
2. Under **Assets**, download the file ending in `.apk` and open it to install DoReMeDoReDo

To update, open the newer APK and choose **Update**.

## Features

- **Browse albums** — Pinch the grid to change its density or switch to a list. Open an album and choose a large cover or a compact header. The app remembers your choice
- **Read long titles** — Tap a shortened album or track title on the album screen to see it in full
- **Find a track** — Search by title, artist, or album. Sort the results or play a random track
- **Build a queue** — Start with an album or your filtered track list. Play a song next, append it to the queue, or drag it into place
- **Control playback** — Swipe the cover to change tracks, scrub through a song, or turn on shuffle and repeat
- **Keep listening** — Use the mini player while browsing. Playback continues in the background and with the screen off
- **Play single-file albums** — A matching CUE sheet lets you select individual tracks without splitting the audio file

## First listen

1. Open the app and choose a music folder in Android’s folder picker. Grant access to start the scan
2. Open **Albums** to play a record in order, or search **Tracks** to build a queue from the results
3. Tap the mini player to open **Now Playing**. Swipe up to return to the library

After adding, moving, or removing music, choose **Settings → Rescan**. If the folder becomes unavailable, select it again to restore access.

The library index and cached artwork stay on your device. No account or internet connection is required.

## Supported files

The scanner recognizes MP3, FLAC, WAV, M4A, AAC, OGG, and Opus files. For albums without embedded art, you can put a JPEG, PNG, BMP, or WebP cover in the album folder. Playback depends on the codec inside each file and the decoders available on Android.

## Build from source

Install Android SDK Platform 37 and open the project in Android Studio. Gradle uses JDK 25 for its daemon and targets Java 17. Let Gradle sync, then run the **app** configuration or use the Gradle wrapper.

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

On Windows, use `.\gradlew.bat` in place of `./gradlew`. The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

For signing and release builds, see the [release checklist](RELEASE_CHECKLIST.md).

## Under the hood

- **Kotlin, Jetpack Compose, and Material 3** power the interface
- **Media3** runs a single ExoPlayer in a media session service. The UI sends playback commands through a media controller
- **Storage Access Framework** provides folder access. **Room** stores the library index, **DataStore** saves preferences, and **Coil** loads artwork

## Reporting issues

[Open an issue](https://github.com/odyyyy/DoReMeDoReDo/issues) with your Android version, the app version shown in Settings, steps to reproduce the problem, and what you expected. For playback issues, include the file format and whether the album uses a CUE sheet.

## Privacy and licenses

Read the [privacy policy](PRIVACY.md) and [third-party notices](THIRD_PARTY_NOTICES.md).

DoReMeDoReDo is licensed under the [GNU General Public License, version 3 only](LICENSE) (`GPL-3.0-only`). Third-party dependencies retain their own licenses.
