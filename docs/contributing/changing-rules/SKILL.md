---
name: changing-rules
description: Use when changing project/enforcement, the compiler plugin (modules/enforcement-rules), canaries, architecture tests or rewrite/enforcement.md.
---

# Changing rules

- **An enforcement change is its own PR into `next`, landed before the code that needs it.** `integrity-base-rules`
  and `integrity-base-canaries` judge every PR under `next`'s current rules.
- **Tightening is a lane's call.** Loosening, removing or exempting is the owner's: ask first.
- **An exemption is a part kind or an architecture entry, never a path or an annotation.** It comes with:
  - an admitted canary showing what it allows;
  - the refused canary still failing elsewhere.
- **Every rule has a canary** that fails with its id.
- **Update `rewrite/enforcement.md` in the same change.**
