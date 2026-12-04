# Status of the plan (2026-12-04)

## Complete

- `README.md`: goal, principles, how to read, decisions D1–D21 with recommendations.
- `inventory/`: REST (verified line by line against `openapi.json`: 237 paths, 283 operations), MCP tools and agent
  roles, CLI, web, plugins and SPI, background work, database (with the live migration state and volumes), config,
  packaging and docs site, planned functionality from every open issue and the three design reviews.
- `design/`: modules and the generated dependency graph, kernel, features and the operation registry, persistence,
  runtime, plugins, web, and the conflicts between the guidelines (C1–C10).
- `enforcement.md`: every rule with its mechanism and class, example errors, the review-only list, the protection of
  the enforcement.
- `migration.md`: user data, schema adoption, the data check, verification, cut-over, rollback, intended differences.
- `roadmap.md`: M0–M13 with scope, acceptance, estimates, dependencies, how lanes work.

## Changed on 2026-12-04 (the owner's three decisions)

- **Capture checking adopted** (D12 reversed), after the VirtusLab post on Ox's `fork` (read in full, its code
  blocks included): `design/capabilities.md` (new: what the post and the Scala reference say, compiler and flags,
  the capabilities, what they replace, the M0 spike, which projects, risks); `design/runtime.md` §2 (new: structured
  concurrency under capture checking; later sections renumbered); `design/persistence.md` §2 (the `Transactor` as a
  capability, no I/O in a transaction, no transaction in a fork); `design/kernel.md` (`Secret` with pure-only `map`);
  `design/features.md` §5 (`Granted[P]` a capability); `enforcement.md` (M-CAPTURE, the flag, E-IO, E-PURE, §5.8,
  examples); `roadmap.md` (M0, M1). New decisions D16 (stable compiler, no nightly) and D17 (which projects).
- **TACIT for the agents**, read from the repository (README, the library's `Interface.scala`, `build.sbt`, the
  validator, release 0.2.3): `design/agents.md` (new: tool grants as capabilities per role, agents read and people
  write, TACIT itself as a sidecar runtime later, the lanes); `enforcement.md` §5.8; `roadmap.md` (M9, M13+);
  `design/modules.md` (`agent-sandbox`, only if adopted). New decisions D18 and D19.
- **Kindlings first**: `design/dependencies.md` (new: the rule, every concern's choice, what stays outside the family
  and why, the checks); `design/modules.md` §5 (allow-lists: optics and parser in model parts, which the earlier draft
  missed although the kernel uses optics; `kindlings-di` in `server`; test-scope diff and pretty-printing);
  `enforcement.md` (E-ALTERNATIVE, the widened E-DERIVE, a review row); README principle 8. New decisions D20
  (upstream fixes, snapshots on `next` only) and D21 (YAML through `kindlings-yaml`).
- Estimate: 68–93 lane-weeks (was 66–90).

## Next

1. The owner decides D1–D21 (`README.md`).
2. Before M0: deploy the current app with V115/V116 (`migration.md` §2) and regenerate the agent-engine transcripts
   (#67), so the acceptance targets are current.
3. M0's first slice: the enforcement sbt plugin and the compiler plugin's first rules with their canaries, the capture
   checking spike (`design/capabilities.md` §5), then the kernel projects; open one issue per milestone (D15).
4. Fill `migration.md` §6 as slices find intended differences.
