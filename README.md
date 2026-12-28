# Vibe Player 🎬

**English** | [فارسی](README.fa.md)

An Android video and music player built with Kotlin and Media3/ExoPlayer, with full FFmpeg codecs, a **Windows 11 WinUI 3 / Fluent**-style interface (plus Pixel UI and Liquid Glass styles), and a bilingual UI: **Persian (RTL)** and **English (LTR)**.

> Status: pre-release (0.0.x). See [CHANGELOG.md](CHANGELOG.md) (in Persian) for per-version changes.

## Features

**Video player**
- YouTube-style controls with an Acrylic glass bar, lock, A-B repeat, sleep timer, and resume from where you left off
- Gestures: left-side swipe for brightness, right-side for volume, horizontal swipe to seek with preview, double-tap to skip
- Speed 0.25x to 3x; aspect modes Fit, Fill, Crop & zoom, Stretch, 16:9, 4:3, Original
- Opens portrait or landscape based on the video's real dimensions (rotation metadata and pixel aspect ratio included)
- Embedded and external subtitles (`.srt`, `.vtt`, `.ass`) with delay, color, size and position; audio track selection and audio delay
- Hardware or FFmpeg software decoding, switchable from the player menu
- Android TV / Mi Box mode with D-pad navigation

**Built-in codecs (FFmpeg via NextLib)**
- Audio: AC3 / E-AC3 (Dolby), DTS, TrueHD, FLAC, Opus, Vorbis and more
- Video: FFmpeg software decoding as a fallback when the device has no hardware decoder
- Native libraries for arm64-v8a, armeabi-v7a, x86 and x86_64

**Picture**
- Live brightness, contrast and saturation with Apply / revert
- 36 LUT presets (20 original, 16 CC0 presets from [Clipabay](https://clipabay.com/free-luts)) and custom `.cube` import with intensity
- AMD FidelityFX CAS sharpening and an optional motion-smoothing effect

**Streaming**
- Direct MP4/WebM, HLS (`.m3u8`) and DASH (`.mpd`) URLs with history
- Buffer size, custom User-Agent and headers; multi-connection downloads

**Library and more**
- Local video library: all videos or by folder, grid or list, search and sort, continue-watching row
- Experimental music player: albums, artists, playlists, favorites, queue, equalizer, synced `.lrc` lyrics, background playback, Dynamic Island-style mini player
- Encrypted vault (AES, PIN-protected) for private videos
- AI assistant with your own key (Gemini, OpenAI, OpenRouter, Meta or a custom endpoint); key stored encrypted on the device
- 7 color palettes, light/dark/system mode, first-run setup, in-app log viewer with share

## Install

Grab an APK and install it on Android 8.0 (API 26) or newer. Builds are debug-signed for now, so Android may ask you to allow installs from unknown sources.

## Build from source

Requirements: JDK 17+ and the Android SDK (platform 35).

```bash
git clone https://github.com/MajorMorteza/Vibe-Player.git
cd Vibe-Player
echo "sdk.dir=/path/to/android/sdk" > local.properties
./gradlew :app:assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest  # unit tests
```

- The version is automatic: every assemble/bundle/install bumps `BUILD_NUMBER` in `version.properties` (0.0.N).
- Online log upload is optional and its relay key is not in the repo. Set `vibe.log.key=...` in `local.properties` or the `VIBE_LOG_KEY` environment variable to enable it; sharing the log as a file still works without it.
- If the project's fixed signing keystore isn't present, the standard Android debug key is used.

More: [docs/BUILDING.md](docs/BUILDING.md) • Code map: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)

## Documentation

Guides are in Persian:
- [Player gestures](docs/gestures.md)
- [Using LUTs](docs/lut.md)
- [URL streaming](docs/streaming.md)
- [UI styles and themes](docs/THEMES.md)
- [Regression checklist](docs/REGRESSION.md)

## Tech

Kotlin • Android Views • Media3 ExoPlayer 1.7.1 (HLS, DASH, Session, Effect) • NextLib Media3 Extensions (FFmpeg) • Vazirmatn font • minSdk 26, targetSdk 35

## License

MIT, see [LICENSE](LICENSE). The Vazirmatn font is under the SIL Open Font License. NextLib/FFmpeg is distributed under GPLv3. Clipabay LUT presets are CC0.
