# Next session handoff — 2026-12-12

Start here. Read only the targeted section of [IMP.md](IMP.md), [ARCHITECTURE.md](ARCHITECTURE.md), or [SKILL.md](../.agents/skills/echo-windows-shipping/SKILL.md) if you touch that subsystem.

## Current State
- [Live Stage 0.2.14](https://github.com/addy1243/Echo/actions/runs/48995043744) includes the video recovery fix on `fix/desktop-video-open`. Artifact expires December 19. Confirm affected recording on Windows. Earlier production candidate predates this fix.
- PRs #5, #3 and #6 merged. Playback changes on `fix/continuous-desktop-audio` are separate from main. Build commit `6e0ad9e` adds only candidate workflow triggers and a Stage version override. [Stage 0.2.13](https://github.com/addy1243/Echo/actions/runs/48943000364) uses isolated storage. [Windows 0.2.11](https://github.com/addy1243/Echo/actions/runs/48943000390) uses the production upgrade identity. Both are unpublished.
- Test repeated Show Video, return to artwork, screensaver, pause/seek and skip during loading on Stage. Confirm uninterrupted audio and lip sync. Keep the source packager gate until exact VLC dependency mapping and notices are reviewed. Verify interactive production upgrade, preserved data and fresh-profile sign-in.
- **Branch / Release:** `fix/device-startup-pr3` carries `v0.2.11` (`85b68af`, published at [v0.2.11](https://github.com/addy1243/Echo/releases/tag/v0.2.11) with Android `0.2.11/code21` `dev.echo.music.v2` + Android-only `EchoMusic-21-source.zip` + mirrored Windows `0.2.10` from `v0.2.9.1`). Release record: [docs/releases/0.2.11.md](releases/0.2.11.md).
- **Android Release Keystore & CI Signing:** Dedicated PKCS12 keystore (`SHA-1: 6A:56:73:65:18:C5:80:0C:73:DC:08:B3:F9:FA:6B:62:E0:A8:97:A2`) is stored in `addy1243/Echo` GitHub Secrets (`ECHO_RELEASE_KEYSTORE_BASE64`, `ECHO_RELEASE_KEY_ALIAS`, `ECHO_RELEASE_STORE_PASSWORD`, `ECHO_RELEASE_KEY_PASSWORD`). Because GitHub Secrets are write-only (cannot be viewed/downloaded back in UI or `gh`), future builds without a local keystore use `.github/workflows/android-release.yml` (`workflow_dispatch`) to sign and verify `EchoMusic-<versionCode>.apk` directly on GitHub Actions. `dev.echo.music.v2` (`1:886330954520:android:6386b332a7932f44a5046d`) is registered in `echo-85da4`.
- **Secrets Policy:** Any created signing key, credential, or sensitive secret must be added to GitHub repository secrets (never committed, logged, or placed in docs).

## Open Tasks
1. **Android `0.2.11/code21` Device Migration & Verification:**
   - Install `EchoMusic-21.apk` (`dev.echo.music.v2`) directly side-by-side (`0.2.9` in-app updater rejects `dev.echo.music.v2` by design), verify Google sign-in, library sync, and pre-sync paired presence before uninstalling `dev.echo.music` (`0.2.9/code20`).
2. **Optional Emulator Verification (`liveStage` on `emulator-5554`):**
   - `IdleConnectedStartupTest` (`-e echoIdleServiceFixture true`), `LiveStageUpdaterTest`, and `ConnectedPlayerUiTest` remain optional follow-up checks.
3. **VLC 3.0.24 & Windows `0.2.11`:**
   - Audit the 360 plugin DLLs + 2 `libbluray` JARs in `licenses/desktop-runtime/vlc-3.0.24-windows-plugins.json`, complete notices/sources (`licenses/desktop-runtime/`), resolve `require_reviewed_native_sources` in `scripts/package_corresponding_source.py`, and verify interactive Windows MSI install/upgrade + pre-sync live presence.
