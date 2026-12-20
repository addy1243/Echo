# Orchestrator work log

Keep the **three latest** completed sessions only (concise bullets: Changed, Verified, Next).

## 2026-12-20 — Android playback recovery
- **Changed** — Retry interrupted YouTube streams in place, refresh stale sources after route changes and show recovery status without overriding pause or connected playback.
- **Verified** — Stage app and test APKs built, app signature verified and app, playback and provider JVM tests passed both independently and with #8 at `5e87491`. Earlier API 35 emulator runs resumed live playback after screen-off route loss in both Wi-Fi and simulated mobile directions without another Play.
- **Next** — Check extended Doze and throttled startup. No physical carrier handoff verified.

## 2026-12-16 — Windows 0.2.12 production verification
- **Changed** — [Windows 0.2.12](releases/0.2.12.md) advances beyond installed 0.2.11 builds. Android stays at code 21.
- **Verified** — Desktop tests, MSI identity, VLC 3.0.24 modules, notices and source checks passed. The released 0.2.11 updater discovered, downloaded and validated the MSI.
- **Next** — Check the interactive upgrade and preserved data on a physical Windows device.

## 2026-12-13 — Combined 0.2.11 release
- **Changed** — [Latest](https://github.com/addy1243/Echo/releases/tag/v0.2.11.2) now pairs the existing Android code 21 and Windows 0.2.11 binaries with both source archives.
- **Verified** — [Public checks](https://github.com/addy1243/Echo/actions/runs/49033902914) matched both feeds, all five files and the original installer hashes. Windows detected and verified 0.2.11 from a 0.2.10 baseline.
- **Next** — Confirm the reporting device’s installed version. An equal version is skipped by design.
