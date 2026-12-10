# Next session handoff — 2026-12-10

Start here. Read only the targeted section of [IMP.md](IMP.md), [ARCHITECTURE.md](ARCHITECTURE.md), or [SKILL.md](../.agents/skills/echo-windows-shipping/SKILL.md) if you touch that subsystem.

## Current State
- **Branch / PR:** Local `fix/device-startup-pr3` (`397b110`) matches `origin/fix/windows-bundled-vlc` (`522c9a4`, draft [PR #3](https://github.com/addy1243/Echo/pull/3)) in tree, plus uncommitted Android Live Stage, Firebase session/idle-startup, Option A release migration (`0.2.11/code21`, `dev.echo.music.v2`), unit test, and doc changes. Target: Android `0.2.11/code21` release migration first, then VLC 3.0.24 & Windows `0.2.11`.
- **Android Production Release Prep (Option A — Ready to Commit & Package):** [app/build.gradle.kts](../app/build.gradle.kts) defaults to `0.2.11` / `code21` with `applicationIdSuffix = ".v2"` on `release` (`dev.echo.music.v2`) while keeping `liveStage` at `dev.echo.music.livestage`. Dedicated PKCS12 release keystore created outside Git (`SHA-1: 6A:56:73:65:18:C5:80:0C:73:DC:08:B3:F9:FA:6B:62:E0:A8:97:A2`, `SHA-256: 10:84:ED:CE:9F:2E:C8:6C:98:2F:25:6D:65:1A:D4:BA:30:5F:22:F0:AD:49:8A:7B:3E:B6:B5:CE:7B:45:3A:AE`). All 4 secrets (`ECHO_RELEASE_KEYSTORE_BASE64`, `ECHO_RELEASE_KEY_ALIAS`, `ECHO_RELEASE_STORE_PASSWORD`, `ECHO_RELEASE_KEY_PASSWORD`) are uploaded in `addy1243/Echo` GitHub Secrets, and `dev.echo.music.v2` (`1:886330954520:android:6386b332a7932f44a5046d`, OAuth `886330954520-otsfq8o9n4mp5f6bu1r496a9usr8li2b.apps.googleusercontent.com`) is registered in `echo-85da4` alongside `dev.echo.music`. Signed `:app:assembleRelease`, `:app:lintRelease`, `:core:test`, `:data:test`, `:playback:testDebugUnitTest`, `:app:testDebugUnitTest`, and `:app:assembleLiveStage` all passed.
- **Secrets Policy:** Any created signing key, credential, or sensitive secret must be added to GitHub repository secrets (never committed, logged, or placed in docs).

## Open Tasks
1. **Android `0.2.11/code21` Release Packaging & Verification (immediate):**
   - Commit the reviewed tree (`fix/device-startup-pr3` / PR #3) after owner review, then run Android-only `scripts/package_corresponding_source.py` on the clean committed ref to produce `EchoMusic-21-source.zip` alongside `EchoMusic-21.apk` (do **not** publish without explicit owner authorization).
   - Verify Google sign-in and pre-sync paired presence on `dev.echo.music.v2` (`0.2.11/code21`) before uninstalling `dev.echo.music` (`0.2.9/code20`).
2. **Optional Emulator Verification (`liveStage` built & installed on `emulator-5554`):**
   - `IdleConnectedStartupTest` (`-e echoIdleServiceFixture true`), `LiveStageUpdaterTest`, and `ConnectedPlayerUiTest` were deferred in favor of Android release prep.
3. **VLC 3.0.24 & Windows `0.2.11` (deferred until after Android release):**
   - Audit the 360 plugin DLLs + 2 `libbluray` JARs in `licenses/desktop-runtime/vlc-3.0.24-windows-plugins.json`, complete notices/sources (`licenses/desktop-runtime/`), resolve `require_reviewed_native_sources` in `scripts/package_corresponding_source.py`, and verify interactive Windows MSI install/upgrade + pre-sync live presence.
