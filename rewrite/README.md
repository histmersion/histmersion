# Histmersion, re-implemented: the plan

## Goal

Re-implement Histmersion from scratch so that it does everything the current app does
(`inventory/`), everything that is planned (`inventory/planned.md`), and follows the design the guidelines describe
(`design/`) — with every design rule enforced by the build from the first commit (`enforcement.md`). The owner
(2026-12-04): "If you violate the design, build should fail and I am doing absolutely nothing to help you bypass the
rule." The incremental refactor of the current code is stopped; this plan proposes no further refactoring of it.

The owner's live data — the PostgreSQL corpus, the data directory, the configuration, the Calibre links — carries
over unchanged and is never at risk (`migration.md`).

## Principles

1. **The current app is the specification.** Its contract snapshots, oracles and user guide say what the new app
   must do; a deliberate difference is recorded and decided, never accidental.
2. **Enforcement before features.** Milestone M0 is the rules, the canaries that prove they are on, and the
   protection of the rules themselves. No application code exists before them, so nothing is ever grandfathered.
3. **Zero escape hatches.** No suppression annotation, no baseline, no count, no allow-list a PR can edit. A rule's
   definition (areas, parts, libraries) is design, changed only by the owner's signed commit.
4. **Physical before logical.** Layers and domains are separate sbt projects; what a project cannot see, its code
   cannot misuse. Types do the rest: capabilities for transactions and permissions, newtypes without a public
   unwrap.
5. **The data is the only compatibility constraint.** Wire shapes, CLI output, plugin SPI may change (owner, 2 Nov);
   the database and files carry over as they are, proven by a read-only check of every row.
6. **Same stack.** Scala 3 direct style, Tapir/netty, Chimp, Magnum, Flyway, Kindlings, Iron, Chimney, Laminar,
   GraalVM native-image, sbt 2 with sbt-kubuszok. The structure changes, not the libraries.

## How to read the plan

| read | for |
|---|---|
| [`enforcement.md`](enforcement.md) | the core: every rule, the mechanism that fails the build, examples of the errors, the review-only list, how the rules are protected |
| [`design/`](design/README.md) | the target design: modules and the dependency graph, kernel types, features and the operation registry, persistence, runtime, plugins, web; the conflicts between the guidelines and the recommendation for each |
| [`inventory/`](inventory/README.md) | the checklist of what exists today (each list derived from a named file) and what is planned |
| [`migration.md`](migration.md) | how the live data carries over: adopted schema, the data check, verification against the current app, cut-over, rollback |
| [`roadmap.md`](roadmap.md) | milestones M0–M12 with scope, acceptance proof and estimates; how agents work in lanes |

## Decisions needed from the owner

Each has a recommendation; the plan is written assuming it.

| # | decision | options | recommendation |
|---|---|---|---|
| D1 | Where the new code lives | (a) a branch `next` in this repository, started from master by one commit that replaces the Scala tree with the M0 skeleton and keeps the reused assets (converter, runtimes, bundle scripts, skills, agents, user guide, ADRs, styles); master replaced by `next`'s tree in one signed commit at the cut-over · (b) a new repository · (c) a new directory inside master | **(a)**: issues, rulesets and history stay in one place; the old app keeps running from master untouched; CI of `next` is its own workflow file from the first commit |
| D2 | Module granularity | (a) four parts per area, about 70 projects (`design/modules.md`) · (b) one project per layer (model, infra, wire, surface), domain direction checked by the compiler plugin | **(a)**: the most frequent violations today (layers, feature boundaries, client dependencies) become impossible rather than detected; sbt 2 compiles the projects in parallel |
| D3 | Engine for semantic rules | (a) our own Scala 3 compiler plugin, errors in every `compile` · (b) Scalafix rules in a lint job · (c) both | **(a)**: no separate step to skip, no stale SemanticDB, full Scala 3 types, errors no annotation can silence; Scalafix stays for mechanical rewrites only |
| D4 | How enforcement changes are protected | (a) an owner-only hardware signing key for enforcement paths, verified by a `pull_request_target` integrity job reading its policy from the base branch, plus required checks and CODEOWNERS · (b) CODEOWNERS and agent hooks only | **(a)**: agents sign with the ordinary key and run `git signed-merge` as the owner, so only a key they cannot reach separates "the owner changed a rule" from "an agent did"; needs a touch-required hardware token set up once |
| D5 | Year semantics (G86) | (a) historical numbering without year 0, as answered in E42 · (b) astronomical, as ADR 0010 records | **(a)** for the domain type, with an explicit `Year.Astronomical` for arithmetic; the data check counts stored zero years first and the owner decides what they become before the new app writes any year; also decide the bounds (proposed ±1,000,000) |
| D6 | Surface parity at the cut-over | (a) MCP tool names, CLI command names and their meaning kept; shapes change only per `migration.md` §6 · (b) free redesign of the surfaces | **(a)**: the research workspace's skills and agents call them by name; the §6 changes are the planned design items (revisions, idempotency, typed MCP inputs, authentication) |
| D7 | Planned items built before the cut-over | the "core" set of `inventory/planned.md` (operation registry, principals and permissions, gated reads, Host/Origin, secrets, revisions, idempotency, plugin grants and guard, the plugin error type, CLI descriptors, settings classes, no GET writes, non-blocking scheduler, virtualised lists) | **build them in**: each is a design rule that is expensive to retrofit, which is why the refactor stalled; everything else after the cut-over |
| D8 | Accounts and sign-in (#99) | before or after the cut-over | **after**, with `Principal.Person(Id[User])`, `Self` and roles-as-settings in place from M1, so accounts add sign-in and storage, not a new model |
| D9 | `-Yexplicit-nulls` | (a) every project · (b) model and wire parts only | **(a)**, with `.nn` and Java-null handling allowed only in `boundary-*`, `util.*` infra parts and the map facade (a compiler-plugin rule); the M0 spike confirms the libraries' macros compile under it |
| D10 | The old app during the rewrite | (a) data-safety fixes, the V115/V116 deploy and data-check migrations only · (b) features continue there | **(a)**: two moving targets double the verification work; planned features go to the new app |
| D11 | Lanes | at most four (owner feedback); how many on the rewrite | **three steady lanes, a fourth for the web UI from M3** |
| D12 | Capture checking, Stainless, Crema | adopt now, spike, or not | **not adopted**: the guarantees come from ordinary types (`WriteTx`, `NotGiven`, `Detached`, brackets) and property tests, as the 17 Nov review recommended; Crema re-tested per GraalVM release (#136) |
| D13 | The OCR converter | rewrite or keep | **keep** the Python sidecar as it is (ADR 0013); OCR providers as plugins (#107) after the cut-over |
| D14 | Rollback window | length before the first new migration | **two weeks**, or until the owner closes it |
| D15 | The rewrite's issues | one issue per milestone, or per slice | **one issue per milestone** linking this plan, slices as PRs referencing it; the register (#49) and the review issues (#61, #62, #132) are closed as superseded when M0 lands, with a pointer to `enforcement.md` |

## Status

See [`STATUS.md`](STATUS.md) for what is complete in this plan and what is next.
