# Orchestrator work log

Keep the **three latest** completed sessions only (concise bullets: Changed, Verified, Next).

## 2026-12-21 — Combined 0.2.13 release preparation
- **Changed** — Isolated the release from mixed worktrees, updated Android to code 22 and Windows to 0.2.13, and included native Windows core tests and both corresponding source packages in production verification.
- **Verified** — Prior Latest v0.2.12 and main b040212 checked. Notice and source packager self-tests, core tests and all 17 relay/contract checks passed locally with the release source list.
- **Verification follow-up** — Both workflows targeted `ff15e52`. Windows run 50830245846 passed including MSI identity, VLC and sources. Android run 50830234229 stopped on the shared activation timing test; locally reproduced line 464 then passed unchanged standalone and full data suite with one worker. Retry dispatched without relaxing checks. Worker `0fffff1f-f581-4dd8-9e1b-8d575513125e` at 100% includes both new source names; TLS and binding metadata verified.
- **Correction** — The retry failed in the release variant of the same test. Both fake players defaulted to legacy activation despite the shared deadline assertion. Advertised Sync on those two fixtures only; the focused debug and release tests passed with the original 300 ms bound. No runtime changes.
- **CI follow-up** — Windows passed on `af6812c`. Android tests, build and lint passed; apksigner verified one v2 signer with the pinned certificate but its new `V2 Signer:` label broke the legacy grep before upload. Require one signer and exactly one matching digest under either label, and consume all badging output under pipefail.
- **Next** — Rebuild both workflows from the corrected commit, verify downloaded packages, live issue refresh, paired presence and native acceptance before publishing. Preserve previous releases.

## 2026-12-21 — Dual-schema Worker rollout and isolated process checks
- **Changed** — Deployed the authorized compatible Worker, including a fixed Stage synthetic label. Added a three-process queue ownership/revocation test. No app release, billing change or production client enablement.
- **Verified** — Worker `8744aaf9-ba02-41d0-a11a-d3ea8becd8f5` at 100%, REPORTS, secret name and redirect flag confirmed. One synthetic Android v2 POST (-90003) returned 202 with verified TLS, no redirect. Issue #11 still had two examples during cooldown. Core including separate JVMs passed on Linux; all 17 Worker/contract tests passed including mocked PATCH after 24 hours.
- **Next** — Read-only verification scheduled Dec 22 at 19:19 IST. Do not resend. Test on native Windows and compare generated source allowlists from the final tracked client tree before shipping.

## 2026-12-21 — Stage build device verification and scheduled grouping
- **Changed** — Extracted the shared Android hardware reader and exercised it in `StageDiagnosticsTest` using a disposable queue, no network client and no global uploader. Left the existing AVD unchanged after detecting a signer mismatch.
- **Verified** — Stage and test APKs built, Stage unit tests and release Kotlin compilation passed. Fresh scratch API 35 emulator initially timed out during startup (ANR); unchanged build passed awake and asleep with and without battery exemption while asleep. Restored original exemption and wakefulness, checked UIDs. All 16 relay/contract tests passed. GitHub readback found exactly one [#11](https://github.com/addy1243/Echo/issues/11) containing both synthetic codes (-90001, -90002); no production endpoint variable.
- **Next** — Verify issue refresh and compatible relay deployment before approving client rollout. No physical device, production release or new public submission in this phase.
