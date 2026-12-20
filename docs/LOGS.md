# Orchestrator work log

Keep the **three latest** completed sessions only (concise bullets: Changed, Verified, Next).

## 2026-12-20 — Android playback recovery and Standby integration
- **Changed** — Retry interrupted YouTube streams in place and expose recovery status. Combined #8 and #9 locally, reconciling the rolling work log.
- **Verified** — 143 combined app, playback and provider JVM tests passed. Stage app and test APKs built and app signature verified. Earlier API 35 emulator runs resumed after screen-off route loss between Wi-Fi and simulated mobile in both directions.
- **Next** — Check slow startup and extended Doze. No physical handoff verified.

## 2026-12-20 — Standby pre-merge verification
- **Changed** — Reject CSS image-set imports, prevent slow retries starving later covers, and cancel artwork when Canvas closes. Test settings via the control action and check for residual wallpaper across the frame instead of sampling a moving clock glyph.
- **Verified** — Stage app and test APKs built; 75 JVM tests passed including accent-only CSS spacing and case handling. Before the final accent detection change, five targeted API 35 tests passed at 1080×2340, 440 dpi, including artwork cancellation, wallpaper clearing and settings persistence. Reviewed portrait Android renders and landscape Aurora in a browser.
- **Next** — Check physical-device battery usage and OEM screen timeout behavior before release.

## 2026-12-20 — Landscape Standby and short delay
- **Changed** — Landscape Mural fits the complete cover beside time and captions. Clock pairs a circular dial with digital time. Added an opt-in 20-second foreground delay independent of rotation.
- **Verified** — 72 Stage JVM tests passed. On API 35, confirmed both layouts and automatic entry between 17 and 23 seconds at stock density. Three render tests passed there; the settings test lost its screen with the paused player present. All four passed at 345 dpi; restored 440 dpi.
- **Next** — Check settings test hit targets with a paused queue and test against a physical phone’s 30-second screen timeout.
