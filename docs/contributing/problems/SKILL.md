---
name: problems
description: Use when a Histmersion function can fail, when catching exceptions, or when mapping failures to HTTP, MCP or CLI exit codes.
---

# Problems (G60, G61, G66, G92, G94, G111, G116)

- **Expected failures are `Either` values.** Exceptions are for genuinely unexpected states.
- **One typed problem ADT per area.** No problem is built from a string. Callers branch on the case, never on text.
- **Every problem is kept,** in `NonEmptyVector`. An internal problem is logged, and the user is given its log id.
- **The outcome decides the answer:** the HTTP status, the MCP error flag and the CLI exit code, never the call site.
  Exit codes: 1 usage, 2 refused, 3 unreachable, 4 not found, 5 conflict, 6 unavailable, 7 fault, 8 unknown.
- **Matching:** catch `NonFatal(e)`, never `Throwable`. No wildcard `case _` on our sealed types.
- **Java nulls** are met only at the edges: boundary and util infra parts.
