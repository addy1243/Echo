# Google accounts and Firebase library sync

Google sign-in is optional; local playback, imports, offline audio, and history work without it. Login and Firestore library-upload consent stay separate.

## Authentication & Project (`echo-85da4`)
- **Project:** `echo-85da4`, number `886330954520`.
- **Android production legacy (`dev.echo.music`, `0.2.9/code20`):** `AccountManager` + Google `userinfo.email` verification (no proprietary Google identity SDK). Client `886330954520-37dt7c9ipgu32i04hkfcrk16cru03160.apps.googleusercontent.com`, signing SHA-1 `19:76:9A:84:6D:ED:1F:EF:93:6E:48:42:3B:3E:D8:4A:24:14:B9:CA` (keep intact for `0.2.9` library export/sync migration).
- **Android production migration (`dev.echo.music.v2`, `0.2.11/code21`):** Uses the same `echo-85da4` project; registered Firebase Android app `1:886330954520:android:6386b332a7932f44a5046d`, OAuth client `886330954520-otsfq8o9n4mp5f6bu1r496a9usr8li2b.apps.googleusercontent.com`, release keystore SHA-1 `6A:56:73:65:18:C5:80:0C:73:DC:08:B3:F9:FA:6B:62:E0:A8:97:A2`, and SHA-256 `10:84:ED:CE:9F:2E:C8:6C:98:2F:25:6D:65:1A:D4:BA:30:5F:22:F0:AD:49:8A:7B:3E:B6:B5:CE:7B:45:3A:AE`. The signing key and passwords are stored in `addy1243/Echo` GitHub Secrets (`ECHO_RELEASE_KEYSTORE_BASE64`, `ECHO_RELEASE_KEY_ALIAS`, `ECHO_RELEASE_STORE_PASSWORD`, `ECHO_RELEASE_KEY_PASSWORD`); GitHub Secrets are write-only (not readable from UI or `gh`), so future builds without a local keystore use `.github/workflows/android-release.yml` (`workflow_dispatch`).
- **Desktop (`EchoMusic`):** System-browser PKCE loopback + DPAPI storage ([DESKTOP_ACCOUNTS.md](DESKTOP_ACCOUNTS.md)).
- Never alter production clients or request passwords, tokens, or private keys in chat.

## Live Stage Sign-In (`dev.echo.music.livestage`)
- Uses production Google/Firebase account and discovery paths with isolated app data and `emulator-test-only.keystore`.
- Registered Firebase Android app `1:886330954520:android:6ca07226688bcfc9a5046d` in `echo-85da4` with SHA-1 `68:1E:B9:61:02:6E:CA:31:D0:D1:F6:05:23:C7:6A:F0:6C:7C:B5:17` and OAuth client `886330954520-le1ub1vsbrbva97t7qc226i1icacb8mc.apps.googleusercontent.com`.
- Owner confirmed live Google sign-in succeeded on Windows and Android Live Stage, and devices appeared live after enabling Firebase sync.
- Android now exchanges/refreshes its Firebase Auth session on Google sign-in (`FirebaseAccountSync.connectSession` / `resolveFirebaseSession`) and starts connected playback when `MediaController` connects without uploading Firestore library data (pre-sync paired presence awaits verification).

## Sync Behavior, Privacy & Troubleshooting
- Manual sync pulls and pushes; automatic foreground sync runs ~1/min when enabled. First upload requires explicit consent. Sign-out keeps local data.
- One bounded gzip-base64 Firestore document per UID stores playlists (order + duplicates), saved metadata, favorites/unlikes, playlist delete markers, and bounded history (`90 days` / `5,000 events` + clear revision). Audio, downloads, credentials, local paths, and signed URLs are excluded.
- Concurrency uses document `updateTime` preconditions, three-way merge with conflict copies, and atomic local Room/DPAPI apply. Credentials use Android Keystore (`SecureCredentials`) or Windows DPAPI; owner-only rules are documented in [FIREBASE.md](FIREBASE.md).
- On auth errors check `echo-85da4 → Google Auth Platform → Clients/Audience`, package/SHA-1 match, and Firestore/RTDB rules without wiping data.
