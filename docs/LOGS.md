# Orchestrator work log

Keep the **three latest** completed sessions only (concise bullets: Changed, Verified, Next).

## 2026-12-16 — Windows 0.2.12 production verification
- **Changed** — [Windows 0.2.12](releases/0.2.12.md) advances beyond installed 0.2.11 builds. Android stays at code 21.
- **Verified** — Desktop tests, MSI identity, VLC 3.0.24 modules, notices and source checks passed. The released 0.2.11 updater discovered, downloaded and validated the MSI.
- **Next** — Check the interactive upgrade and preserved data on a physical Windows device.

## 2026-12-13 — Combined 0.2.11 release
- **Changed** — [Latest](https://github.com/addy1243/Echo/releases/tag/v0.2.11.2) now pairs the existing Android code 21 and Windows 0.2.11 binaries with both source archives.
- **Verified** — [Public checks](https://github.com/addy1243/Echo/actions/runs/49033902914) matched both feeds, all five files and the original installer hashes. Windows detected and verified 0.2.11 from a 0.2.10 baseline.
- **Next** — Confirm the reporting device’s installed version. An equal version is skipped by design.

## 2026-12-13 — Windows production source review
- **Changed** — Bundled VLC notices and added pinned checks for source inputs and runtime inventory.
- **Verified** — Matched 362 debug links and validated 108 contrib source inputs. Published [Windows 0.2.11](releases/0.2.11.1.md) after desktop tests and MSI validation. All public assets matched. The 0.2.10 baseline discovered and validated the public installer.
- **Next** — Verify physical Windows upgrade.
