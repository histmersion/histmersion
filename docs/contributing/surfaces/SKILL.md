---
name: surfaces
description: Use when changing what the Histmersion CLI, MCP tools or REST API accept or return.
---

# Surfaces: CLI, MCP, REST (G111–G118, D6)

- **Every surface returns Markdown;** the CLI also offers `--json` everywhere.
- **Names stay:** MCP tool names and CLI command names keep their meaning at the cut-over; shapes may change.
- **MCP tool inputs are the API types,** with enums and bounds in the schema and defaults in one place. There is one
  size cap, and a refusal is flagged as an error.
- **Rule sentences in tool descriptions are tied to tests.**
- **Following a job is bounded.**
- **Writes:**
  - Refuse unknown JSON keys, naming them.
  - `null` clears a field.
- **Docs:** update the reference page in the same commit.
