# Orchestrator work log

Keep the three most recent completed work sessions only. Add a concise entry after a session is complete, including its date, what changed, executed evidence, and the next improvement. Do not copy proposed or failed checks as if they passed.

## 2026-12-04 — Windows shortcut focus

- Routed expanded-player shortcuts through the existing focused-player actions, retained pointer-mode Space across modifier shortcuts, protected text editing, and made video canvases nonfocusable.
- **Executed evidence:** Focused desktop shortcut, playback routing, playback, and screensaver unit tests passed. Independent review checked focus, repeat handling, text input and player routing.
- **Remaining limits:** Native Windows key delivery and focus across the browse view, full player, video canvas and fullscreen have not been accepted. No release or installed application change occurred.
- **Next improvement:** Verify keyboard, pointer, text editing, held Space and remote/group routing in the native Windows application.

## 2026-12-04 — Windows video transition and buffering

- Reused fresh video selections on Windows, preferred a combined stream for uncached switches with the separate-stream fallback, and kept validated Cinema frames visible through buffering or pause.
- **Executed evidence:** Focused desktop playback and screensaver tests and data provider unit tests passed. Independent code review found no blocking issue.
- **Remaining limits:** VLC still pauses and reopens media during switching and canvas handoff; lower-resolution combined streams may be selected. Real Windows VLC transition latency, full-song continuity, network variation and fallback behavior remain unverified. No release or installed application change occurred.
- **Next improvement:** Run native Windows acceptance with real songs, repeated screensaver entry/exit, full-song video playback, network variation and fallback; investigate a safe staged-player handoff if the reopen delay remains noticeable.

## 2026-11-29 — Published Stage tracker correction

- Published v0.2.9.1 from 1497ca9: Windows 0.2.10 hides the diagnostic cache tracker outside Stage while preserving production caching and Settings. Android remains 0.2.9/code20.
- **Executed evidence:** Full desktop tests passed for the visibility fix; the focused regression passed after extraction and independent review. The owner confirmed the panel was absent in production preview, including fullscreen. MSI identity, source CRC/commit, public asset digests and updater discovery/download/cancellation passed. The installer returned 0 and the installed executable reports 0.2.10; DPAPI credential hash matched.
- **Remaining limits:** The owner reported quitting the old process, restarting from Start, and that Echo works. A new installed 0.2.10 process and production video without the tracker were observed. The library hash changed while active playback continued, so exact byte-for-byte preservation is not established. Stage visual acceptance was not repeated.
- **Next improvement:** Investigate any persistent cache preparation failures without logging private media data; verify library preservation if a non-mutating comparison becomes available.
