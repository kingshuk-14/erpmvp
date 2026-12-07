# AlphaVyne builder agent pack

- `.claude/agents/alphavyne-erp-builder.md` — Claude Code subagent definition (the "agent").
- `docs/ARCHITECTURE.md` — target architecture, integration model, Admin Console, GenAI, deployment, build order.
- `docs/BACKLOG.md`, `docs/backlog.csv` — all 179 requirements from the PRD/BRD with status tracking.

## Use
1. Put this folder's `.claude/` and `docs/` at the root of your repo (e.g. `alphaxine-erp`), alongside the Finance code (`backend/`, `frontend/`).
2. Open the repo in Claude Code and run: `Use the alphavyne-erp-builder agent to start the Phase 0 platform build.`
3. Re-run per slice (e.g. "build Procure-to-pay: SRC, MM, WM and FI-AP"). It updates `docs/backlog.csv` and `docs/STATUS.md` each session.
