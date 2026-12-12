# Orchestrator work log

Keep the **three latest** completed sessions only (concise bullets: Changed, Verified, Next).

## 2026-12-12 — Desktop video open recovery
- **Changed** — Retry eligible VLC video open failures once using fresh same-recording streams and a new silent video player. Keep audio running and remember successful recovery for the playback generation.
- **Verified** — 71 focused tests passed. The local suite passed 254 of 266 with ten socket and two Windows encryption failures. [Live Stage 0.2.14](https://github.com/addy1243/Echo/actions/runs/48995043744) passed Windows desktop tests, packaging and installer checks. The supplied short link resolved to the expected ID. Live stream extraction was unavailable locally.
- **Next** — Retest the affected recording on Windows from its playlist and direct link, including a second Show Video attempt and a skip while loading. Keep production unpublished.

## 2026-12-12 — Continuous audio and Windows candidate
- **Changed** — The owner heard a short stutter with Stage 0.2.12. Keep the original audio player through all display changes. Run video with audio disabled, correct video drift and drop stale video on queue restoration.
- **Verified** — 59 focused tests passed locally. The wider run passed 252 of 264 with ten socket and two Crypt32 failures on Linux. Windows desktop tests passed. [Stage 0.2.13](https://github.com/addy1243/Echo/actions/runs/48943000364) and [Windows 0.2.11 candidate](https://github.com/addy1243/Echo/actions/runs/48943000390) passed installer checks on commit `6e0ad9e`. Both artifacts expire December 19. Verified the pinned VLC ZIP and 362 plugin files against the inventory. Notice and source packager self-tests passed.
- **Next** — Confirm audible continuity on Windows. Complete the VLC dependency source and notice review, fresh-profile sign-in and interactive upgrade with library preservation before publication.

## 2026-12-12 — Windows Live Stage 0.2.12 test installer
- **Changed** — Reused the Live Stage workflow on a dedicated branch with a Stage-only version bump. The second build adds the MSI hash to the workflow summary. Production remains unchanged.
- **Verified** — 58 focused tests and both packaging self-tests passed. [Run 48940386253](https://github.com/addy1243/Echo/actions/runs/48940386253) verified x64 identity, install directory, launcher, sign-in provisioning and VLC. Artifact 16601914161 matches commit `4bb96f6` and expires December 19.
- **Next** — Test interactive Stage upgrade, cold start, artwork, rapid skips and video switching on Windows. No native playback test or production release performed.
