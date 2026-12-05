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
7. **Capabilities, checked by the compiler** (owner, 2026-12-04). Scala 3 capture checking makes scopes, forks,
   transactions, lent resources, grants and secrets capabilities that cannot outlive the block that lends them, as the
   VirtusLab post does for Ox's `fork` (`design/capabilities.md`); the application's AI agents get only the tool
   capabilities their role is granted, after TACIT (`design/agents.md`).
8. **Kindlings first** (owner, 2026-12-04). When a concern has a Kindlings module (the owner's libraries), it is the
   choice over any alternative, and a gap or bug in Kindlings or Hearth is fixed upstream, never worked around here
   (`design/dependencies.md`).
9. **Proofs for the pure decisions** (owner, 2026-12-04: "adopt stainless"). The decisions where a wrong answer
   corrupts data or exceeds a budget (deep time and its storage encoding, lifecycles, filter normalisation, pairing,
   merge decisions, automation policies and allowances) are proved by Stainless on every build; a failed or timed-out
   proof fails it, and the verified code has no escape (`design/verification.md`).

## How to read the plan

| read | for |
|---|---|
| [`enforcement.md`](enforcement.md) | the core: every rule, the mechanism that fails the build, examples of the errors, the review-only list, how the rules are protected |
| [`design/`](design/README.md) | the target design: modules and the dependency graph, kernel types, features and the operation registry, persistence, runtime, plugins, web; the conflicts between the guidelines and the recommendation for each |
| [`inventory/`](inventory/README.md) | the checklist of what exists today (each list derived from a named file) and what is planned |
| [`migration.md`](migration.md) | how the live data carries over: adopted schema, the data check, verification against the current app, cut-over, rollback |
| [`roadmap.md`](roadmap.md) | milestones M0–M12 with scope, acceptance proof and estimates; how agents work in lanes |
| [`spikes/`](spikes/) | the M0 spikes' results (capture checking, Stainless, derivation policy, `Detached`/`NotGiven`, literal newtypes, inline traits, GraalVM 25.6): what was tried, the exact output, the decision |

## Decisions needed from the owner

Each has a recommendation; the plan is written assuming it.

| # | decision | options | recommendation |
|---|---|---|---|
| D1 | Where the new code lives | (a) a branch `next` in this repository, started from master by one commit that replaces the Scala tree with the M0 skeleton and keeps the reused assets (converter, runtimes, bundle scripts, skills, agents, user guide, ADRs, styles); master replaced by `next`'s tree in one signed commit at the cut-over · (b) a new repository · (c) a new directory inside master | **(a)**: issues, rulesets and history stay in one place; the old app keeps running from master untouched; CI of `next` is its own workflow file from the first commit |
| D2 | Module granularity | (a) four parts per area, about 70 projects (`design/modules.md`) · (b) one project per layer (model, infra, wire, surface), domain direction checked by the compiler plugin | **(a)**: the most frequent violations today (layers, feature boundaries, client dependencies) become impossible rather than detected; sbt 2 compiles the projects in parallel |
| D3 | Engine for semantic rules | (a) our own Scala 3 compiler plugin, errors in every `compile` · (b) Scalafix rules in a lint job · (c) both | **(a)**: no separate step to skip, no stale SemanticDB, full Scala 3 types, errors no annotation can silence; Scalafix stays for mechanical rewrites only |
| D4 | How enforcement changes are protected | (a) an owner-only hardware signing key for enforcement paths, verified by a `pull_request_target` integrity job reading its policy from the base branch, plus required checks and CODEOWNERS · (b) CODEOWNERS and agent hooks only | **(a)**: agents sign with the ordinary key and run `git signed-merge` as the owner, so only a key they cannot reach separates "the owner changed a rule" from "an agent did"; needs a touch-required hardware token set up once. **Owner, 2026-12-04:** the key is a FIDO2 SSH signing key (`ssh-keygen -t ed25519-sk`, not resident: nothing stored on the token, the key handle on disk, a touch per signature); the job accepts only an `sk-` key whose `SHA256:` fingerprint the base lists, never the everyday GPG key (`m0/integrity.md`) |
| D5 | Year semantics (G86) | (a) historical numbering without year 0, as answered in E42 · (b) astronomical, as ADR 0010 records | **(a)** for the domain type, with an explicit `Year.Astronomical` for arithmetic; the data check counts stored zero years first and the owner decides what they become before the new app writes any year; also decide the bounds (proposed ±1,000,000). **Owner, 2026-12-05:** the earliest year is −5,000,000 (the library holds Pleistocene sources from 2,800,000 BCE), the latest stays 1,000,000; year 0 stays refused, and the stored spans that end in year 0 are corrected in the live data (era-boundary shorthand), not admitted by the kernel |
| D6 | Surface parity at the cut-over | (a) MCP tool names, CLI command names and their meaning kept; shapes change only per `migration.md` §6 · (b) free redesign of the surfaces | **(a)**: the research workspace's skills and agents call them by name; the §6 changes are the planned design items (revisions, idempotency, typed MCP inputs, authentication) |
| D7 | Planned items built before the cut-over | the "core" set of `inventory/planned.md` (operation registry, principals and permissions, gated reads, Host/Origin, secrets, revisions, idempotency, plugin grants and guard, the plugin error type, CLI descriptors, settings classes, no GET writes, non-blocking scheduler, virtualised lists) | **build them in**: each is a design rule that is expensive to retrofit, which is why the refactor stalled; everything else after the cut-over |
| D8 | Accounts and sign-in (#99) | before or after the cut-over | **after**, with `Principal.Person(Id[User])`, `Self` and roles-as-settings in place from M1, so accounts add sign-in and storage, not a new model |
| D9 | `-Yexplicit-nulls` | (a) every project · (b) model and wire parts only | **(a)**, with `.nn` and Java-null handling allowed only in `boundary-*`, `util.*` infra parts and the map facade (a compiler-plugin rule); **M0 spike (2026-12-04, `spikes/capture-checking.md`): every library passes except `kindlings-jsoniter-derivation` 0.4.1, whose generated decoders hold `null` literals; the flag waits in the parts deriving JSON codecs for the upstream fix (D20)**. **Owner (2026-12-04): off in every part whose libraries include `kindlings-jsoniter-derivation` (the wire parts and their JS rows, `wire-kernel`, the infra parts), on everywhere else; temporary until Kindlings is fixed (the issue draft is kept in the M0 handoff), then on everywhere** |
| D10 | The old app during the rewrite | (a) data-safety fixes, the V115/V116 deploy and data-check migrations only · (b) features continue there | **(a)**: two moving targets double the verification work; planned features go to the new app |
| D11 | Lanes | at most four (owner feedback); how many on the rewrite | **three steady lanes, a fourth for the web UI from M3** |
| D12 | Capture checking, Stainless, Crema | adopt now, spike, or not | **Decided by the owner on 2026-12-04: capture checking is adopted** (reversing this plan's earlier "not adopted" and the 17 Nov review's advice), from M0, on the projects of `design/capabilities.md` §6; the ordinary-type mechanisms (`NotGiven`, `Detached`, brackets) stay until a canary proves the capture-checked one catches the same code. **Stainless: adopted by the owner on 2026-12-04** (reversing "not adopted"), for the pure decisions of `design/verification.md` §3.1, from M0 (the verification skeleton and the kernel's deep time), proved on every build by M-VERIFY (`enforcement.md` §5.9); how it is built is D22–D25. Crema: unchanged, re-tested per GraalVM release (#136) |
| D16 | The compiler for capture checking | (a) the stable 3.10.x line with `-language:experimental.captureChecking` (the VirtusLab post's steps 2–4 run on 3.10.0) · (b) a pinned nightly, as TACIT does, to get separation checking too | **(a)**: no nightly in a product whose build must stay reproducible and whose binaries ship (Stainless's pinned fork, D22, only checks sources and none of its output ships); **Owner (2026-12-06): the pinned 3.10.2-RC2 already supports separation checking without a nightly or `-experimental`; adopt it for compatible part kinds through a generated policy with compatibility canaries (`design/capabilities.md` §6), retaining E-MUTABLE. Ownership syntax such as `consume` still awaits formatter support (`spikes/safety.md` §2).** **M0 spike (2026-12-04): no `-experimental` needed; the pin is 3.10.2 (3.10.1 rejects every `enum` under `-Wall -Werror`; fixed in 3.10.2-RC2); scalafmt cannot yet parse `->{…}` and `.except[…]` (question Q1 of the M0 handoff)**. **Owner (2026-12-04): `next` pins 3.10.2-RC2 with `-Wall` back in M-FLAGS, and moves to 3.10.2 when it is released. Coordinator (2026-12-04, the owner may veto): capture types are written only in the forms scalameta parses (`^`, `^{x}`, `->`) until it supports `->{…}`, by-name arrows and `.except`/`.only`; "no transaction in a fork" and "no I/O in a transaction" stay `NotGiven` evidence until then (`design/capabilities.md` §3)** |
| D17 | Which projects are capture-checked | (a) every JVM project of the application; web as the M0 spike decides; plugin-api and plugins off until stable · (b) everything, plugin-api included · (c) only the kernel and `util.*` | **(a)** (`design/capabilities.md` §6): plugin-api is published and would force an experimental flag on plugin authors; the host's guard and grants bound plugins meanwhile. A library whose macro output cannot pass is fixed upstream if it is Kindlings or Hearth; otherwise this decision is revisited for the parts that use it |
| D18 | TACIT for the application's agents | (a) tool grants as capabilities in M9, TACIT itself as a sidecar runtime spiked in M9 and decided after the cut-over · (b) (a) plus the TACIT runtime built in M9 · (c) tool grants only | **(a)** (`design/agents.md`): the grants give TACIT's "cannot forge, cannot exceed the budget" for the engine's own tools at no run-time cost; TACIT itself pins a Scala nightly, runs a compiler per session and cannot live inside the native image |
| D19 | The rewrite's own coding agents under TACIT/ATC | (a) trial ATC on one lane for a week in M0, decide from the friction log · (b) all lanes from M0 · (c) no | **(a)**: a harness bounds what a lane may do on the machine, the build bounds the code; lanes need sbt, git, gh and native-image, which a harness must allow, so the gain is uncertain until tried |
| D20 | Fixing Kindlings and Hearth upstream | (a) lanes open issues and pull requests in the libraries' repositories; `next` may use a snapshot of a fix, the cut-over only releases · (b) lanes only report, the owner fixes | **(a)**: the slice keeps moving on other work; the owner merges and releases as for any PR |
| D21 | YAML (notes' and mirror front matter, the merge resolution file, agent definitions) | (a) scala-yaml with `kindlings-yaml-derivation`, replacing snakeyaml · (b) keep snakeyaml mapped by hand | **(a)** if the M4 spike shows every existing source and article note reads back identically and the mirror's output is byte-identical (or the difference is accepted in `migration.md` §6), and the native image holds; otherwise (b) until a Kindlings fix. **Spike run on 2026-12-05 (M3): (b)**, `STATUS.md` |
| D22 | How verified code reaches the binary (Stainless needs its own fork of the compiler, an exact 3.10.1-RC1 nightly) | (a) one source tree, two compiles: the product's stable 3.10.x builds the shipped bytecode, a generated check project with the `ch.epfl.lara` compiler and the Stainless plugin verifies the same files and its output is discarded · (b) ship the bytecode Stainless's compiler produces (ghost code eliminated) · (c) verified copies beside the shipped code, compared by property tests | **(a)** (`design/verification.md` §2): D16 holds for every shipped byte, the proof is about the very source that ships, and the specifications are run-time no-ops (`StaticChecks`); (b) puts a nightly fork into the binaries, (c) proves a copy and only tests the code |
| D23 | What is verified | (a) the decisions of `design/verification.md` §3.1, each in its milestone: deep time and the `int8range` encoding (M0), lifecycle tables (M1, M8, M9), histogram bins and page arithmetic and filter normalisation (M3), coverage pairing (M5), merge-planner decisions (M8), automation policies and allowances (M9) · (b) the kernel's deep time only, the rest when convenient · (c) as much of the model parts as Stainless accepts | **(a)**: each is a pure decision with a property worth proving and a bug history or a safety stake; (c) would bend the model parts to the subset. A candidate whose proof outgrows its milestone's allowance comes back to the owner, never half-verified |
| D24 | The Stainless library on the run-time class path (`StaticChecks`, the annotations, its `List`) | (a) the Maven jar, if the stable compiler reads its TASTy and its `ch.epfl.lara` Scala library is excluded · (b) the library's sources (Apache-2.0) compiled by the product compiler as a project of the build | **(b), settled by the M0 spike** (`spikes/stainless.md`, changed 2026-12-04): the stable compiler refuses the jar's experimental TASTy; the official sources jar compiles once a generator drops `io/`, `util/` and one qualified-type alias. In the native image with no metadata needed, and in `THIRD-PARTY.md` |
| D25 | SMT solvers | (a) the native Z3 the plugin bundles, nothing installed (macOS ARM64, Linux x64 with glibc ≥ 2.39, CI's ubuntu-24.04) · (b) Z3 and cvc5 in a portfolio, cvc5 pinned with its SHA-256 and provisioned by `histmersion-toolchain` | **(a)** to start; (b) only when a proof needs it, as an enforcement change the owner signs |
| D13 | The OCR converter | rewrite or keep | **keep** the Python sidecar as it is (ADR 0013); OCR providers as plugins (#107) after the cut-over |
| D14 | Rollback window | length before the first new migration | **two weeks**, or until the owner closes it |
| D15 | The rewrite's issues | one issue per milestone, or per slice | **one issue per milestone** linking this plan, slices as PRs referencing it; the register (#49) and the review issues (#61, #62, #132) are closed as superseded when M0 lands, with a pointer to `enforcement.md` |

## Status

See [`STATUS.md`](STATUS.md) for what is complete in this plan and what is next.
