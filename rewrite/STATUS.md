# Status of the plan (2026-12-04)

## Complete

- `README.md`: goal, principles, how to read, decisions D1–D15 with recommendations.
- `inventory/`: REST (verified line by line against `openapi.json`: 237 paths, 283 operations), MCP tools and agent
  roles, CLI, web, plugins and SPI, background work, database (with the live migration state and volumes), config,
  packaging and docs site, planned functionality from every open issue and the three design reviews.
- `design/`: modules and the generated dependency graph, kernel, features and the operation registry, persistence,
  runtime, plugins, web, and the conflicts between the guidelines (C1–C10).
- `enforcement.md`: every rule with its mechanism and class, example errors, the review-only list, the protection of
  the enforcement.
- `migration.md`: user data, schema adoption, the data check, verification, cut-over, rollback, intended differences.
- `roadmap.md`: M0–M13 with scope, acceptance, estimates, dependencies, how lanes work.

## Next

1. The owner decides D1–D15 (`README.md`).
2. Before M0: deploy the current app with V115/V116 (`migration.md` §2) and regenerate the agent-engine transcripts
   (#67), so the acceptance targets are current.
3. M0's first slice: the enforcement sbt plugin and the compiler plugin's first rules with their canaries, then the
   kernel projects; open one issue per milestone (D15).
4. Fill `migration.md` §6 as slices find intended differences.
