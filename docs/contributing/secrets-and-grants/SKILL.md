---
name: secrets-and-grants
description: Use when handling keys, tokens, passwords, CLI credentials, the SQL hatch, or agent tool grants in Histmersion.
---

# Secrets and grants (G73–G75)

- **Secrets are one type** that can't be printed or serialised (no codec, schema or Show). They are transformed only
  by pure functions and revealed only at the boundary.
- **CLI credentials never appear on the command line:** they come from a file or the environment.
- **The SQL hatch can't read authentication or personal tables.**
- **Grants:**
  - A request's grant doesn't outlive the request.
  - An agent tool is callable only with its grant, minted by the engine for the role's tools, and a grant doesn't
    outlive its step.
  - Agent tools can't write.
