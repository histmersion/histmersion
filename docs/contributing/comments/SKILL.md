---
name: comments
description: Use when about to write a comment or Scaladoc in any Histmersion source file (Scala, SQL, CSS, shell, …).
---

# Comments (G22)

- **No comments in code, in any language.**
  - What code does goes in names and types.
  - A shortcut goes in an issue, a decision in an ADR, history in the commit message.
- **The only exception:** Scaladoc on public API in plugin-api and the plugin testkit. It must say what the signature
  can't (units, ranges, threading, errors, lifecycle), name no excuse ("workaround", "for now", "TODO"), and not
  restate the signature.
- **Exempt:** functional directives (`//> using`, shebangs, `# shellcheck`) and applied migrations.
