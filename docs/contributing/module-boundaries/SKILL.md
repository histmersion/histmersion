---
name: module-boundaries
description: Use when adding a dependency between Histmersion projects or parts, or code in the CLI, web or a plugin.
---

# Module boundaries (G24, G87)

- **A domain sees only lower areas.** Clients never see model, infra or surface parts.
- **Plugins see only plugin-api** (first-party ones also see upstreams).
- **The CLI is a pure HTTP client.** It never depends on the database. A command that seems to need the database needs
  an endpoint.
- **Module edges are the explicit list in `project/enforcement/Architecture.scala`.** Changing one is an enforcement
  change (`changing-rules`).
