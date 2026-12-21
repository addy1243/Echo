# Echo project requirements and invariants

Updated 2026-12-16. Search by `###` heading rather than reading the whole file. Current state: [LOGS.md](LOGS.md) · Design: [ARCHITECTURE.md](ARCHITECTURE.md).

## Current release & active work

- **Candidate 0.2.13:** Android code 22 and Windows x64, including opt-in public diagnostics. Require source/installer verification, live issue refresh and native acceptance before publication. A candidate is not a released update.

- **Published baseline:** Android `0.2.11/code21` (`dev.echo.music.v2`, [v0.2.11](releases/0.2.11.md), `85b68af572170e76188cbf011c3981856828058b`, alongside legacy `0.2.9/code20` `dev.echo.music`), Windows `0.2.12` ([v0.2.12](releases/0.2.12.md)) with bundled VLC 3.0.24. The [combined Latest release](https://github.com/addy1243/Echo/releases/tag/v0.2.12) includes both installers with their respective sources. Prior tags/assets are immutable.
- **Release gates open:** Post-fix pre-sync paired presence on `dev.echo.music.v2`, and Windows interactive MSI install/upgrade/data preservation + fresh-profile sign-in.
- **Mixed checkout rule:** Inspect `git status` and diff before editing; never blanket-stage, reset, commit, or publish without authorization.

## User data, identity & security

### Preservation & privacy
- Android hardware context requires fresh consent: publish only reviewed manufacturer/model pairs or OTHER, a system RAM range and Echo’s battery optimization exemption status. Do not send raw build strings, device names, exact memory, fingerprints or IDs. Explain the risk of recognizing rare combinations. No Windows hardware collection.
- Validate report source locations on the client and relay, cancel outstanding uploads on revocation and surface failed consent changes or incomplete deletion. Keep the switch available during Windows library recovery. Public issue history cannot be recalled.
- Production error reporting must be off by default and require explicit opt-in to **public** grouped GitHub Issues for the configured relay. Never submit raw logs, exception messages, account or media details, persistent identifiers or credentials. Opting out stops further collection and clears pending reports; previously submitted data may remain public. Keep Stage isolated. Use Cloudflare Workers Free with SQLite Durable Objects only. Verify plan, privacy and live delivery before shipping. No billing, production changes or releases without explicit approval.
- Preserve local libraries, playlists, history, preferences, Android UID/signing identity, and Windows DPAPI credentials. Never uninstall Echo or clear app data.
- Android verification is **emulator-only** (`echo-isolated-test`); access a physical phone only on explicit owner instruction.
- Never log, commit, or package API/refresh tokens, OAuth JSON, signing keys, resolved audio URLs, private paths, or personal library contents. All created signing keys, credentials, and other sensitive secrets must be stored in GitHub repository secrets (e.g., `ECHO_RELEASE_KEYSTORE_BASE64`, `ECHO_RELEASE_KEY_ALIAS`, `ECHO_RELEASE_STORE_PASSWORD`, `ECHO_RELEASE_KEY_PASSWORD`) and never committed or documented with values.

### Firebase project & rules
- Firebase project `echo-85da4` is the optional account backend. The public Firebase client key is intentionally visible and server-restricted to Identity Toolkit and Token Service; do not rotate/delete it without an older-client migration plan.
- Owner-only authenticated rules protect Firestore library sync and RTDB connected playback (`syncTimingV1` and v2 rules deployed 2026-11-07). Never make data public.
- Firestore sync requires explicit consent and syncs playlists, saved metadata, favorites, and bounded history only (never audio, credentials, local paths, or signed URLs). Sign-out keeps the local library.
- Maintain GPL-3.0-or-later notices and full corresponding-source obligations (including Temurin/native dependencies). Never add proprietary identity SDKs or GitHub tokens.

## Playback, queue & connected devices

- Android independent YouTube playback retries transient outages while Play remains requested, even with the screen off. Show retry status and preserve the current queue occurrence and position. Back off from 1, 3 and 6 seconds to at most 60 seconds between attempts. Allow one separate HTTP 403 stream refresh per interruption; do not loop on denials or rate limits.

### Queue & recording identity
- Keep `Track` ID separate from queue occurrence ID. Preserve duplicate occurrences, actual shuffle/repeat-all traversal, stale-revision guards, and paused queue restoration.
- Never silently substitute unavailable/non-portable recordings (`Move` requires portable YouTube IDs, supports up to 500 occurrences, and never rewrites saved playlists).
- `EchoPlaybackService` owns ExoPlayer and re-resolves stable IDs; UI uses `MediaController`/service commands and never supplies stream URLs.
- Sleep timer is service-owned with a monotonic deadline; pauses without clearing queue, survives screen-off, clears on service destruction.

### Player focus, compact dock & full player
- Focus targets: `Local`, one selected remote device (`deviceId` + `sessionId`), or active `Play together` group. New online peers never steal focus; disconnected/restarted focused peers stay in disabled `Reconnecting` state until re-selected.
- **Android compact dock:** Single Spotify-style two-row card (`112 dp` baseline, `~134 dp` at 1.5x font scale; `40 dp` circular art, device/`Together · N devices`, single-line title/artist, `48 dp` Play/Pause on top; `48 dp` Previous, shared `PlayerSeekBar` [`48 dp` touch, `4 dp` track, `12 dp` thumb], `48 dp` Next on bottom; `48 dp` next-player peek when >1 target). Shared `PlayerSeekBar` captures target/window/session/timeline at drag start and sends one seek on release. Paging is disabled while seeking. Signed-in connected playback or active group keeps the dock visible even with no local song or peers.
- **Windows compact dock:** Focused player on left, overlapping deck on right only when >1 independent target exists; device selection/group controls stay in full player. Group members stay out of independent decks.
- Remote/group song/playlist selection replaces the focused target's queue from that occurrence; remote/group Add to queue / Play next remain disabled; remote queue views are read-only.

### Move & Play together (2–8 devices)
- Same-account only (2–8 total including coordinator). One active group per device.
- Adaptive start/sync/queue-replacement computes one server deadline from slowest fresh cohort estimate (`syncTimingV1`, `1.5 s`–`8 s`; missing/warming-up uses `8 s` fallback; mixed-version cohorts use legacy start). Coordinator projects playhead to deadline; paused stays fixed. Label estimates as **network timing**, never speaker/output delay.
- Group queue replacement is epoch/sequence guarded, prepares all members before commit, retains old queue on pre-commit failure, and reports post-commit failures as partial/unknown. Leaving/coordinator loss restores independent queues paused.

### Lifecycle & tray / task removal
- Connected playback starts automatically on sign-in. Windows close-to-tray keeps process/presence alive until tray Quit. Android service owns presence after foreground start; if `Keep Echo available` is off, task removal stops the service only after playback pauses or ends.

### Standby, Screensaver & Dream
- **Echo Canvas v1:** Choose Canvas per orientation for the built-in Aurora or one imported design. In Settings → Standby, enter an optional idea and tap Copy AI prompt. This copies the idea plus the [complete format and example](../app/src/main/assets/CanvasPrompt.txt), not personal music data. Send it to any assistant, then use Paste code or Import HTML. Only idle, unlocked displays may render these fields. No imported scripts, external assets or arbitrary web pages. Invalid input must preserve the existing design.
- Android Standby can open without playback. Automatic foreground entry remains opt-in and respects the charging preference. Select **Start Standby after → 20 sec** to enter before a 30-second screen timeout while Echo is open. This changes neither Android’s lock timer nor artwork rotation. Android schedules system dreams independently. Neither surface starts audio. Locked dreams show only the clock.
- Idle layouts are independent by orientation: Sleeve (portrait default), Mural (landscape default) or Clock. Favorites falls back to Most listened by accumulated listening time, then Clock if artwork is unavailable. Rotation defaults to 2 seconds; 5, 10 and 30 seconds and warm, dim night mode are available. Active playback uses the existing player presentation.
- Settings → Standby → Choose photo adds Photo to both layout selectors. One private still (JPEG, PNG or WebP) can be used in either or both orientations. Removal switches only Photo layouts to Clock; never modify the original. Photo skips music captions and rotation, and is hidden when locked.
- Windows screensaver requires an actively playing focused song, waits on OS display-awake requests and cannot render on the secure lock desktop.

### Windows media cache & VLC
- Keep one audio output and the same audio stream through Show Video, screensaver transitions and return to artwork. A missing video or failed switch must leave the original recording available. Never search for a different recording to obtain video or artwork.
- Prefer provider artwork and upgrade large covers opportunistically. Respect the existing image host, byte and pixel limits. A higher resolution is contingent on the source.
- Windows temporary media cache (audio-only default, 5-position window prioritizing `+1`/`+2`, per-process caps 100 MiB audio / 200 MiB video) leases active VLC files and cancels speculative transfers during focused-video loading/network-backed video. Cache tracker is Stage-only (`0.2.10+`).
- Windows YouTube playback retries transient errors at `1s`, `3s`, `6s`, then up to `60s` max, preserving occurrence/position and skipping permanent HTTP/rate-limit errors.
- Windows bundles private 64-bit VLC 3.0.24; never silently install system VLC. Distribution requires complete corresponding source and notices for VLC and its bundled plugins/dependencies.

### Stage vs Live Stage
- **Simulated Stage** (`stageDebug` / `dev.echo.music.stage` and older Windows simulator): In-process demo peers, 3 silent fixtures + `Stage Mix`, floating Admin control, no Firebase/RTDB/account sync/updater.
- **Live Stage** (`dev.echo.music.livestage` and Windows `EchoMusicStageLive` / `:desktop:runStage`): Uses production account, discovery, and playback paths with isolated install path (`EchoMusicStageLiveDesktop`), MSI UpgradeCode (`7aa1a882-8a82-4d8f-a22c-d1f8bbf21aba`), data dir, instance lock namespace, and disabled production updater. `dev.echo.music.livestage` is registered in `echo-85da4`; pre-sync live presence and interactive Windows side-by-side install await verification.

## Accounts, sync & music sources

- **Google sign-in:** Android uses `AccountManager` + verified Google userinfo (`email` scope); Windows uses browser PKCE + DPAPI storage (provisioned builds embed only the validated Desktop OAuth client value; DPAPI overrides).
- **Spotify:** Subscription-free metadata only (public share links, Exportify CSV, account-data JSON, encrypted local account-data ZIPs via Android Keystore / Windows DPAPI). Never sync ZIPs or scrape/promise Spotify audio.
- **YouTube / Commons:** Pinned NewPipeExtractor with lazy URL resolution (stable IDs only; direct YouTube URL search supported); bounded playlist continuation up to 50,000 entries showing partial/unknown counts before import. Commons results keep license/creator attribution.
- **Settings & shortcuts:** Windows single-instance lock uses SHA-256 of normalized canonical library path. Windows `Space` / `Ctrl+Arrows` / `Ctrl+M` act on focused target without falling back to Local on stale remote targets or repeating held `Space`. Android Settings uses expandable groups (`Appearance` open by default).

## Library, offline & history invariants

- Room `v1→v2` migration is non-destructive and must be registered on every database builder.
- Listening time is monotonic playing time only. Manual offline downloads (`2 GiB`) and automatic frequent-song cache (`256 MiB`, opt-in, unmetered, 3 qualified listens) are separate non-exported foreground services/budgets; verify integrity and never back up audio/signed URLs.
- Windows program files (`%LOCALAPPDATA%\EchoMusicDesktop`) stay strictly separate from user library/DPAPI data (`%LOCALAPPDATA%\EchoMusic`). Treat the Windows updater as unverified for a release until discovery, in-app download, checksum/MSI check, interactive install, Start-menu restart, and data-hash preservation pass ([SKILL.md](../.agents/skills/echo-windows-shipping/SKILL.md)).
