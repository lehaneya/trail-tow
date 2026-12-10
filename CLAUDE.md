@AGENTS.md

## Claude Code

`AGENTS.md` above is the shared source of truth for Codex and Claude Code. Claude-specific notes:

- Project agents live in `.claude/agents/` (converted from `.codex/agents/`; keep both in sync when changing one). Run them only when the user asks.
- Team workflows are slash commands: `/feature`, `/plan-milestone`, `/release-check`, `/incident` (in `.claude/skills/`).
- Subagents cannot start other subagents, so the main session orchestrates. `delivery-lead` plans and consolidates; it does not spawn.
