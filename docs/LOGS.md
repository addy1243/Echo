# Orchestrator work log

Keep the three most recent completed work sessions only. Add a concise entry after a session is complete, including its date, what changed, executed evidence, and the next improvement. Do not copy proposed or failed checks as if they passed.

## 2026-11-23 — Stage five-song buffer candidate

- Added a Stage-only temporary media cache and five-position queue window, with duplicate positions retained, two ahead prioritized, one download at a time, 100 MiB maximum and 128 KiB/s transfer pacing. Foreground extraction cancels speculative network calls; active cached files remain leased for VLC. Production has no cache injected. The owner accepted the personal-use terms risk; this does not establish provider authorization.
- **Executed evidence:** Focused desktop playback, routing, Stage simulation and cache tests passed; focused provider/downloader tests passed. A native VLC check with generated WAV, dummy audio output and a disabled synthetic origin played the cached bytes after one fixture request. Independent reviews examined cancellation, queue and file leases.
- **Remaining limits:** The full Stage UI, actual YouTube playback, a real network outage, audible continuity, CPU-bound extractor preemption and device/network bandwidth behavior are unverified. The fixture test is not end-to-end Stage routing. A crash can leave temporary cache files behind; the 100 MiB bound is per running cache, not a cross-crash disk quota. Android does not use this buffer. YouTube terms restrict caching; personal use is not provider permission.
- **Next improvement:** Run an isolated interactive Stage acceptance with an authorized source and controlled network failure; verify playback transitions, rapid edits and cache cleanup under native VLC before considering broader use.

## 2026-11-23 — Stage playback resilience groundwork

- Created `codex/stage-playback-resilience` from freshly fetched main `5519096` in a separate worktree. Added experimental native Stage routing and a bounded Stage retry option while retaining production defaults. Investigated queue, extractor locking, source expiry and audiovisual caching restrictions; no five-occurrence preparation or audiovisual cache was added.
- **Executed evidence:** Focused desktop playback, routing and Stage simulator tests passed. Independent review identified and prompted fixes for cancelled-load resume and error-retry ordering. Source inspection found a shared extractor mutex and a streaming proxy without an Echo-owned byte cache. The generic extraction message is shared provider error text; the prior screenshot does not identify audio versus video failure.
- **Remaining limits:** Native Stage audio and target transitions, injected network and player failures, byte reuse, outage survival, optional video fallback, Retry-After, full failure classification and five-occurrence preparation remain unverified or unimplemented. Main does not contain the prior checkout’s Cinema implementation. YouTube audiovisual caching requires provider permission and applicable terms review. No release or physical Android device work was performed.
- **Next improvement:** Validate Stage transitions with native VLC and isolated test data, design foreground-priority extraction and occurrence-aware preparation, then test injected failures and provider-authorized media buffering before sharing policy with Android.

## 2026-11-12 — Published 0.2.7 and recorded acceptance limits

- Published Android 0.2.7/code18 and Windows 0.2.7 from source commit `1222d03d284b9d1a234b369ca504617ec9f7ca84`; recorded the release assets and checksums in [the release record](releases/0.2.7.md).
- **Executed evidence:** Public GitHub asset metadata matched the local sizes and hashes; release APK alignment/signature checks and an in-place emulator install and launch passed. The Windows public updater helper from 0.2.6 discovered, downloaded and verified the MSI and its identity. Build, test and Stage evidence is listed in the release record.
- **Documentation and review:** Updated local release records and current-status docs. PR #1 targets main with the published source commit; GitHub reports it mergeable but exposes no check runs or commit statuses for that head. These documentation edits are local and are not part of the PR.
- **Next improvement:** Complete the installed Windows in-app update, interactive installation, restart and library/DPAPI preservation checks; verify live provider and native keyboard behavior. The user stopped Computer Use before installed-app acceptance.
