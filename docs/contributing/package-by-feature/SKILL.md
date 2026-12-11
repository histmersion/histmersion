---
name: package-by-feature
description: Use when deciding where a new Histmersion type or file goes, or what visibility it gets.
---

# Package by feature (G11, G12, G25, G37)

- **Features** go in `domain.<domain>.<feature>`. **Mechanisms** (no research meaning) go in `util.<area>`. **Shared
  kernel** types go in `domain`. **CLI commands** go in `cli.<domain>`.
- **What only a feature uses is package-private.**
- **Another feature is reached only through its service, types and interfaces.**
- **A lower domain reaches a higher one** only through an interface the lower one owns.
- **A table is named in SQL only by its owner's infra part.**
