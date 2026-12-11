---
name: issues-and-documents
description: Use when recording a Histmersion dev task, a decision, a shortcut, or adding a document.
---

# Issues and documents

- **A dev task is a GitHub issue** linked from its PRs. Never a notes file, and never the app's research queues.
- **One issue per milestone;** slices are PRs that reference it.
- **A decision is an ADR** in `docs/adr/` (taken or rejected, with the owner's words). A shortcut is an issue.
  History goes in the commit message.
- **The repository keeps** the user guide, ADRs, specs (`rewrite/`, the writing guide) and these rules. No research
  dumps.
- **CLI, MCP, endpoint and config changes update their reference page in the same commit.** Generated parts are
  regenerated, never hand-edited.
