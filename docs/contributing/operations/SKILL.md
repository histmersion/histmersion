---
name: operations
description: Use when adding or changing a Histmersion operation (an endpoint, MCP tool or CLI command) or a controller.
---

# Operations (G26, G72, G79)

- **One implementation per operation.** REST, MCP and the CLI are projections of one registry entry; the CLI reaches
  it over HTTP. An operation on one surface only is a bug, unless there is a written reason.
- **A controller** (never a "handler") does four things, in order:
  - parses wire values into domain values (the one parse boundary);
  - takes the maintenance permit for writes;
  - calls the service with the `Caller`;
  - converts the answer back with Chimney.
- **Controllers never call repositories.**
- **Steps for a new operation, in one PR:**
  1. the newtype;
  2. the wire records and the endpoint;
  3. the rules, service method, repository method and contract suite;
  4. the controller;
  5. the registry entry (route + tool);
  6. the CLI command;
  7. the contract snapshots and reference pages.
