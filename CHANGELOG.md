<<<<<<< v024
# Release history

## 0.2.4 / Android code15 and Windows 0.2.4 — published 2026-11-03

[Published combined release](https://github.com/addy1243/Echo/releases/tag/v0.2.4); see [the complete release record](docs/releases/0.2.4.md).

- Add public YouTube playlist-title search to Android and Windows. Choosing a result opens the existing preview-and-confirm import flow.
- Import public YouTube playlist links with bounded continuation paging, preserving playlist order and duplicate entries. Counts and capped or unavailable previews remain explicit before import.
- Keep Spotify public playlist imports link/file based; this release does not add Spotify title search, audio playback, or automatic playlist sync.
- Keep long Windows upcoming-queue lists scrollable inside the compact queue picker.
- All 249 JVM tests and the release build/lint/MSI identity checks passed. Emulator UI, live YouTube playlist search/import and large-queue Windows UI performance were not verified; see the release record.

## 0.2.3 / Android code14 and Windows 0.2.3 — published 2026-11-01

- Move the current recording, position and remaining playback queue between connected devices, preserving duplicate occurrences and pausing the source after confirmed destination playback.
- Play together shares a queue and transport timeline across two to eight devices on the same account, with compact multi-selection, readiness checks, follower leave and safe coordinator-loss recovery. Each device resolves its own stream; acoustic synchronization and cross-account rooms are unavailable.
- Preserve saved-playlist sync and add Windows installer logs, exit reporting and an explicit verified-copy fallback after installation problems.
- Real Windows plus two-emulator playback and recovery checks passed. Candidate artifacts, production verification and publication status are recorded in [the release record](docs/releases/0.2.3.md).

## 0.2.2 / Android code13 and Windows 0.2.2 — published 2026-10-29

[Published combined release](https://github.com/addy1243/Echo/releases/tag/v0.2.2); see [the complete release record](docs/releases/0.2.2.md).

- Add unified-player controls for selecting this device or a reachable existing player, with remote reconnect status and controls. Players keep independent audio sessions and queues.
- Move playback, Play together, and audio-output selection are not available; no audio transfer or synchronized playback is provided.

## 0.2.1 / Android code12 and Windows 0.2.1 — published 2026-10-29

- Add opt-in connected playback on Android and Windows: current-song metadata, independent device players and remote play/pause/previous/next/seek through the same project's Realtime Database. Session/track/queue guards, expiring commands, acknowledgments, owner-only rules and foreground/lifecycle limits are described in [connected playback](docs/CONNECTED_PLAYBACK.md). Live emulator/native-Windows control acceptance passed.
- Load desktop new-music discovery even before a library exists, refresh artist seeds after sync, and discard obsolete search results.
- Keep the immutable 0.2.0 release and existing libraries/credentials intact. Update both devices from the [published 0.2.1 release](https://github.com/addy1243/Echo/releases/tag/v0.2.1).

## 0.2.0 — Android code11 and Windows 0.2.0 — published 2026-10-28

[Published combined release](https://github.com/addy1243/Echo/releases/tag/v0.2.0); public asset sizes and digests are verified. See [the complete release record](docs/releases/0.2.0.md).

- Firebase playlists/favorites/saved-track/history sync on Android and desktop, with explicit consent, automatic foreground sync, conflict preservation, ordered duplicates, unlike/delete markers and history-clear revisions. Normal Android-emulator sign-in and canonical Android/desktop/cloud equality passed; no phone was accessed.
- Desktop sidebar navigation and native YouTube/local playback, Smart shuffle, queue/repeat/sleep controls, Spotify link/file preview/import, guarded recording matching, discovery/save mixes and private offline downloads.
- Windows daily/manual update discovery, verified cancellable MSI downloads and explicit interactive installation; Android-only releases do not hide Windows updates. Program files are separate from library data. Windows uses Android's icon.
- Fixed metadata convergence, stale conflict-copy resurrection and chronological retention/clearing of imported history. All 197 JVM tests, Android build/lint/shrinking, 16 Room checks and seven candidate/platform checks pass.
- Windows bundles GPL Temurin Java 21 with matching complete source and native dependency notices. VLC remains an external prerequisite; Windows MSI is unsigned. Actual Windows installation/upgrade and connected audio remain unverified/unimplemented respectively.

## 0.1.9 / versionCode 10 — published 2026-10-27

[Published release](https://github.com/addy1243/Echo/releases/tag/v0.1.9) · [Complete release record](docs/releases/0.1.9.md). Exact APK source: `2c32cb911541dd384f5abff11ff952cdc4a6dc8b`; later documentation does not replace published assets.

- Validation: 89 JVM tests and application lint passed; real emulator checks cover queue gestures, background downloads, offline playback and public code10 updates. The published APK was installed in place on the dedicated emulator.
- Post-release acceptance: the owner confirmed Android Google sign-in works on 2026-10-27. Drive playlist transfers and two-device sync remain unverified.

- Drag upcoming queue rows to arrange real playback order, including shuffled and repeat-all queues. Current playback and duplicate occurrences are preserved; stale drags are rejected. Move up/down accessibility actions are available.
- User-started app updates and manual song downloads continue in Android foreground services with progress/cancellation notifications and bounded screen-off wake locks. Song downloads show actual received bytes and percentages when totals are known. Notification taps open Downloads. Completion offers installation only through user action.
- Added a Profile bottom tab with Google account/Drive playlist sync controls, local playlist count and account-specific device registrations checked during the last successful sync. Device registrations do not imply online presence.
- Interrupted downloads retry from the beginning; force-stop/reboot survival, automatic cache background scheduling and remote device management are not added.

## 0.1.8 / versionCode 9 — published 2026-10-26

- Published [v0.1.8](https://github.com/addy1243/Echo/releases/tag/v0.1.8) with same-key `EchoMusic-9.apk` and exact corresponding source at commit2bb31c6; preserved code8 as the emulator upgrade baseline. The real public download passed checksum, identity and installer-handoff checks without silent installation.
- Verified GitHub repository write access, APK identity/version/signing certificate, and build/unit/lint checks. Added an opt-in Android check of the actual newer candidate against the installed app.
- Owner approved GPL-3.0-or-later. Replaced bundled proprietary Google identity SDKs with Android account selection/token authorization and verified Google userinfo, retained separate Drive consent, added packaged runtime notices/source access and matching dependency-source packaging. Live owner Google authorization remains unverified; see [release readiness](docs/RELEASE_READINESS.md).

## 0.1.7 development work included in 0.1.8 — 2026-10-26

- Playlist Add to queue offers playlist order, Shuffle and Smart shuffle while preserving current playback and prior upcoming songs. Search taps play only the selected song before continuing the existing queue, including actual shuffled traversal. New Shuffle sessions choose a random playable occurrence and retain every occurrence in repeat-off mode; Smart shuffle randomizes fresh-session anchors while retaining active playback when applicable.
- Service-owned sleep timer with 15/30/45/60-minute choices, visible countdown, replacement and cancellation. Expiry pauses without clearing queue/position, including while the screen is off; service destruction clears the timer. See [queue behavior](docs/QUEUE_ACTIONS.md) and [timer semantics](docs/SLEEP_TIMER.md).

- Add-to-playlist controls in the full player and playback queue, including session recommendations, with a shared picker/new-playlist action.
- Higher-resolution recognized Google artwork variants for large artwork, with original fallback; quality remains source-dependent.
- Private pinned offline downloads, cancel/retry/remove/keep controls, a Downloads screen and offline playback mode. Separate opt-in frequent-song cache follows qualified listening evidence and unmetered connectivity. Per-song/download/cache/free-space limits and complete-file integrity checks apply. Transfers require the app process; interrupted downloads restart via Retry.
- Durable start/skip/complete/interruption/error logs, listening-time accounting, history display/confirmed clearing and conservative preference nudges within related-song suggestions. Explicit non-destructive Room v1→v2 migration preserves existing library data.
- Optional Google account sign-in/out and private Drive playlist sync, manually or periodically while foreground. Concurrent edits become conflict copies; local file identities are device-qualified and cloud snapshots exclude audio, credentials, likes and listening logs. Local data remains on sign-out.
- The owner-supplied public Web client ID is configured and enables Google sign-in; live sign-in and two-device sync are not validated. See [account setup](docs/ACCOUNTS.md), [offline design](docs/OFFLINE.md), [history](docs/HISTORY_NOTES.md) and [executed validation](docs/INTEGRATION_STATUS.md).
- No GitHub release published and no physical phone data reset or installation performed by this change.

## Unreleased — 2026-10-25

Historical Android source defaults for the changes below: **0.1.6 / versionCode 7**. Current 0.1.7 defaults are recorded above.

### Added

- Full-screen artwork-first player, compact bottom navigation and a Now playing/Up next queue sheet following real shuffle order, with current-song highlighting and clear-upcoming controls.
- Automatic matching of clear imported recordings, progress/cancellation, duplicate/like preservation and an atomic guard against overwriting intervening playlist edits. Link import enables matching by default; existing imports have Auto-match recordings.

- Paste a public Spotify playlist share link, preview exposed/total song counts, then import metadata as a new playlist. Partial/unknown counts are explicit; private or changed pages can use file import. No Spotify login or audio preview extraction.

- Subscription-free Spotify playlist-file import: Exportify CSV and Spotify account-data playlist JSON, preserved order/duplicates and atomic additive imports.
- Explicit YouTube recording selection for imported song occurrences, with stale-position protection.
- Artist-based Discovery mix with save-to-Library, current-month New music searches and queue-only Echo smart shuffle.
- Local import validation and tests for malformed CSV/JSON, rollback, repeated imports, duplicate entries and discovery interleaving.

- Key-free YouTube Music song search and native audio playback through NewPipeExtractor v0.26.5.
- Stable video identities in the library, playlists, likes, backups and saved queues; fresh audio URLs resolve when playback loads.
- Expiring-source handling, one bounded refresh for media HTTP403, and visible failures without automatic extraction/rate-limit retry loops.
- Provider/downloader, source-preference migration, playback-cache and stale-search regression tests.
- Extractor update instructions, Android shrinker/desugaring configuration, and bundled dependency license/notices.
- Spotify onboarding work: fixed mobile callback and build-time public Client ID configuration. Live account authorization remains a separate verification requirement.

### Changed

- Home uses a compact header, swipeable discovery song previews, two live mix entry cards, saved playlist cards and useful listening shortcuts before recent/library rows. New music opens its own tab directly. Existing library songs are clearly labeled when used as discovery-loading fallbacks; background discovery no longer blocks import or other actions.

- Normal Settings now points to file import instead of Premium-dependent Spotify login. Existing credentials can still be disconnected; Spotify automatic playlist sync is not promised.

- Discover/Search defaults to YouTube. Results use Echo's normal player, queue and library controls.
- Replaced the YouTube Data API link client and API-key setup UI. Previously stored encrypted keys are preserved but unused by search/playback.

### Fixed

- Home no longer restores a Library navigation stack when switching tabs. Playlist reloads cancel stale jobs without blanking an already loaded playlist.
- Queue display uses actual playback order and occurrence identities instead of raw storage order. Queue rows use Android-saveable keys.
- Smart shuffle uses ranked related songs from a recording rather than broad random artist searches; it preserves the current anchor and position and stops if playback changes during lookup.

- Playlist Play/Shuffle can start at the first playable entry when earlier imported entries have no source.
- New online searches clear and label results; canceled requests cannot replace newer results.

### Verification and limits

- Debug/test APKs, release shrinking/unsigned release build, 46 JVM tests and debug lint passed during the YouTube implementation. Lint reported zero errors, seven warnings and three hints.
- API36 emulator: live key-free search and real audio playback passed, including pause/resume, seek, next track and saved-queue restoration after service recreation.
- Navigation, Home history, local WAV controls, notification/screen-off playback and browser checks passed. The local service-recreation check required an isolated run because a preceding UI test retained a controller.
- Runtime checks used the debug build. Phone/car behavior and minified-release playback were not checked in this task. Individual recordings or future YouTube changes can still fail.
- Mixed queues containing deleted local files and Commons API-error parsing remain known follow-up work. Spotify imports do not automatically match YouTube recordings.
- No GitHub release was published by this YouTube implementation. See [integration evidence](docs/INTEGRATION_STATUS.md) and [publishing instructions](docs/UPDATES.md).

## 0.1.1 / versionCode 2 — earlier updater preview, 2026-10-25

- Added daily/manual GitHub update checks, release prompt, progress/cancellation and Android installer handoff.
- Added APK size, SHA-256, package/version/SDK and signing-certificate checks with private staging and pending-update recovery.
- Recorded passing build/lint, four updater unit tests and four focused Android updater checks. End-to-end replacement through a published newer GitHub asset remained unverified in that snapshot.

See [the historical status record](docs/INTEGRATION_STATUS.md) for earlier foundation and device validation. This changelog does not infer published releases from local build versions.
=======
# Release history

## 0.2.4 / Android code15 and Windows 0.2.4 — current release

- Add public YouTube playlist-title search and public playlist-link preview/import on Android and Windows. Preserve available song order and duplicate occurrences, and show partial or unknown totals before confirmation.
- Keep long Windows upcoming queues scrollable inside the compact queue picker. Spotify playlist imports remain public-link/file based; Spotify title search, Spotify audio, and automatic playlist sync are not included.
- 249 JVM tests, Android release build/lint, Windows MSI packaging/identity, and runtime-license inventory checks passed. Emulator UI, live playlist imports, large-queue performance, and end-to-end Windows in-app updating are not established by the release record.
- Exact source, artifact hashes, and limitations are in [the 0.2.4 release record](docs/releases/0.2.4.md).

## 0.2.3 / Android code14 and Windows 0.2.3 — published 2026-11-01

- Move the current recording, position and remaining playback queue between connected devices, preserving duplicate occurrences and pausing the source after confirmed destination playback.
- Play together shares a queue and transport timeline across two to eight devices on the same account, with compact multi-selection, readiness checks, follower leave and safe coordinator-loss recovery. Each device resolves its own stream; acoustic synchronization and cross-account rooms are unavailable.
- Preserve saved-playlist sync and add Windows installer logs, exit reporting and an explicit verified-copy fallback after installation problems.
- Real Windows plus two-emulator playback and recovery checks passed. Candidate artifacts, production verification and publication status are recorded in [the release record](docs/releases/0.2.3.md).

## 0.2.2 / Android code13 and Windows 0.2.2 — published 2026-10-29

[Published combined release](https://github.com/addy1243/Echo/releases/tag/v0.2.2); see [the complete release record](https://github.com/addy1243/Echo/releases/tag/v0.2.2).

- Add unified-player controls for selecting this device or a reachable existing player, with remote reconnect status and controls. Players keep independent audio sessions and queues.
- Move playback, Play together, and audio-output selection are not available; no audio transfer or synchronized playback is provided.

## 0.2.1 / Android code12 and Windows 0.2.1 — published 2026-10-29

- Add opt-in connected playback on Android and Windows: current-song metadata, independent device players and remote play/pause/previous/next/seek through the same project's Realtime Database. Session/track/queue guards, expiring commands, acknowledgments, owner-only rules and foreground/lifecycle limits are described in [connected playback](docs/IMP.md#playback-queue-and-connected-devices). Live emulator/native-Windows control acceptance passed.
- Load desktop new-music discovery even before a library exists, refresh artist seeds after sync, and discard obsolete search results.
- Keep the immutable 0.2.0 release and existing libraries/credentials intact. Update both devices from the [published 0.2.1 release](https://github.com/addy1243/Echo/releases/tag/v0.2.1).

## 0.2.0 — Android code11 and Windows 0.2.0 — published 2026-10-28

[Published combined release](https://github.com/addy1243/Echo/releases/tag/v0.2.0); public asset sizes and digests are verified. See [the complete release record](https://github.com/addy1243/Echo/releases/tag/v0.2.0).

- Firebase playlists/favorites/saved-track/history sync on Android and desktop, with explicit consent, automatic foreground sync, conflict preservation, ordered duplicates, unlike/delete markers and history-clear revisions. Normal Android-emulator sign-in and canonical Android/desktop/cloud equality passed; no phone was accessed.
- Desktop sidebar navigation and native YouTube/local playback, Smart shuffle, queue/repeat/sleep controls, Spotify link/file preview/import, guarded recording matching, discovery/save mixes and private offline downloads.
- Windows daily/manual update discovery, verified cancellable MSI downloads and explicit interactive installation; Android-only releases do not hide Windows updates. Program files are separate from library data. Windows uses Android's icon.
- Fixed metadata convergence, stale conflict-copy resurrection and chronological retention/clearing of imported history. All 197 JVM tests, Android build/lint/shrinking, 16 Room checks and seven candidate/platform checks pass.
- Windows bundles GPL Temurin Java 21 with matching complete source and native dependency notices. VLC remains an external prerequisite; Windows MSI is unsigned. Actual Windows installation/upgrade and connected audio remain unverified/unimplemented respectively.

## 0.1.9 / versionCode 10 — published 2026-10-27

[Published release](https://github.com/addy1243/Echo/releases/tag/v0.1.9) · [Complete release record](https://github.com/addy1243/Echo/releases/tag/v0.1.9). Exact APK source: `2c32cb911541dd384f5abff11ff952cdc4a6dc8b`; later documentation does not replace published assets.

- Validation: 89 JVM tests and application lint passed; real emulator checks cover queue gestures, background downloads, offline playback and public code10 updates. The published APK was installed in place on the dedicated emulator.
- Post-release acceptance: the owner confirmed Android Google sign-in works on 2026-10-27. Drive playlist transfers and two-device sync remain unverified.

- Drag upcoming queue rows to arrange real playback order, including shuffled and repeat-all queues. Current playback and duplicate occurrences are preserved; stale drags are rejected. Move up/down accessibility actions are available.
- User-started app updates and manual song downloads continue in Android foreground services with progress/cancellation notifications and bounded screen-off wake locks. Song downloads show actual received bytes and percentages when totals are known. Notification taps open Downloads. Completion offers installation only through user action.
- Added a Profile bottom tab with Google account/Drive playlist sync controls, local playlist count and account-specific device registrations checked during the last successful sync. Device registrations do not imply online presence.
- Interrupted downloads retry from the beginning; force-stop/reboot survival, automatic cache background scheduling and remote device management are not added.

## 0.1.8 / versionCode 9 — published 2026-10-26

- Published [v0.1.8](https://github.com/addy1243/Echo/releases/tag/v0.1.8) with same-key `EchoMusic-9.apk` and exact corresponding source at commit2bb31c6; preserved code8 as the emulator upgrade baseline. The real public download passed checksum, identity and installer-handoff checks without silent installation.
- Verified GitHub repository write access, APK identity/version/signing certificate, and build/unit/lint checks. Added an opt-in Android check of the actual newer candidate against the installed app.
- Owner approved GPL-3.0-or-later. Replaced bundled proprietary Google identity SDKs with Android account selection/token authorization and verified Google userinfo, retained separate Drive consent, added packaged runtime notices/source access and matching dependency-source packaging. Live owner Google authorization remains unverified; see [release readiness](.agents/skills/echo-windows-shipping/SKILL.md).

## 0.1.7 development work included in 0.1.8 — 2026-10-26

- Playlist Add to queue offers playlist order, Shuffle and Smart shuffle while preserving current playback and prior upcoming songs. Search taps play only the selected song before continuing the existing queue, including actual shuffled traversal. New Shuffle sessions choose a random playable occurrence and retain every occurrence in repeat-off mode; Smart shuffle randomizes fresh-session anchors while retaining active playback when applicable.
- Service-owned sleep timer with 15/30/45/60-minute choices, visible countdown, replacement and cancellation. Expiry pauses without clearing queue/position, including while the screen is off; service destruction clears the timer. See [queue behavior](docs/IMP.md#playback-queue-and-connected-devices) and [timer semantics](docs/IMP.md#playback-queue-and-connected-devices).

- Add-to-playlist controls in the full player and playback queue, including session recommendations, with a shared picker/new-playlist action.
- Higher-resolution recognized Google artwork variants for large artwork, with original fallback; quality remains source-dependent.
- Private pinned offline downloads, cancel/retry/remove/keep controls, a Downloads screen and offline playback mode. Separate opt-in frequent-song cache follows qualified listening evidence and unmetered connectivity. Per-song/download/cache/free-space limits and complete-file integrity checks apply. Transfers require the app process; interrupted downloads restart via Retry.
- Durable start/skip/complete/interruption/error logs, listening-time accounting, history display/confirmed clearing and conservative preference nudges within related-song suggestions. Explicit non-destructive Room v1→v2 migration preserves existing library data.
- Optional Google account sign-in/out and private Drive playlist sync, manually or periodically while foreground. Concurrent edits become conflict copies; local file identities are device-qualified and cloud snapshots exclude audio, credentials, likes and listening logs. Local data remains on sign-out.
- The owner-supplied public Web client ID is configured and enables Google sign-in; live sign-in and two-device sync are not validated. See [account setup](docs/IMP.md#accounts-sync-and-music-sources), [offline design](docs/IMP.md#library-offline-history-and-ui-invariants), [history](docs/IMP.md#library-offline-history-and-ui-invariants) and [executed validation](docs/IMP.md#current-release-and-active-work).
- No GitHub release published and no physical phone data reset or installation performed by this change.

## Unreleased — 2026-10-25

Historical Android source defaults for the changes below: **0.1.6 / versionCode 7**. Current 0.1.7 defaults are recorded above.

### Added

- Full-screen artwork-first player, compact bottom navigation and a Now playing/Up next queue sheet following real shuffle order, with current-song highlighting and clear-upcoming controls.
- Automatic matching of clear imported recordings, progress/cancellation, duplicate/like preservation and an atomic guard against overwriting intervening playlist edits. Link import enables matching by default; existing imports have Auto-match recordings.

- Paste a public Spotify playlist share link, preview exposed/total song counts, then import metadata as a new playlist. Partial/unknown counts are explicit; private or changed pages can use file import. No Spotify login or audio preview extraction.

- Subscription-free Spotify playlist-file import: Exportify CSV and Spotify account-data playlist JSON, preserved order/duplicates and atomic additive imports.
- Explicit YouTube recording selection for imported song occurrences, with stale-position protection.
- Artist-based Discovery mix with save-to-Library, current-month New music searches and queue-only Echo smart shuffle.
- Local import validation and tests for malformed CSV/JSON, rollback, repeated imports, duplicate entries and discovery interleaving.

- Key-free YouTube Music song search and native audio playback through NewPipeExtractor v0.26.5.
- Stable video identities in the library, playlists, likes, backups and saved queues; fresh audio URLs resolve when playback loads.
- Expiring-source handling, one bounded refresh for media HTTP403, and visible failures without automatic extraction/rate-limit retry loops.
- Provider/downloader, source-preference migration, playback-cache and stale-search regression tests.
- Extractor update instructions, Android shrinker/desugaring configuration, and bundled dependency license/notices.
- Spotify onboarding work: fixed mobile callback and build-time public Client ID configuration. Live account authorization remains a separate verification requirement.

### Changed

- Home uses a compact header, swipeable discovery song previews, two live mix entry cards, saved playlist cards and useful listening shortcuts before recent/library rows. New music opens its own tab directly. Existing library songs are clearly labeled when used as discovery-loading fallbacks; background discovery no longer blocks import or other actions.

- Normal Settings now points to file import instead of Premium-dependent Spotify login. Existing credentials can still be disconnected; Spotify automatic playlist sync is not promised.

- Discover/Search defaults to YouTube. Results use Echo's normal player, queue and library controls.
- Replaced the YouTube Data API link client and API-key setup UI. Previously stored encrypted keys are preserved but unused by search/playback.

### Fixed

- Home no longer restores a Library navigation stack when switching tabs. Playlist reloads cancel stale jobs without blanking an already loaded playlist.
- Queue display uses actual playback order and occurrence identities instead of raw storage order. Queue rows use Android-saveable keys.
- Smart shuffle uses ranked related songs from a recording rather than broad random artist searches; it preserves the current anchor and position and stops if playback changes during lookup.

- Playlist Play/Shuffle can start at the first playable entry when earlier imported entries have no source.
- New online searches clear and label results; canceled requests cannot replace newer results.

### Verification and limits

- Debug/test APKs, release shrinking/unsigned release build, 46 JVM tests and debug lint passed during the YouTube implementation. Lint reported zero errors, seven warnings and three hints.
- API36 emulator: live key-free search and real audio playback passed, including pause/resume, seek, next track and saved-queue restoration after service recreation.
- Navigation, Home history, local WAV controls, notification/screen-off playback and browser checks passed. The local service-recreation check required an isolated run because a preceding UI test retained a controller.
- Runtime checks used the debug build. Phone/car behavior and minified-release playback were not checked in this task. Individual recordings or future YouTube changes can still fail.
- Mixed queues containing deleted local files and Commons API-error parsing remain known follow-up work. Spotify imports do not automatically match YouTube recordings.
- No GitHub release was published by this YouTube implementation. See [integration evidence](docs/IMP.md#current-release-and-active-work) and [publishing instructions](.agents/skills/echo-windows-shipping/SKILL.md).

## 0.1.1 / versionCode 2 — earlier updater preview, 2026-10-25

- Added daily/manual GitHub update checks, release prompt, progress/cancellation and Android installer handoff.
- Added APK size, SHA-256, package/version/SDK and signing-certificate checks with private staging and pending-update recovery.
- Recorded passing build/lint, four updater unit tests and four focused Android updater checks. End-to-end replacement through a published newer GitHub asset remained unverified in that snapshot.

See [the historical status record](docs/IMP.md#current-release-and-active-work) for earlier foundation and device validation. This changelog does not infer published releases from local build versions.
>>>>>>> candidate
