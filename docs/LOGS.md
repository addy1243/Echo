# Orchestrator work log

Keep the three most recent completed work sessions only. Add a concise entry after a session is complete, including its date, what changed, executed evidence, and the next improvement. Do not copy proposed or failed checks as if they passed.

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

## 2026-11-28 — Windows cache settings defaults and order

- Moved Media cache and Screensaver below the Behavior controls in Windows Settings. New or legacy profiles without cache choices default to media preparation on and Audio only; explicit saved choices remain unchanged.
- **Executed evidence:** Full desktop unit suite passed, including preference defaults, saved-choice and failed-write tests. Independent review checked startup ordering and found no confirmed regression; no visual acceptance was run.
- **Remaining limits:** Actual Windows Settings layout and cache behavior with the new defaults still need owner verification. No release or merge to main.
- **Next improvement:** Open a fresh isolated production preview for the owner to check the layout and defaults, then continue native release acceptance.
