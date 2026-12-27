# Monkeyballz TV — Android Mobile + Android TV

Native, **movies and series only** Xtream Codes VOD client. Based on the attached CINEO source, preserving its modules and Compose screens while rebranding and fixing catalog merging and playback state. There are **no live channels, sports, XMLTV/EPG imports, or live-stream Xtream API calls**.

## Android toolchain

- Kotlin **2.0.21** / Compose compiler plugin **2.0.21**
- Android Gradle plugin **8.7.3** / Gradle **8.11.1**
- Android SDK **35** / min SDK **24** / target SDK **35**
- JDK **17+** (Java and Kotlin bytecode target 17)
- Gradle version catalog: `gradle/libs.versions.toml`

### Build

1. Install Android Studio or Android command-line tools and **Android SDK Platform 35**. Configure `ANDROID_HOME` or `local.properties` (`sdk.dir=...`).
2. Install JDK 17 or 21, ensure `JAVA_HOME` is set.
3. Open this folder as an Android Studio project, or from a terminal run:

```sh
./gradlew :core:model:testDebugUnitTest
./gradlew :app-mobile:assembleDebug :app-tv:assembleDebug
```

On Windows, run the same tasks with `gradlew.bat` instead. Output APKs (once compilation succeeds) are at:

- `app-mobile/build/outputs/apk/debug/app-mobile-debug.apk`
- `app-tv/build/outputs/apk/debug/app-tv-debug.apk`

**Bootstrap note:** The ZIP originally omitted `gradle-wrapper.jar`. It now contains a tiny, auditable Java 17 Gradle distribution bootstrapper (`gradle/wrapper/src/`) and launch scripts. It downloads Gradle 8.11.1 into the local Gradle cache on first use. It is **not the official Gradle wrapper JAR**; a workstation with Gradle installed can regenerate the official wrapper using `gradle wrapper --gradle-version 8.11.1`.

**Build verification:** The source was statically checked, its manifests and Gradle catalog validated, the Java bootstrap compiled, and the TitleCleaner smoke tested locally. The two `assembleDebug` tasks **could not run through compilation in this environment**, because the environment has no Android SDK and DNS for `services.gradle.org` is disabled. This project includes `.github/workflows/android-build.yml` to run both APK builds and core model unit tests automatically in an Android-capable GitHub Actions runner. Passing those builds is required before calling the APKs verified.

## Module map

| Module | Responsibility |
|---|---|
| `:core:model` | Kotlinx-Serializable titles, episodes, accounts, sync bundle, settings, progress, playback requests and TitleCleaner |
| `:core:xtream` | Xtream auth; movie + series categories, VOD streams, details and episode URLs exclusively |
| `:core:metadata` | Keyless TVMaze (series), keyless iTunes (movies), optional keyed TMDB and OMDb enrichers |
| `:core:data` | SQLiteOpenHelper VOD catalog, categories, episodes, watchlist, progress, enrichment cache; DataStore settings; demo catalog; JSON import/export; Trakt device auth and watchlist/scrobble sync |
| `:core:player` | Media3 ExoPlayer HLS/DASH/MP4 with OkHttp, resume, progress, subtitle controls, source fallback and next episodes |
| `:app-mobile` | Material 3: hero, continue watching, poster rows/grids, movie + series browse, detail/episodes, search, My List, settings, JSON sync |
| `:app-tv` | Landscape TV app, Leanback launcher, D-pad focusable rail/cards/buttons, hero, lists, browse, search, detail/episodes, metadata, accounts and Trakt device-code UI |

## Getting started

The first launch seeds a demonstration catalog using fictional entries and **public sample MP4 streams** (Big Buck Bunny, Elephants Dream, Sintel). The demo artwork and titles are illustrative, and a sample may play independently of the listed fictional synopsis. Open **Settings → Xtream Codes** to add one or more accounts. Use only providers/content you are authorized to access.

Only these Xtream API actions are used: auth through `player_api.php`, `get_vod_categories`, `get_vod_streams`, `get_vod_info`, `get_series_categories`, `get_series`, and `get_series_info`. Stream URLs are built for `/movie/...` and `/series/...`; no live TV/EPG requests.

The app normalizes titles, preserves the original names for searching, combines same-kind titles from multiple accounts using `kind:slug:year` keys, exposes source choices, caches metadata and watch progress locally, and presents four themes: **Dark Cinema** (default), **AMOLED Black**, **Midnight Slate**, **Light Editorial**. Compose observes repository `StateFlow` and DataStore to update the UI after changes.

### Trakt and backup caveats

Trakt connection uses a **Trakt app Client ID** (legacy configurations may also provide a Client Secret). Enter these in Settings, request a device code, authorize the displayed code at Trakt, then press **I've Authorized**. OAuth device-code and token requests use `auth.trakt.tv`, following Trakt’s late-2026 API host change; watchlist and scrobble requests use `api.trakt.tv`. The watchlist uses best-effort title/year matching and bounded uploads (25 titles per manual sync); exact identity matching for ambiguous titles requires provider IDs such as TMDB/IMDb. Playback start/pause/stop events are sent on best effort; reliable syncing needs a network connection and a valid Trakt account/application configuration.

The **JSON Sync Bundle contains Xtream usernames and passwords in plaintext** for cross-device import. Treat exports as confidential, do not upload them publicly or commit to source control. Local SQLite/DataStore are also unencrypted in this starter. The app is intended for personal trusted-device use and is not a hardened credential vault.

## Privacy and security

Xtream often uses `http://`; cleartext traffic is deliberately enabled in Android manifests to support these panels. Such panels expose credentials and media URLs to anyone able to inspect the network traffic. Prefer HTTPS-capable IPTV servers where possible. All metadata API keys and Trakt credentials are user-entered at runtime. No keys or provider credentials are bundled into the repository.

## Troubleshooting

If Android Studio complains about missing `sdk.dir`, use **SDK Manager → Android SDK Platform 35** or set `ANDROID_HOME`. If the Gradle bootstrap cannot download its distribution, confirm DNS/network access to `services.gradle.org` and that JDK 17+ is installed. For source-level build diagnostics, run the full assemble command with `--stacktrace`; the CI workflow uses the same command.

Source import is enabled through GitHub Actions.
