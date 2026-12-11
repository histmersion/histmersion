---
name: vocabularies
description: Use when a Histmersion value is one of a closed set (a status, kind, mode, flag) or a Boolean appears in a signature.
---

# Vocabularies (G35, G28, G83)

- **A closed set is an enum with wire strings.** Render it through the wire string, never `toString` or string
  interpolation.
- **No `Boolean` in a public model or wire signature:** use a two-case enum. A Boolean argument is always passed by
  name (`f(enabled = true)`).
- **The UI shows the friendly form,** never the internal one.
- **In SQL:** no vocabulary literal, and every vocabulary column has a CHECK of the enum's wire values.
