---
name: branches-and-landing
description: Use when opening, stacking or merging a Histmersion pull request, or deciding which branch to work on.
---

# Branches and landing

- **`master`** is today's app and the specification. It gets data-safety fixes only, and merges only with the owner's
  OK, through `git signed-merge <pr> --yes`.
- **`next`** is the rewrite. Work arrives only through PRs.
- **Never push `master` or `next` directly.**
- **A PR lands** when its required checks are green (format, build, build-canaries, integrity-base-rules,
  integrity-base-canaries), as a signed fast-forward. Landing a chain's top lands every PR below it.
- **One PR per slice:** its steps are commits on one branch.
- **Enforcement changes go in their own PR, landed first** (`changing-rules`).
