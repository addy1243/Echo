# Orchestrator work log

Keep the **three latest** completed sessions only (concise bullets: Changed, Verified, Next).

## 2026-12-13 — Combined 0.2.11 release
- **Changed** — [Latest](https://github.com/addy1243/Echo/releases/tag/v0.2.11.2) now pairs the existing Android code 21 and Windows 0.2.11 binaries with both source archives.
- **Verified** — [Public checks](https://github.com/addy1243/Echo/actions/runs/49033902914) matched both feeds, all five files and the original installer hashes. Windows detected and verified 0.2.11 from a 0.2.10 baseline.
- **Next** — Confirm the reporting device’s installed version. An equal version is skipped by design.

## 2026-12-13 — Windows production source review
- **Changed** — Bundled VLC notices and added pinned checks for source inputs and runtime inventory.
- **Verified** — Matched 362 debug links and validated 108 contrib source inputs. Published [Windows 0.2.11](releases/0.2.11.1.md) after desktop tests and MSI validation. All public assets matched. The 0.2.10 baseline discovered and validated the public installer.
- **Next** — Verify physical Windows upgrade.

## 2026-12-12 — Desktop video open recovery
- **Changed** — Retry eligible VLC video open failures once using fresh same-recording streams and a new silent video player. Keep audio running and remember successful recovery for the playback generation.
- **Verified** — 71 focused tests passed. The local suite passed 254 of 266 with ten socket and two Windows encryption failures. [Live Stage 0.2.14](https://github.com/addy1243/Echo/actions/runs/48995043744) passed Windows desktop tests, packaging and installer checks. The supplied short link resolved to the expected ID. Live stream extraction was unavailable locally.
- **Next** — Retest the affected recording on Windows from its playlist and direct link, including a second Show Video attempt and a skip while loading. Keep production unpublished.
