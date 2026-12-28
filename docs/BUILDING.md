# Building Vibe Player

## Requirements
- JDK 17 or newer (the code targets Java 17 bytecode)
- Android SDK with platform 35 and build-tools 35.0.0
- Gradle wrapper is included; no global Gradle needed

## Steps
```bash
echo "sdk.dir=/path/to/android/sdk" > local.properties
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```
The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Versioning
Pre-release versions are `0.0.N`. `version.properties` holds `BUILD_NUMBER`; any `assemble*`, `bundle*` or `install*` task increments it. `versionCode = 58 + N` so builds install over the older 1.x line (versionCode 58).

## Optional local settings (`local.properties`, never committed)
| Key | Purpose |
|---|---|
| `sdk.dir` | Android SDK path |
| `vibe.log.key` | Key for the optional online log relay (`x-vibe-key` header). Empty = upload disabled. Also read from the `VIBE_LOG_KEY` environment variable. |

## Signing
Debug builds use a fixed project keystore when one exists at the paths listed in `app/build.gradle.kts`; otherwise Gradle's default debug key is used. APKs signed with different keys can't update each other, so uninstall once when switching.

## ARM64 hosts
Google's `aapt2` is x86-only. On an aarch64 machine pass a native build:
```bash
./gradlew assembleDebug -Pandroid.aapt2FromMavenOverride=/path/to/arm64/aapt2
```
