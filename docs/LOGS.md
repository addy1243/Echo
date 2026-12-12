# Orchestrator work log

Keep the **three latest** completed sessions only (concise bullets: Changed, Verified, Next).

## 2026-12-12 — Merge pending changes and improve desktop playback
- **Changed** — Reconciled duplicate Windows history, merged #5 into #3 and merged #3 and #6 into main. On `fix/desktop-playback`, warm VLC, reuse validated in-flight sources and fresh video selections, stage mode changes while audio continues, and progressively load same-recording artwork.
- **Verified** — GitHub reported all three merged and the main tree matched #6. Notice and source package self-tests passed. Compiled core, desktop and selected shared Kotlin sources directly with cached dependencies. All 56 focused tests passed. The wider run passed 251 of 263 tests. Ten need socket access and two require Windows Crypt32. Gradle could not determine a wildcard IP in this environment.
- **Next** — Measure cold start and mode handoff on packaged Windows, check fast skips and artwork on constrained networks, and rerun socket and Windows tests. No release was published.

## 2026-12-10 — Remove obsolete status documentation
- **Changed:** Removed the obsolete task ledger, condensed historical integration and release status, and corrected current release guidance. Historical evidence remains in Git history.
- **Verified:** Checked local Markdown links and the documentation diff.
- **Next:** Follow the current handoff for device migration and Windows release work.

## 2026-12-10 — Publish v0.2.11 (Android 0.2.11/code21 dev.echo.music.v2 + mirrored Windows 0.2.10)
- **Changed:** Committed reviewed changes on `fix/device-startup-pr3` at `85b68af`, packaged signed `EchoMusic-21.apk` and Android-only `EchoMusic-21-source.zip`, pushed `fix/device-startup-pr3` and tag `v0.2.11`, and published [v0.2.11](https://github.com/addy1243/Echo/releases/tag/v0.2.11) (`--latest`) with `EchoMusic-21.apk`, `EchoMusic-21-source.zip`, mirrored Windows `0.2.10` (`EchoMusic-Windows-x64-0.2.10.msi` + `EchoMusic-source-0.2.9.1.zip` from `v0.2.9.1`), and `SHA256SUMS`. Recorded `0.2.9` (`dev.echo.music`) direct side-by-side install guidance in the release notes after confirming `0.2.9`'s in-app updater rejects `dev.echo.music.v2` (`"This APK is not Echo Music"`). Added [0.2.11.md](releases/0.2.11.md) and updated `AGENTS.md`, `CHANGELOG.md`, `docs/IMP.md`, `docs/LOGS.md`, and `docs/NEXT_SESSION_HANDOFF.md`.
- **Verified:** `:app:lintRelease`, `apksigner` (`SHA-1: 6a567365...`), `aapt2` (`dev.echo.music.v2`, `versionCode='21'`, `versionName='0.2.11'`), `scripts/generate_notices.py --self-test`, `scripts/package_corresponding_source.py --self-test`, and 135/135 Android runtime dependency hashes passed. Unit suites on `85b68af`: `:core:test` (6/6), `:playback:testDebugUnitTest` (29/29), `:data:testReleaseUnitTest` (124/124), `:app:testDebugUnitTest` (52/52) passed; `:data:testDebugUnitTest` hit a 300 ms schedule-delta timing assertion in `ConnectedPlaybackV2ClientTest.kt:464` under full-suite load and passed standalone. Live GitHub `/releases/latest` + HTTP `HEAD` 200 verified all 5 assets/digests; `:desktop:publishedWindowsUpdateCheck` verified `0.2.10` discovery from `0.2.9` (`0.2.11` check-only reported no newer Windows release).
- **Next:** Install `EchoMusic-21.apk` directly on device, verify Google sign-in + library sync + pre-sync paired presence before uninstalling `0.2.9`, then audit VLC 3.0.24 plugin sources/notices for Windows `0.2.11`.
