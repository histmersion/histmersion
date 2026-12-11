---
name: verified-code
description: Use when writing or changing a Stainless-verified part of Histmersion.
---

# Verified code (D22–D25)

- **Proofs:**
  - Every verification condition is proved; a timed-out proof fails.
  - Every function terminates, and no proof is vacuous.
- **No escapes:** no `@extern`, `@ignore`, `@library`, `assume`, `choose`, `???` or `sys.error`.
- **Specifications:**
  - They come from `stainless.lang.StaticChecks` only.
  - A public function has `{ body }.ensuring(…)` and no `require`.
  - No `scala.Option` and no `scala.collection`.
- **Verified parts are pure,** and see only lower verified parts.
