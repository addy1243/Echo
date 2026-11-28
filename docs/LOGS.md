# Orchestrator work log

Keep the three most recent completed work sessions only. Add a concise entry after a session is complete, including its date, what changed, executed evidence, and the next improvement. Do not copy proposed or failed checks as if they passed.

## 2026-11-29 — Published 0.2.9 and corrected tracker scope

- Published v0.2.9 at 84301c7 after merging PR #2 at ef88295. Android is 0.2.9/code20 and Windows 0.2.9. The owner clarified that the cache tracker is Stage-only; production caching and Settings remain enabled. The unpublished Windows 0.2.10 candidate restricts tracker visibility to Stage.
- **Executed evidence:** Signed APK, MSI identity, corresponding source CRC/commit, checksums and public downloads passed. Installed 0.2.8 discovered 0.2.9, cancelled and retried its download, verified and launched its installer; installer log returned 0. The 0.2.9 installed executable was observed and library/credential hashes matched immediately after install.
- **Remaining limits:** Start-menu relaunch and installed-version UI were not independently checked. The owner reported UI and emulator acceptance completed without detailed evidence. One preparation failure appeared after restart; recovery is unknown. The tracker correction has passed focused and full desktop tests and independent review, but visual acceptance is pending and it is not published.
- **Next improvement:** Review and test the tracker fix, verify it in Stage and production, then prepare an immutable follow-up release if authorized.

## 2026-11-29 — 0.2.9 candidate preparation

- PR #2 was merged as ef88295 after the owner reported Windows and Android acceptance completed. Set candidate Android 0.2.9/code20 and Windows 0.2.9; earlier releases and assets remain unchanged.
- **Executed evidence:** PR data debug/release suites, core, desktop, Android app/playback unit tests, Android release lint and assembly, test APK assembly and independent code review passed. The owner-reported acceptance was not independently observed in this session.
- **Remaining limits:** This is an unpublished candidate. Exact release packages, corresponding source, public asset checks, interactive updater installation, restart and data preservation have not yet been verified.
- **Next improvement:** Build and verify from the committed release source, publish only after the required gates, and record the actual installed updater result.

## 2026-11-29 — Production release review and fixes

- Reviewed PR #2 at dc2b944 against main 5519096 and confirmed published 0.2.7.1 is an ancestor. The owner reports the previously listed Windows and Android acceptance scenarios are done; individual results were not independently recorded in this session.
- Fixed release lint Media3 opt-ins in Dream and Cinema and restored the stable Library settings test tag. Independent review found no regression in these changes. Desktop, playback and app unit suites, Android release assembly, and release lint passed; full data debug and release unit suites passed; the Android test APK assembled. Earlier combined Gradle runs encountered generated-file races; sequential reruns passed.
- **Remaining limits:** Checks on the final committed candidate remain outstanding. No PR merge or new release has occurred; updater discovery, interactive install/restart and preservation still require verification after publication.
- **Next improvement:** Finish the data run, validate and review the final PR head, then complete the authorized release and installed updater checks without changing production services or existing user data.
