# MediaX — Universal Media Downloader

MediaX is a Material 3 Jetpack Compose Android application built with Clean Architecture + MVVM, Room SQLite persistence, native Kotlin HTTP/HLS/DASH download pipelines, an HTML/WebView webpage media scanner, per-video resolution selection, and an **external Termux backend** powered by the official `com.termux.RUN_COMMAND` API.

## Architecture Overview

- **External Termux Execution (`com.example.core.termux.*`)**
  - `TermuxConnectionManager`: Detects `com.termux`, checks Termux version and `RunCommandService` availability, verifies `com.termux.permission.RUN_COMMAND`, inspects `allow-external-apps=true` in `~/.termux/termux.properties`, probes architecture (`uname -m`) and executables (`command -v` for `python`, `ffmpeg`, `ffprobe`, `yt-dlp`, `aria2c`, `gallery-dl`, `streamlink`, `lux`, `you-get`, `wget`, `curl`), and supports disconnect/reconnect.
  - `TermuxResultService`: Internal `PendingIntent` callback receiver capturing `exitCode`, `stdout`, `stderr`, and Termux service error codes.
  - `TermuxPackageManager`: Deploys MediaX's fixed scripts (`~/.mediax/scripts/mediax_pkg.sh` and `mediax_supervisor.sh`) only after explicit user authorization, installs/updates/repairs Termux packages (`python`, `ffmpeg`, `aria2`, `curl`, `wget`, `git`, `jq`, `openssl`, `nodejs`, `yt-dlp`, `gallery-dl`, `streamlink`, `you-get`, `lux`), skips healthy executables, and streams install logs.
  - `TermuxTaskController`: Launches, polls, pauses, resumes, and cancels background tasks inside Termux using structured argument arrays, plus JSON metadata inspection (`yt-dlp`) and merging/inspection (`ffmpeg` / `ffprobe`).
  - **Setup Wizard (`TermuxSetupWizardScreen`)**: Guides users step-by-step through Termux detection, `RUN_COMMAND` permission via Android App Info, enabling `allow-external-apps=true`, configuring `termux-setup-storage`, verifying connectivity, and authorizing package installation.

- **Local Workspace & Native Kotlin Engines (`com.example.core.*`, `com.example.domain.*`)**
  - `EmbeddedRuntimeManager`: Manages MediaX's lightweight local workspace (`MediaX/{downloads, temp, cache, logs, config}`) without installing CLI binaries into private app storage.
  - `NativeHttpDownloadEngine` & `NativeHlsDashEngine`: Always-ready built-in Kotlin OkHttp Range-resumable downloader, `.m3u8` / `.mpd` manifest parser, and `MediaExtractor` + `MediaMuxer` merger.
  - `WebpageMediaScanner`: Combines Jsoup HTML parsing, headless WebView DOM/request interception, and optional Termux `yt-dlp` inspection.
  - `ResolutionSelectorLogic`: Enforces exact per-video resolution matching—never silently substituting a lower resolution.
  - `SandboxedTerminalExecutor`: Read-only diagnostics console (`health`, `termux`, `engines`, `abi`, `df`, `curl -I <url>`, `help`, `clear`). Arbitrary shell execution is disabled.

## Testing & Verification

Run JVM unit and Robolectric tests:

```bash
./gradlew :app:testDebugUnitTest
```

Build the debug APK:

```bash
./gradlew :app:assembleDebug
```

> **Note on Device Testing**: Full end-to-end IPC with the external Termux app (`com.termux.RUN_COMMAND`), `allow-external-apps=true`, and ARM64 Termux binaries (`yt-dlp`, `ffmpeg`, `aria2c`) requires a physical Android device with Termux installed and cannot be executed on a headless Linux build host without Termux or an emulator.
