# Orchestrator work log

Keep the three most recent completed work sessions only. Add a concise entry after a session is complete, including its date, what changed, executed evidence, and the next improvement. Do not copy proposed or failed checks as if they passed.

## 2026-12-08 — Private Windows VLC candidate

- Owner requested a private VLC runtime in the Windows installer. Packaging and runtime discovery are being prepared on `fix/windows-bundled-vlc`; prior releases remain unchanged.
- **Executed evidence:** Owner installed OpenJDK 21 and ran `:desktop:test` on Linux: compilation succeeded; 240 tests ran, with 2 failures and 4 skipped. Both failures stemmed from the Windows Crypt32 library being unavailable on Linux. `git diff --check` passed. The sandboxed Gradle run could not create a network socket.
- **Remaining limits:** No Windows MSI build, native playback or upgrade acceptance has passed. VideoLAN SHA-256 matches the pinned VLC binary, and the official VLC source archive is recorded; matching Windows plugin/dependency sources and notices still need verification before distribution. The owner reports playback works after installing the 0.2.11 candidate.
- **Next improvement:** Complete source/notice review, verify the 0.2.12 upgrade and data preservation, and keep future Stage installers separate from production.

## 2026-11-29 — Published Stage tracker correction

- Published v0.2.9.1 from 1497ca9: Windows 0.2.10 hides the diagnostic cache tracker outside Stage while preserving production caching and Settings. Android remains 0.2.9/code20.
- **Executed evidence:** Full desktop tests passed for the visibility fix; the focused regression passed after extraction and independent review. The owner confirmed the panel was absent in production preview, including fullscreen. MSI identity, source CRC/commit, public asset digests and updater discovery/download/cancellation passed. The installer returned 0 and the installed executable reports 0.2.10; DPAPI credential hash matched.
- **Remaining limits:** The owner reported quitting the old process, restarting from Start, and that Echo works. A new installed 0.2.10 process and production video without the tracker were observed. The library hash changed while active playback continued, so exact byte-for-byte preservation is not established. Stage visual acceptance was not repeated.
- **Next improvement:** Investigate any persistent cache preparation failures without logging private media data; verify library preservation if a non-mutating comparison becomes available.

## 2026-11-29 — Published 0.2.9 and corrected tracker scope

- Published v0.2.9 at 84301c7 after merging PR #2 at ef88295. Android is 0.2.9/code20 and Windows 0.2.9. The owner clarified that the cache tracker is Stage-only; production caching and Settings remain enabled. The unpublished Windows 0.2.10 candidate restricts tracker visibility to Stage.
- **Executed evidence:** Signed APK, MSI identity, corresponding source CRC/commit, checksums and public downloads passed. Installed 0.2.8 discovered 0.2.9, cancelled and retried its download, verified and launched its installer; installer log returned 0. The 0.2.9 installed executable was observed and library/credential hashes matched immediately after install.
- **Remaining limits:** Start-menu relaunch and installed-version UI were not independently checked. The owner reported UI and emulator acceptance completed without detailed evidence. One preparation failure appeared after restart; recovery is unknown. The tracker correction passed focused and full desktop tests and independent review. The owner confirmed the panel is absent in normal and fullscreen production preview; Stage visual acceptance was not repeated. The patch is not published.
- **Next improvement:** Review and test the tracker fix, verify it in Stage and production, then prepare an immutable follow-up release if authorized.
