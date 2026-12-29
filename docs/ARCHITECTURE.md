# Code map

Single module `app`, package `com.morteza.vivlume`, plain Android Views (no Compose). UI strings are written in Persian in code and translated at runtime by `L10n` from `res/values/strings.xml` (Persian) and `res/values-en/strings.xml` (English).

| File | Responsibility |
|---|---|
| `MainActivity.kt`, `HomeAdapter.kt`, `Thumbs.kt` | Home: local library, streaming tab, continue watching, thumbnails |
| `PlayerActivity.kt`, `PlayerSheets.kt` | Video player, gestures, menus, picture sheet, orientation |
| `VideoOrientation.kt` | Portrait/landscape decision from video size, rotation and pixel ratio |
| `Effects.kt`, `Lut.kt`, `LutPresets.kt` | Media3 effect chain: color matrix, LUTs, CAS sharpening, motion smoothing |
| `Stream.kt`, `Download.kt` | URL streaming (MP4/HLS/DASH), headers, multi-connection downloads |
| `Music.kt`, `MusicActivity.kt`, `MusicService.kt`, `InsporaMusic.kt` | Experimental music player and background playback |
| `Vault.kt`, `VaultActivity.kt` | PIN-protected AES-GCM encrypted vault |
| `Ai.kt`, `AiInfo.kt`, `AiChatActivity.kt` | AI assistant with the user's own key; movie/artist info |
| `SettingsActivity.kt`, `SetupActivity.kt`, `Prefs.kt` | Settings screens, first-run setup, stored preferences |
| `Theme.kt`, `Motion.kt` | Palettes, WinUI/Pixel/Liquid Glass styles, animation switch |
| `L10n.kt` | Persian/English UI text, layout direction |
| `AppLog.kt` | In-app log, export/share, optional online upload |
| `FileOps.kt`, `Delay.kt`, `Tv.kt` | File operations, subtitle/audio delay, Android TV mode |

Unit tests: `app/src/test/java/com/morteza/vivlume/PlayerTest.kt`.

## Adding a UI string
Write the Persian text in code, wrap it with `L10n.t(...)` where shown, and add it to both `strings.xml` files with the name `str_` + first 12 hex chars of the MD5 of the Persian text. Composite labels like `"Title: value"` are translated by matching the title.
