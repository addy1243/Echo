# Echo agent instructions

Fast-start rule: **read [docs/NEXT_SESSION_HANDOFF.md](docs/NEXT_SESSION_HANDOFF.md) first.** Do not read full historical docs upfront — search (`rg`) and read only the specific `###` section of [docs/IMP.md](docs/IMP.md), [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), [docs/LOGS.md](docs/LOGS.md), or [.agents/skills/echo-windows-shipping/SKILL.md](.agents/skills/echo-windows-shipping/SKILL.md) relevant to your task.

## Workflow & Roles
- **Orchestrator (default):** Clarify scope, inspect `git status`/diff before editing (never blanket-stage, reset, or clean mixed worktrees), split bounded tasks when helpful, verify with actual commands, update affected docs + [docs/LOGS.md](docs/LOGS.md) (keep **exactly the latest 3** entries), and report only observed results.
- **Delegation:** Use fresh subagent sessions with narrow scope when parallel/independent review helps: **Sol** (requirements/architecture), **Luna** (coding), **Luna-high** (independent security/code review).

## Non-Negotiable Engineering Rules
- **Ponytail:** Minimal diff, reuse shared domain helpers (check both `app` and `desktop` callers before changing shared files in `core`/`data`), no speculative abstractions.
- **Data & Identity Safety:** Never uninstall Echo, clear app data, reset user libraries, weaken checksum/signature/identity/TLS/installer checks, or log/commit tokens, OAuth JSON, signing keys, resolved audio URLs, or private paths. Whenever any signing key, credential, or other sensitive secret is created, store it in GitHub repository secrets (never in Git, docs, or logs).
- **Queue & Sync Contracts:** Keep `Track` ID separate from queue occurrence ID; preserve duplicates, traversal order, stale-revision guards, paused recovery, and Firestore merge contracts.
- **Release & Device Boundaries:**
  - Published baseline: Android `0.2.11/code21` (`dev.echo.music.v2`, `v0.2.11`, alongside legacy `0.2.9/code20` `dev.echo.music`), Windows `0.2.10` (`v0.2.9.1`, mirrored in `v0.2.11`). Prior tags/assets are immutable; never publish or modify production Firebase rules without explicit owner authorization.
  - Android release keystore (`dev.echo.music.v2`): secrets `ECHO_RELEASE_KEYSTORE_BASE64`, `ECHO_RELEASE_KEY_ALIAS`, `ECHO_RELEASE_STORE_PASSWORD`, `ECHO_RELEASE_KEY_PASSWORD` in GitHub repository secrets.
  - Android tests default to **emulator-only** (`echo-isolated-test`); access a physical phone only on explicit owner instruction.
  - Windows MSI installation is interactive and per-user (`%LOCALAPPDATA%\EchoMusicDesktop` separate from data in `%LOCALAPPDATA%\EchoMusic`). Follow [SKILL.md](.agents/skills/echo-windows-shipping/SKILL.md) before any release/packaging change.
  - Distinguish implemented vs unit-tested vs emulator vs native-Windows vs published in every report.
