---
name: echo-windows-shipping
description: Build, verify, and ship Echo releases with complete Windows laptop update and installer acceptance. Use before release versioning, packaging, GitHub assets, or Windows updater changes.
---

# Echo release and Windows shipping

A release is complete only when exact committed source, packages, public assets, interactive Windows installer, Start-menu relaunch, and preserved user data are verified. Never infer permission to publish or touch physical devices without explicit owner approval.

## Baseline & Rules
- **Published:** Android `0.2.9/code20`, Windows `0.2.10` (`v0.2.9.1`). Prior tags/assets are immutable; active Windows candidate is `0.2.11`.
- **Connected presence:** Signed-in presence is published; PR #3 updates Android to exchange/refresh its Firebase Auth session on Google sign-in and start connected playback on controller connection without uploading library data (pre-sync paired verification open). Keep session/account guards intact.
- **Safety:** Never blanket-stage a mixed checkout, weaken HTTPS/host/size/SHA-256/signer/MSI checks, silently install, uninstall, clear data, or embed GitHub credentials. Whenever any signing key, credential, or sensitive secret is created, add it to GitHub repository secrets (never commit or log values). Android defaults to emulator-only; Windows install is per-user interactive.

## 1. Freeze Source & Bump Versions
1. Inspect `git status` and full diff; commit exact reviewed source + notices before packaging (`package_corresponding_source.py` requires a clean committed ref).
2. **Android:** `0.2.11/code21` (`dev.echo.music.v2`, Option A separate install) in `app/build.gradle.kts`; asset name `EchoMusic-<versionCode>.apk`. Signed via `ECHO_RELEASE_KEYSTORE` / `ECHO_RELEASE_KEY_ALIAS` / `ECHO_RELEASE_STORE_PASSWORD` / `ECHO_RELEASE_KEY_PASSWORD` (stored in GitHub Secrets `ECHO_RELEASE_KEYSTORE_BASE64`, `ECHO_RELEASE_KEY_ALIAS`, `ECHO_RELEASE_STORE_PASSWORD`, `ECHO_RELEASE_KEY_PASSWORD`; never use Stage/debug keys). Because GitHub Secrets are write-only (cannot be viewed or downloaded in the UI or via `gh`), dispatch `.github/workflows/android-release.yml` on GitHub Actions to build and sign future APKs without relying on a local keystore file. `dev.echo.music` OAuth client stays intact in `echo-85da4`, and `dev.echo.music.v2` (`1:886330954520:android:6386b332a7932f44a5046d`, SHA-1 `6A:56:73:...`) is registered.
3. **Windows:** Set the desktop version in `desktop/src/main/resources/echo-desktop-version.txt`. Gradle, the packaged updater, and all Windows verification workflows use that same value. Dispatch production verification manually on the exact reviewed candidate ref. Keep MSI identity: ProductName `EchoMusic`, x64, UpgradeCode `{A810BA6C-3581-4E29-A09D-F344CA0230AD}`, install dir `%LOCALAPPDATA%\EchoMusicDesktop`, data dir `%LOCALAPPDATA%\EchoMusic` (MSI max major/minor 255, patch 65535).

## 2. Build, Inspect & Source Package
Use Gradle wrapper, Android SDK 36, and GPL Temurin JDK `21.0.12.1+1` (`jpackage`; JBR lacks `jpackage`).
- Tests: `.\gradlew.bat :core:test :data:test :playback:testDebugUnitTest :app:testDebugUnitTest :desktop:test`
- Android: `.\gradlew.bat :app:assembleRelease :app:lintRelease`
- Windows MSI: `.\gradlew.bat :desktop:createDistributable :desktop:packageMsi "-PdesktopJavaHome=<Temurin JDK 21 path>"`
- MSI check: `.\gradlew.bat :desktop:msiCheck "-PechoMsiPath=<MSI path>" "-PechoMsiVersion=<version>"`
- Verify APK package/version/signer, MSI identity/dir separation, Temurin/VLC notices, and run `scripts/package_corresponding_source.py` on the committed ref (currently gated by VLC 3.0.24 review).

## 3. Publish & Verify Public Assets (Owner Authorization Required)
- Upload exact APK/MSI/source/SHA256SUMS under a new monotonically newer release; verify URLs, byte sizes, and SHA-256. Keep Windows MSI within first 100 releases.
- Public check: `.\gradlew.bat :desktop:publishedWindowsUpdateCheck -PechoPublishedWindowsBaseline=<old version>`

## 4. Real Windows Laptop Updater Acceptance
Verify running binary is `%LOCALAPPDATA%\EchoMusicDesktop\EchoMusic.exe` (not a portable image):
1. Record installed version + SHA-256 of library and DPAPI credential files (hashes only).
2. **App updates → Check for updates** selects new Windows version even if a newer Android-only release exists.
3. In-app download passes progress, cancellation, exact bytes, SHA-256, and MSI identity.
4. Interactive **Install** captures verbose MSI log and exit code `0`.
5. Close old process, relaunch via Start-menu shortcut, verify process path + **App updates → Installed version**.
6. Re-hash library and DPAPI credentials to confirm preservation.

## 5. Failure Diagnosis (Without Weakening Checks)
- **Socket timeout:** Log safe exception/stage; compare discovery, direct asset URL, `publishedWindowsUpdateCheck`, and in-app download on same network.
- **MSI 1305/2203 (`STG_E_FILENOTFOUND`):** Capture verbose log + source path; check file existence, digest, and ACLs without secrets; test verified-copy fallback end-to-end rather than assuming unit tests prove Windows Installer readability.
- Report each gate separately (`passed` / `failed` / `not run` / `blocked`).
