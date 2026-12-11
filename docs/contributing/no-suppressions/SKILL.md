---
name: no-suppressions
description: Use when a Histmersion build rule, warning or check fails and you are tempted to silence, exempt or work around it.
---

# No suppressions

- **A design violation fails the build. Nothing silences it:** no `@nowarn`, `@SuppressWarnings` or `@unchecked`; no
  silencing `-Wconf` or `scalafmt: off`; no baseline, count, ratchet, TSV list or update mode; no extendable
  allow-list.
- **Fix the code.** Don't respell it just to dodge the rule.
- **If the rule is wrong, ask the owner** with a proposed change (`changing-rules`).
- **Macro and library expansions are never judged:** they are allowed to suppress (`macro-output`).
