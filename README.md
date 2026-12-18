# MediaX — Universal Media Downloader

MediaX is a Material 3 Jetpack Compose Android application designed with a modular Clean Architecture + MVVM foundation, Room SQLite persistence, an isolated private userspace runtime (`filesDir/MediaX/`), an HTML/WebView webpage media scanner, per-video resolution selection, and a multi-engine download queue.

## Architecture Overview

- **Core Runtime & Security (`com.example.core.*`)**
  - `EmbeddedRuntimeManager`: Creates and verifies the isolated `MediaX/` directory tree (`runtime/{bin,usr,lib,python,packages,environment}`, `engines/*`, `downloads/`, `temp/`, `cache/`, `logs/`, `database/`, `config/`), detects device CPU ABIs (`arm64-v8a`, `armeabi-v7a`, `x86_64`), monitors storage/RAM, and provides health checks, repair, and config backup.
  - `SandboxedTerminalExecutor`: Executes built-in runtime diagnostics and installed sandbox executables using argument arrays (`ProcessBuilder`), isolated environment variables, timeouts, and path confinement inside `MediaX/`.
  - `UrlSecurityValidator` & `NetworkClientFactory`: Enforces SSRF protection (blocking loopback, link-local, private, and CGNAT IP literals and DNS resolutions), validates redirects, sanitizes filenames against path traversal, and redacts sensitive headers from logs.
  - `MediaStoreExporter`: Exports completed downloads to Android MediaStore (`Movies/MediaX`, `Music/MediaX`, `Pictures/MediaX`, `Downloads/MediaX`) or a user-selected Storage Access Framework (SAF) folder without broad storage permissions.

- **Data Persistence (`com.example.data.local.*`)**
  - Room + SQLite (`MediaXDatabase`) storing `DownloadTaskEntity`, `MediaItemEntity`, `MediaFormatEntity`, `DownloadEngineEntity`, `EngineVersionEntity`, `WebpageScanEntity`, `ScanResultEntity`, `RuntimeConfigurationEntity`, `DownloadHistoryEntity`, and `AppSettingsEntity`.
  - DataStore (`MediaXPreferences`) storing UI mode (`Simple` / `Advanced`), theme preference (`Dark` / `Light` / `System`), and runtime initialization status.

- **Media Engines & Webpage Scanner (`com.example.domain.*`)**
  - `NativeHttpDownloadEngine`: Real OkHttp-based multi-connection / Range-resumable downloader with `.part` crash recovery and speed/ETA telemetry.
  - `NativeHlsDashEngine`: Real HLS (`.m3u8`) and DASH (`.mpd`) parser + segment downloader with Android `MediaExtractor` + `MediaMuxer` audio/video track merging.
  - `CliEngineAdapter`: Independent adapters for `yt-dlp`, `gallery-dl`, `streamlink`, `lux`, `you-get`, `aria2`, `wget`, `curl`, `ffmpeg`, and `ffprobe`. Each adapter strictly inspects executable presence in `MediaX/runtime/bin` or `MediaX/engines/*` and never reports uninstalled binaries as ready.
  - `WebpageMediaScanner`: Combines Jsoup HTML parsing (`<video>`, `<audio>`, `<source>`, Open Graph, JSON-LD, regex media links, gallery `<img>`), headless WebView JS/DOM + request interception, and manifest probing to list all discoverable media items independently.
  - `ResolutionSelectorLogic`: Enforces exact per-video resolution matching—never silently substituting a lower resolution when a requested quality is unavailable.

- **Background Execution (`com.example.service.*`)**
  - `MediaDownloadService`: Compliant `dataSync` Foreground Service displaying live download/merge notification progress.
  - `MediaRecoveryWorker`: Periodic WorkManager job checking runtime health and syncing engine status.

## Building the APK

```bash
./gradlew :app:assembleDebug
```

## Running Automated Tests

```bash
./gradlew :app:testDebugUnitTest
```

## Technical Notes & Policy Compliance

- **No Dynamic Code Loading (DCL)**: To comply with Android & Google Play integrity rules, MediaX does not download or execute unbundled `.dex`, `.jar`, `.apk`, or `.so` binaries from remote servers at runtime. Native HTTP, HLS/DASH, and `MediaMuxer` pipelines work out of the box, while optional CLI adapters remain honestly marked `Not Installed` unless compatible binaries are packaged in the build.
- **DRM & Access Respect**: Encrypted/DRM streams (`#EXT-X-KEY` or DASH `<ContentProtection>`) are detected and blocked with a clear user explanation rather than bypassed.
