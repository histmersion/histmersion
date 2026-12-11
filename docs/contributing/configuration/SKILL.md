---
name: configuration
description: Use when adding a setting, a port, URL, limit or default, a numeric constant, or reading config in Histmersion.
---

# Configuration (G28, G31, G121, B7)

- **No constants in code.** Ports, URLs, limits and UI defaults go in the area's `reference.conf` block, with
  kebab-case keys and a `${?HISTMERSION_*}` override. The environment beats the user file, which beats
  `reference.conf`.
- **Fixed binary-format numbers** (tag ids, magic numbers) go in a `format` part, never in config.
- **The domain never reads config.** It takes settings records of its own, which the server converts.
- **Every setting is live, rebuilt or set-once.** Components get `Setting[A]` handles; nothing captures config for
  long.
- **An unknown key or block is an error.** There is no built-in database URL.
- **Loading:** load config eagerly on the main thread. Never call `ConfigFactory.load()`.
