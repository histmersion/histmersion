---
name: running-sbt
description: Use when compiling, testing or looking up symbols in Histmersion with sbt, Metals or cellar.
---

# Running sbt

- **Use the sbt server:** `sbt --client "a; b"`. When the environment matters (the thin client drops it), use
  `sbt --server -batch <task>`.
- **`sbt "testOnly *"`** is the only proof that tests ran; sbt 2 caches results.
- **Metals 2** (MCP, one per worktree) is for lookups, usages and compile errors; **cellar** is for a dependency's API.
  Not grep.
- **Formatting:** `scripts/enforcement/format-check.sh`, and scalafmt formats on compile.
