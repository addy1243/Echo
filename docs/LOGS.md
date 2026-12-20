# Orchestrator work log

Keep the **three latest** completed sessions only (concise bullets: Changed, Verified, Next).

## 2026-12-20 — Standby pre-merge verification
- **Changed** — Reject CSS image-set imports, prevent slow retries starving later covers, and cancel artwork when Canvas closes. Test settings via the control action and check for residual wallpaper across the frame instead of sampling a moving clock glyph.
- **Verified** — Stage app and test APKs built; 75 JVM tests passed including accent-only CSS spacing and case handling. Before the final accent detection change, five targeted API 35 tests passed at 1080×2340, 440 dpi, including artwork cancellation, wallpaper clearing and settings persistence. Reviewed portrait Android renders and landscape Aurora in a browser.
- **Next** — Check physical-device battery usage and OEM screen timeout behavior before release.

## 2026-12-20 — Landscape Standby and short delay
- **Changed** — Landscape Mural fits the complete cover beside time and captions. Clock pairs a circular dial with digital time. Added an opt-in 20-second foreground delay independent of rotation.
- **Verified** — 72 Stage JVM tests passed. On API 35, confirmed both layouts and automatic entry between 17 and 23 seconds at stock density. Three render tests passed there; the settings test lost its screen with the paused player present. All four passed at 345 dpi; restored 440 dpi.
- **Next** — Check settings test hit targets with a paused queue and test against a physical phone’s 30-second screen timeout.

## 2026-12-20 — Canvas creator workflow
- **Changed** — Include the optional design idea, v1 syntax and a working example in the AI prompt. Accept pasted code, including a single HTML code fence, through the same validation as file imports.
- **Verified** — Stage APK signature, 70 JVM and 10 selected API 35 tests passed, including clipboard content, paste, reset and rotating artwork in WebView. Imported the prompt example from Files, confirmed movement at 1080×2340, rejected an unsupported tag without changing the stored hash and viewed restored Aurora in Android Settings dream preview.
- **Next** — Test battery usage and automatic entry on target hardware. No external AI service or production release used.
