# Echo Music architecture

Search by `###` heading rather than reading the whole file. Requirements & invariants: [IMP.md](IMP.md).

### Windows release verification

The Windows production workflow restores hash-pinned sources and resolves runtime inputs on Windows. The source packager binds the VLC archive, module inventory, notices and source manifest to the release commit. See [VLC review](../licenses/desktop-runtime/VLC-REVIEW.md). Production update discovery scans stable release assets by MSI version independently of Android tags. Android code 21 checks only Latest. Keep both current installers and both corresponding source packages on Latest. Each client compares the asset version to its own installed version. Windows skips equal versions even when the GitHub tag changes. Advance both DESKTOP_VERSION and the MSI package version beyond installed production candidates.

## Module ownership & build topology

- **core:** Platform-independent domain models and contracts (`Track`, `ConnectedSessionV2`, etc.). No Android, provider, persistence, or UI dependencies.
- **data:** Room DB, MediaStore, preferences, offline policy, NewPipe/Spotify/Commons providers, and shared REST Firebase sync/connected-playback clients (`FirebaseRest`, `ConnectedPlaybackClient`, `ConnectedPlaybackV2Client`).
- **playback:** Android Media3 `EchoPlaybackService`, ExoPlayer, source resolver, durable queue/shuffle persistence, Android Auto, sleep timer, and native v2 connected bridge.
- **app:** Android Hilt wiring, Compose UI, `EchoViewModel`, `AccountManager` / `FirebaseAccountSync`, `AppUpdater`, `Standby`, and `DreamService`. Build variants: `release` (`dev.echo.music`), `stage` (`dev.echo.music.stage` simulator), `liveStage` (`dev.echo.music.livestage`, minified, `liveStageTest` keystore, updater disabled).
- **desktop:** Compose JVM Windows app, local persistence, DPAPI `DesktopGoogleAccount`, LibVLC engine, `DesktopConnectedPlayback`, MSI packaging, and `StageInstaller` (`EchoMusicStageLive`).
  - **Shared-source coupling:** `desktop/build.gradle.kts` compiles selected files directly from `../data/src/main/java` and `../app/src/main/java`. Changing visibility, imports, or Android dependencies in shared files can break `:desktop`; run both Android and `:desktop:test` checks.
  - Toolchains: Android compiles/targets API 36 (min 26, Java/Kotlin 17); Windows packaging uses pinned GPL Temurin JDK `21.0.12.1+1` and private 64-bit VLC `3.0.24`.

## Runtime paths

### Android playback & connected presence
- `EchoPlaybackService` publishes sanitized retry notices in session extras and prepares the failed item in place after invalidating its cached source. Recheck play intent, item, error, offline mode and connected ownership before retrying. Default network changes retire idle YouTube connections under the extractor lock on the next lookup.
- UI (`EchoApp` / `EchoViewModel`) → `MediaController` → `EchoPlaybackService` → `PlaybackSourceCache` / resolver (re-resolves stable IDs; rejects UI-supplied URLs).
- Google sign-in (`GoogleAccounts`) exchanges the verified identity token for a Firebase Auth session (`FirebaseAccountSync.connectSession` / `resolveFirebaseSession`) without uploading Firestore library data. `AccountSyncHost` and `EchoViewModel` controller connection trigger `CONNECTED_START`; `existingSession` silently refreshes or calls `authorizeIdentity()` if uncached (propagating `CancellationException`).
- `EchoPlaybackService` owns `ConnectedPlaybackClient` (v1) and `ConnectedPlaybackV2Client` (v2). Ordinary Activity backgrounding keeps participation alive; when `Keep Echo available` is off, task removal stops the service only after playback pauses/ends.

### Windows playback, media cache & process lock
- Packaged Echo warms the shared VLC factory on the audio dispatcher. Show Video reuses a fresh selection from the same YouTube ID when available. The original audio player owns time, controls and history in both modes. An independent embedded player uses `:no-audio` even on muxed streams and follows pause, seek and resume. Only video is corrected for drift over 400 ms, with 1.5 s to settle after each seek. For a retryable VLC open failure, including a failed cache hit, the desktop player requests fresh streams for that ID once. Recovery prefers progressive combined video, MP4 and resolutions up to 1080p. A fresh video player uses automatic container detection with audio disabled. A successful recovery bypasses cached selections for the current playback generation. Queue changes and offline mode cancel preparation. Returning to artwork releases the video player without reopening audio.
- Next prefers a complete file. If its transfer is still active, the player can reuse the validated, unexpired source before the queue update cancels prefetch. Streaming still requires network bytes.
- The desktop full player and screensaver show the initial artwork first. Preview latency below 500 ms requests a 3840 px music cover, below 1500 ms requests 1024 px, and slower previews stay in place. Video thumbnails use the recording ID and try maxres when latency allows.
- UI (`Main.kt`) → `DesktopPlayback` / `DesktopConnectedPlayback` → LibVLC + `DesktopSourceResolver`. Close-to-tray keeps playback and presence alive until tray Quit.
- Five-position temporary media cache (`+1`/`+2` prioritized; 100 MiB audio / 200 MiB video) tees loopback relays into bounded captures with ETag/representation validation and cancels speculative downloads during focused-video load/network playback. Cache tracker UI is Stage-only (`0.2.10+`).
- Single-instance lock hashes canonical normalized library path (`toRealPath` + case-folded on Windows); Stage uses a separate namespace.

### Player surfaces & target routing
- Both shells derive one presentation state (`desktopPlayerPresentation` on Windows; `PlayerDeckState` + `ConnectedPlayerControls` on Android) and dispatch semantic intents through shell-level dispatchers.
- Windows `DesktopFullPlayer` aligns to the bottom with `28 dp` radius, right-hand animated queue sidebar, inline volume slider (Local only), and overlapping dock deck (hidden when only 1 target exists).
- Android `PlayerDeckState` carousel renders the common `112 dp` (`~134 dp` at 1.5x) two-row card (`PlayerSeekBar` shared with full player). Base position is `Local` (or `Play together` when active); group members are excluded from independent entries; stale selected remotes stay visible as `Reconnecting`.

### Connected protocol v1 & v2
- v1 (`users/$uid/playback/...`) keeps the `0.2.4` device-row shape (`move`, `group`) and remote transport commands.
- v2 (`users/$uid/playbackV2/...`, `deviceFeaturesV1/$device`, `syncTimingV1`) uses conditional ETag CAS, epoch/sequence/session fencing, portable YouTube queue snapshots (`TransferQueue`, no local paths/stream URLs), common server-time deadlines (`syncTimingV1`), and displaced-queue backup/paused restoration.

### Standby, Screensaver & Dream
- **Canvas authoring:** `canvasPrompt` combines an optional brief with the bundled versioned specification. Paste code accepts raw markup or a single Markdown HTML code block. Paste and picker input share validation and atomic storage; no chatbot API, account, or clipboard reads are required.
- **Echo Canvas:** `CanvasSettings` handles the document picker, 64 KiB cap, private atomic replacement and prompt. `CanvasFormat` regenerates allowed HTML from div/span and live fields. `EchoCanvas` loads the generated document offline with CSP, disabled content/file access and an allowlist for the generated page and JPEG data. Only host code updates field text, accent and image data; there is no JS bridge. `IdleStandbyHost` tears down the browser on privacy and visibility transitions. [Example](../app/src/main/assets/Aurora.html).
- **Photo wallpaper:** `StandbyWallpaper.kt` imports a picker-selected raster (24 MiB, 64 MP and 16,384 px per axis limits), re-encodes a bounded JPEG under `noBackupFilesDir` and atomically replaces the prior copy. No HTML, permanent URI grant or library entry. Both idle surfaces use the native clock overlay.
- **Android Standby:** The in-app route observes focused playback (portrait Ambient artwork; landscape split Cinema with muted Media3 video player from bounded process cache). `EchoDreamService` observes an existing local session without transport changes and retries while idle. Both use `IdleStandbyHost` and `IdleStandbyView` when inactive, sharing app-private display preferences, library flows and bounded Coil artwork requests. In landscape, Mural fits uncropped covers in a square beside the clock and captions; Clock pairs digital time with a circular analog dial. Clock-only mode skips the slideshow; keyguard hides artwork and metadata. Foreground and Android dream scheduling remain separate.
- **Windows Screensaver:** Borderless Cinema/Ambient window (reusing VLC with snapshot previews disabled) guarded by Windows display-awake state; default desktop only.

### Live Stage vs Simulated Stage
- **Simulated Stage:** `stageDebug` / `StageConnectedPlayback` runs in-process simulated peers/queues/RTT presets (`Stage Mix`, 3 silent fixtures) with no Firebase/RTDB/account sync.
- **Live Stage:** Android `liveStage` (`dev.echo.music.livestage`) and Windows `StageInstaller` (`EchoMusicStageLive` / `:desktop:runStage`) run production account, discovery, and playback paths with separate install/data dirs, identifiable labels (`Android Stage · ...` / `Echo Stage for Windows`), and disabled production updaters (`MainKt` ignores Stage flags).
