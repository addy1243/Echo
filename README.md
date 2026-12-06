<<<<<<< v024
# Echo Music

Echo 0.2.4 adds public YouTube playlist-title search and public playlist-link preview/import on Android and Windows. Search results open the existing preview-and-confirm flow; capped or partial results are identified before import. Spotify imports remain public-link or playlist-file based, without Spotify title search, audio or automatic sync. See [integration details](docs/INTEGRATIONS.md).

Native Kotlin Android personal music player. Android 8.0+; Kotlin, Compose Material 3, Room, Hilt, Media3 and DataStore. Open this folder in Android Studio.

A **Windows desktop app** lives in `desktop`: desktop navigation, YouTube/local playback, Smart shuffle, Spotify imports/recording matching, discovery, playlists, favorites, history, private offline downloads and daily/manual Windows update checks. It requires installed 64-bit VLC 3 and uses Android's Echo icon. Android-emulator/Windows native Move, shared transport and recovery passed against both the local demo and production Firebase backend. Saved-playlist sync retains its existing contracts. No physical phone was accessed. See [desktop status](docs/DESKTOP.md), [Firebase setup](docs/FIREBASE.md), [Windows updates](docs/DESKTOP_UPDATES.md) and [connected playback](docs/CONNECTED_PLAYBACK.md).

Echo Music's original source is licensed under GPL-3.0-or-later; see [LICENSE](LICENSE), [COPYING](COPYING) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for third-party terms and matching source. Settings → Licenses & source displays the packaged notices.

## 0.2.4 — Android code15 and Windows 0.2.4 — published 2026-11-03

[Release page](https://github.com/addy1243/Echo/releases/tag/v0.2.4) · [Android APK](https://github.com/addy1243/Echo/releases/download/v0.2.4/EchoMusic-15.apk) · [Windows installer](https://github.com/addy1243/Echo/releases/download/v0.2.4/EchoMusic-Windows-x64-0.2.4.msi) · [Full corresponding source](https://github.com/addy1243/Echo/releases/download/v0.2.4/EchoMusic-15-source.zip) · [Checksums](https://github.com/addy1243/Echo/releases/download/v0.2.4/SHA256SUMS) · [Release record](docs/releases/0.2.4.md)

Android is0.2.4/code15, Android8.0+, signed with the original certificate for in-place updates. Windows is0.2.4/x64 with bundled GPL Temurin Java21; install64-bit VLC3 separately. The MSI is unsigned and installation remains interactive. The [previous release](https://github.com/addy1243/Echo/releases/tag/v0.2.3) and its assets are unchanged.

The local executable is at `desktop/build/compose/binaries/main/app/EchoMusic/EchoMusic.exe`. Keep its full app/runtime directory together; the MSI installs the separate updatable copy. Use the existing Start-menu shortcut after an MSI upgrade and restart Echo to load the new version.

## Android features

Version 0.2.0 uses Firebase after separate consent, including favorites/history and account-wide clear/delete semantics. Install the newer same-key APK to obtain these changes. See [account sync](docs/FIREBASE.md).

In a playlist, **Add playlist to queue** offers Playlist order, Shuffle or Smart shuffle and preserves existing playback/upcoming songs. Search result taps play just the selected song, then continue the prior queue. Shuffle starts from a random playable occurrence, with every occurrence reachable in a new repeat-off session. Smart shuffle keeps active playback or chooses a random anchor for a fresh session. The full player also offers a **Sleep timer** (15/30/45/60 minutes) that pauses without clearing the queue and runs while the player screen is closed. See [queue behavior](docs/QUEUE_ACTIONS.md) and [sleep timer](docs/SLEEP_TIMER.md).

Drag an upcoming queue row by its handle to arrange real playback order; the current song stays fixed. Profile shows the local playlist count, account status and last successful Firebase sync; live device presence is not implemented.

The player and queue can add any saved/recommended recording to an existing or new playlist. Full-player artwork requests a larger recognized Google image variant with original-image fallback; source images still limit detail.

Use a song's **Download** action to pin private offline audio. **Settings → Downloads & cache** lists saved/pending/failed items with retry, cancel and remove, and has separate **Offline mode** and **Cache frequently played songs** switches. The automatic cache is opt-in after three qualified listens on unmetered internet, with a separate 256 MiB budget. Explicit downloads have a 2 GiB budget and are never automatically evicted. Manual downloads continue after leaving Echo, with progress/cancel notifications and visible byte/percentage progress in Downloads. Interrupted transfers restart through Retry. See [offline design and limits](docs/OFFLINE.md).

**Settings → Listening history** shows starts, skips, completions, interruptions and errors, with a confirmed clear action. Up to 5,000 events/90 days inform small preference adjustments within real related-song results; the screen shows the latest 500. History stays local unless Firebase library sync is explicitly enabled. See [history semantics](docs/HISTORY_NOTES.md).

**Profile — Google account & library sync** supports optional Google sign-in/out and Firebase playlists/favorites/history sync. Automatic sync runs about once a minute while Echo is open. Concurrent playlist edits preserve conflict copies; unlikes, deletions and history clearing converge through versioned state. Local data remains after sign-out. Audio, downloads, credentials and local file paths are not uploaded. Normal emulator sign-in and Android/desktop/cloud equality passed; no physical phone was accessed. See [account setup](docs/ACCOUNTS.md) and [Firebase evidence](docs/FIREBASE.md).

## Build

Use JDK 17 or 21, Android SDK 36 and build tools 35.0.0. Set `ANDROID_HOME` to your SDK, or put `sdk.dir=C:/path/to/Android/Sdk` in untracked `local.properties`.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat :app:assembleDebug :data:testDebugUnitTest :playback:testDebugUnitTest
```

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`. Gradle downloads declared dependencies on the first build. A project-local Gradle cache can be used with `$env:GRADLE_USER_HOME = Join-Path $PWD '.gradle-user'` if the shared Windows cache has locked files.

## First use

1. Open Echo and choose **Search → YouTube** for online songs, or **Home → Discover** for discovery mixes and new-music searches. For device music, choose **Scan music** and grant audio access, or use **Library → Add file** to select individual audio files. Notification access is requested with the local scan on Android 13+.
2. Tap a track to play. The bottom player opens full controls, seek, shuffle, repeat and queue. Playback lives in the foreground media service; leaving the screen does not own or stop the player.
3. Create playlists in Library. Track options add occurrences, likes, queue entries and play-next. Inside playlists use arrows to reorder and the remove control to remove one occurrence. Metadata and order are stored in Room.
4. Search **Licensed audio** for recordings on Wikimedia Commons. Credits/license/source links are accessible from each recording and Now Playing. Only supported explicit open licenses are accepted.
5. Search **YouTube** to find songs without a Data API key and play them in Echo. Saved tracks keep stable video links; stream URLs resolve when playback loads. YouTube access may change or fail and require an extractor update. **Library → Import Spotify playlist file** accepts an individual Exportify CSV or Spotify account-data Playlist JSON. Import copies song metadata in order; choose **Find recording** in the playlist for YouTube playback, or **Match local file**. See [formats and limits](docs/INTEGRATIONS.md#spotify-playlist-files-and-echo-discovery).
6. Settings exports/imports metadata-only JSON backups through Android's document picker. Backups contain personal listening metadata and local URIs: store them privately. Merge replaces playlists with matching IDs and retains unrelated playlists; audio files and credentials are excluded. Local URIs may need rematching on another device.
7. **Discover** builds a basic mix using artist searches from your likes/library and can save it as a dated playlist. **New music** searches this month's releases on YouTube; it can include older recordings. **Smart shuffle · Echo** adds discoveries to a shuffled playback queue without changing the playlist. These are Echo features, not Spotify's recommendation engine. Refresh searches to find new uploads without updating the app.

Home shows up to five discovery song previews and entry cards for Echo discovery/New music, followed by up to six saved playlists, Play liked, Search, Scan, Resume queue and recent/library picks. Discovery loads automatically without blocking those controls. When it is unavailable, saved playable songs can fill the preview with an explicit collection label; no fabricated recommendations are shown.

For a shared playlist link: Spotify → Share → Copy link, then Echo → Library → **Import Spotify link** → paste → **Preview playlist** → **Import**. Public links can expose only some tracks; check the preview count/warning. Import copies metadata as a new playlist; use **Find recording** to choose audio. Private/restricted playlists still need a file export. Link import does not automatically sync Spotify updates.

**Auto-match clear recordings** is enabled in the link preview. Existing imported playlists offer **Auto-match recordings**. Echo checks song title, credited artist and known duration, with local matches first; only unclear results require Find recording. Progress and Cancel stay visible while you browse. Matching commits once at the end and stops on failures or intervening playlist edits. Original metadata and likes are retained.

The full player opens from the mini-player. **Up next** follows actual playback/shuffle order, highlights the current occurrence and offers removal/clear-upcoming actions. Smart shuffle uses related results from a specific recording, inserts one recommendation after each three playlist songs and leaves the saved playlist unchanged. It does not fall back to unrelated artist-search results when recommendations are unavailable.

## Modules

- `core`: domain models and provider interfaces.
- `data`: Room library, MediaStore, settings, Commons, Spotify imports and key-free YouTube extraction.
- `playback`: independent Media3 service, queue recovery and Android Auto browsing/search.
- `app`: Hilt application and functional Compose screens.

See [architecture](docs/ARCHITECTURE.md), [decisions](docs/DECISIONS.md), [integration status](docs/INTEGRATION_STATUS.md), and [car/device validation](playback/VALIDATION.md).

## Tests

```powershell
.\gradlew.bat :data:testDebugUnitTest :playback:testDebugUnitTest
.\gradlew.bat :data:connectedDebugAndroidTest :app:connectedDebugAndroidTest
.\gradlew.bat :app:lintDebug
```

The live online playback test is skipped by default. To explicitly test a real licensed recording over the network:

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=dev.echo.app.LiveCommonsPlaybackTest" "-Pandroid.testInstrumentationRunnerArguments.runLiveCommons=true"
```

Unit tests cover matching, licensing, OAuth validation, queue restoration and playlist rules. Room instrumentation tests check import rollback, duplicate positions, favorites, durable corrections and backup round trips. App instrumentation checks navigation plus a real MediaBrowser/MediaController and generated local WAV audio. Run service tests on an emulator dedicated to this project: they replace the playback queue and remove only their fixture tracks. Emulator test success does not establish phone lock-screen/Bluetooth/physical car behavior.

The opt-in YouTube test checks the Blender Foundation's public Big Buck Bunny recording without an API key. Always target the emulator explicitly:

```powershell
$env:ANDROID_SERIAL = 'emulator-5556'
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=dev.echo.app.LiveYouTubePlaybackTest" "-Pandroid.testInstrumentationRunnerArguments.runLiveYouTube=true"
```

See [YouTube maintenance and dependency licensing](docs/INTEGRATIONS.md#key-free-youtube-playback) before distributing extractor-based builds.

## Release

Development changes and validation limits are recorded in [the release history](CHANGELOG.md). Entries marked Unreleased are not published APK releases.

In-app updates use [GitHub Releases](https://github.com/addy1243/Echo/releases). See [publishing/update instructions](docs/UPDATES.md): upload a newer same-key APK named `EchoMusic-<versionCode>.apk`. Settings includes Check for updates; startup checks once daily. Android requires permission and confirmation to install.

Use Android Studio **Build → Generate Signed App Bundle / APK**, create/select your private signing key outside the repository and select release. `gradlew :app:assembleRelease` creates an unsigned APK until signing is configured. Never commit keystores, tokens or client secrets. Preserve your signing key to install future upgrades without erasing the library. Releases are published manually; no paid service is configured.

The database is version 2 with an explicit non-destructive migration from version 1 and exported Room schemas. Future schema changes must increment the version and provide tested migrations; destructive migration fallback is absent.

## Current limits

This is an initial implementation pending the checks recorded in integration status, not a production certification. There are no app-introduced ads, podcasts or DRM bypass. Offline downloads and automatic caching have the limits described above. Key-free YouTube uses unofficial extraction and cannot guarantee every song, region or future availability. Playback selects original progressive audio at normal speed; there is no transcoding/quality selector. Discovery uses artist-search seeds and local listening evidence; Smart shuffle ranks recording-related results. New music is not a verified release-date feed. Cached deleted local files remain visible and can prevent mixed queues from loading. Artwork uses Coil; individual document files without artwork use a generated visual. Android Auto requires host/device validation and searches only saved tracks. Spotify file imports are snapshots with no automatic Spotify synchronization. The bundled Spotify Client ID is public; no client secret or account credentials are included.
=======
# Echo Music

Echo is a Kotlin music player for Android and Windows. The current release is [0.2.4](https://github.com/addy1243/Echo/releases/tag/v0.2.4). Its artifact hashes and acceptance evidence are in [the release record](docs/releases/0.2.4.md). The working branch can lag the latest release tag.

The Android app uses Media3 and supports a local library, playlists, queues, search, key-free YouTube playback, downloads, optional account sync, and connected playback. The Windows desktop app uses Compose, LibVLC, local library storage, imports, and an in-app MSI updater. Windows requires 64-bit VLC 3 to be installed separately.

## Project guide

- [Agent instructions](AGENTS.md): orchestrator roles, delegation, workflow, and engineering standards.
- [Important requirements](docs/IMP.md): current state, safety boundaries, and behavioral invariants.
- [Architecture](docs/ARCHITECTURE.md): module ownership and data flow.
- [Recent session log](docs/LOGS.md): the latest three completed sessions.
- [Windows shipping skill](.agents/skills/echo-windows-shipping/SKILL.md): build, release, updater, installer, and laptop acceptance steps.

## Build

Open the repository in Android Studio or use the Gradle wrapper. Android targets API 36 and requires Android SDK setup. Windows MSI packaging requires the documented Temurin JDK 21 toolchain; VLC 3 is a separate runtime prerequisite. Read the shipping skill before building a public release.

## License

Echo source is GPL-3.0-or-later. See [LICENSE](LICENSE), [COPYING](COPYING), and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for the project and bundled dependency terms.
>>>>>>> candidate
