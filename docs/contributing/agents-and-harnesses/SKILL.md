---
name: agents-and-harnesses
description: Use when spawning subagents or running Codex, Vibe or another coding harness on Histmersion.
---

# Agents and harnesses

- **At most four agents or agent processes at once.** Do small work yourself; ask before a big fan-out.
- **Start a harness with stdin closed** (`< /dev/null`), or it hangs.
- **Briefs name the skills the task needs.** Harnesses without hooks (Codex, Vibe) must follow `running-commands`
  rules by hand.
- **Review a harness's work before it lands.**
- **One worktree per agent;** never two agents in one tree.
