# Orchestrator work log

Keep the three most recent completed work sessions only. Add a concise entry after a session is complete, including its date, what changed, executed evidence, and the next improvement. Do not copy proposed or failed checks as if they passed.

## 2026-11-30 — Android updater release-list discovery

- Android 0.2.7.1 checked only the latest release and missed the Android APK when v0.2.9.1 was Windows-only. With owner authorization, added the identical signed v0.2.9 APK and a separate checksum to v0.2.9.1 without replacing assets. A source fix for discovery across releases is in progress.
- **Executed evidence:** Public latest-release APK metadata and downloaded SHA-256 match the published v0.2.9 APK; the owner reported Android 0.2.7.1 now shows an update. The full Android app unit suite and release lint passed, including JVM release-list and foreground-cooldown regressions; Android instrumentation tests compiled. Independent review covered updater selection, lifecycle, and validation.
- **Remaining limits:** The source fix is unpublished. A newly created dedicated emulator could not boot because the system image required more free disk space; instrumentation, emulator discovery/download, and installer handoff were not run. The owner’s phone was not accessed.
- **Next improvement:** Verify foreground and release-list discovery on a dedicated emulator, decide whether to add opt-in update notifications, and ship only when explicitly authorized.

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
