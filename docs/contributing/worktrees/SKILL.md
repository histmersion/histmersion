---
name: worktrees
description: Use when creating or removing a Histmersion git worktree.
---

# Worktrees

- **One worktree per lane,** under `.claude/worktrees/<name>`.
- **Remove it once its PR has landed,** without asking, after checking that `git cherry origin/next <branch>` shows
  only `-` lines and that `git status` is clean. Mention the removal.
- **Never remove a worktree with unlanded or uncommitted work.**
