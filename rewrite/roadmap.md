# Roadmap: the build order

The enforcement comes first, before any feature: milestone M0 builds the rules, the canaries and the protection, so
every line of application code is written under them from its first commit. Each later milestone names its scope (the
inventory lines it ticks), its acceptance proof, and an **estimate** in lane-weeks (one agent lane working
continuously, with the owner's reviews), which is a planning figure and not a commitment.

## How agents work in the rewrite

- **Where:** the branch `next` (decision D1), developed in lanes: one git worktree and one branch per lane, a PR into
  `next` per slice, landed when its required checks are green as a signed fast-forward, its steps as commits
  (`../docs/contributing/branches-and-landing/SKILL.md`). The merge queue of `m0/integrity.md` (2026-12-05) is
  designed but not applied (`m0/acceptance.md` §4).
- **How many:** at most four lanes at once (owner feedback on concurrency and memory); a native build and the full
  DB suites only when free memory allows (owner feedback on heavy jobs).
- **CI on every PR:** format, compile (which runs the compiler plugin and the library checks), unit and contract
  suites, DB suites on throwaway databases (a skipped suite fails), the architecture project, the canaries, the
  integrity job against the base branch's enforcement, the browser tests, both native images (#70). All required;
  there is no "allowed to fail" job.
- **No suppressions exist, so there is nothing to add.** When a rule blocks a design the lane believes is right, the
  lane stops and asks the owner in its issue with a proposed rule change; it does not work around the rule. A rule
  change is an enforcement commit the owner signs (`enforcement.md` §8).
- **The current app is read as the specification, not copied.** A lane reads the current code, oracles and docs to
  learn behaviour; it writes new code under the rules. Non-Scala assets are reused as they are: the converter
  (`converter/`), the runtimes (`runtime/`), the bundle scripts, `skills/` and `agents/`, the user guide, `style.css`,
  the base-map styles and vendored fonts, the ADRs.
- **Kindlings first** (`design/dependencies.md`): a lane that meets a gap or bug in Kindlings or Hearth opens an issue
  and a pull request in that library's repository and continues with other work of its milestone; it never works
  around the gap in Histmersion (D20).
- **Every slice carries its proof:** the inventory lines it ticks, the oracle or snapshot it makes pass, its contract
  suites on both twins. A slice that changes behaviour adds its §6 line (`migration.md`) for the owner's decision.
- **The old app meanwhile:** in service; it gets only data-safety fixes and the migrations the data check asks for
  (`migration.md` §3), plus the V115/V116 deploy. Planned features go to the new app.

## What parity means (owner, 2026-12-22)

The cut-over bar is **functional parity**, not identical answers:

- every capability the current app has exists in the new one, or its agreed replacement does (the redesign's
  stricter checks, the new UI, the plugin model and the accepted differences in `migration.md` §6);
- **no data is lost**: every source, finding, article, place, period, event, attestation, picture, goal, queue item,
  run record and everything already fetched migrates and reads back;
- **research in flight continues**: goals, managers, work lists, reviews, acquisitions and scheduled runs resume on
  the new version from the state the old one left.

The web page carries over **the results of the current app's UX work** — its layout, navigation, windows and panels,
map and timeline interactions, phone and tablet patterns, and the interactive budgets — with the changes the owner
already asked for. It is a starting point the owner will keep improving after the rewrite, so there is no
pixel-level or request-level parity: no screenshot comparison and no replay of master's page traffic in CI. M10's
acceptance is that each UX element of the current app exists, proven by the web laws, the browser tests of
behaviour and the budgets; the API behind the page is free to improve.

Outputs (drafts, model answers, rankings) need not be identical. The MCP tools, CLI commands and REST shapes are
means to these ends and carry no commitment. Wherever an acceptance cell below says "equivalence", "oracle" or
"replay", it is satisfied by functional, law and two-twin contract tests of the same capability, plus the data and
continuation checks of M12 — not by matching master's recorded answers byte for byte. The recorded answers stay
only while they are the cheapest way to show a capability works, and are retired as issue #626 describes.

## Milestones

M4–M11 re-audited under the functional bar of 2026-12-22 (capability, data and continuation gaps only):
[`milestone-status.md`](milestone-status.md).

| | milestone | scope | acceptance | estimate (lane-weeks) | depends on |
|---|---|---|---|---:|---|
| **M0** | Enforcement skeleton and kernel | the build: sbt 2 + sbt-kubuszok, the enforcement sbt plugin (generated graph, library allow-lists, flags, migration pins), the compiler plugin with every compile-time rule of `enforcement.md` §5, the canaries, the architecture test project (empty registries), CI with all required jobs, the integrity job and rulesets, the agent hooks; the kernel projects (`newtype`, `nonempty`, `domain-kernel`, `wire-kernel`, `boundary-*`) with the capability classifiers and `Transactor` as capabilities (`design/capabilities.md` §3); the E-ALTERNATIVE list and the widened E-DERIVE (`design/dependencies.md` §4); spikes: Scala 3.10 flags with the libraries, **capture checking on a stable 3.10.x** (all of `design/capabilities.md` §5, the web projects included), inline traits (#138), `Detached`/`NotGiven` transactions, `requireConst` newtypes, Kindlings derivation policy scopes, GraalVM 25.6 (#120); our own macros on Hearth; an ATC trial on one lane (D19); **the verification skeleton** (`design/verification.md`): the Stainless spike (§7: sbt 2 with the fork compiler and plugin, the run-time library of D24, the JSON verdict, `-Werror`), the generated check projects and `stainless.conf`, M-VERIFY, E-VERIFIED, the §5.9 canaries, and `kernel-verified` (deep time, the `int8range` encoding) | every canary fails with its id, every capture canary with the capture checker's error, and compiles with the flag off; every §5.9 canary fails with its verdict or id; `kernel-verified` is proved in CI with the cache off and its law suites pass on the shipped bytecode; a native "hello" server and CLI build in CI with capture checking on and `kernel-verified` linked in; the kernel's law suites pass; a PR that edits enforcement paths without the owner's enforcement signature, or loosens a rule, fails the integrity job, and one that adds a rule, signed by the owner, passes it | 6–8.5 | — |
| **M1** | Platform | `util.database` (Transactor, write permits, advisory lock, Flyway with V109–V116 copied), `util.runtime` (`Scope`, `fork`, workers as capabilities over Ox, `design/runtime.md` §2), `util.storage`, `util.process`, `util.http` (the `Io` capabilities and the lending brackets), the composition wired with `kindlings-di` (spike, `design/dependencies.md` §2), `util.log`, `util.identity`, `util.jobs` (its lifecycle table in `util.jobs`' verified part), `util.settings` with the config parts; the operations runtime with authentication (G69–G71), `Granted`, `/api/session`; the server shell (`server.instance`: version, health, about, config, settings, restart, reload); the CLI shell from descriptors; the web shell (routing, request type, entitlements, CSS generation) | `settings.json` and the instance operations of `openapi.json` match; the new server starts on a restored live copy and Flyway applies nothing; the data check reads every row of the util tables; the jobs' lifecycle table is proved | 7.5–9.5 | M0 |
| **M2** | `personal`, the template slice | bookmarks, notes, reading, seen, `Referable`; end to end through REST, MCP, CLI and web | the personal lines of all inventories; contract suites on both twins; read equivalence for personal operations | 1–2 | M1 |
| **M3** | Library, read side | sources (get, view, passages, export, aliases), findings and the map feed, citations (neighbors, graph, contradictions), labels (facets), search, histogram, aggregate, query and schema, the `/source` page; `library-verified`: filter normalisation and histogram bins; page arithmetic in `kernel-verified` | `search-sql.txt`; `oracle/library/{search,citations,sources}`; read equivalence for every library read; `PagesOracleSuite` for `/source`; normalisation proved idempotent and meaning-preserving, bins disjoint and covering | 4.5–6 | M2 |
| **M4** | Library, write side and acquisition | put, patch, rename, delete, lint and fix, import; ingest and re-OCR with the converter; acquisition (discover, refs, assess, retractions, followups, ingest by identifier, archive, candidates, research state, acquire why); collections; the plugin host, guard and grants; first-party fetchers, archive.org and Calibre plugins; the acquire worklist; the YAML spike of D21 on the source notes | `oracle/library/{written,referrers,exchange,lint}`, `oracle/acquisition/*`; the plugin testkit suites; write equivalence for library writes; the allow-list scan passes on every first-party plugin | 6–8 | M3 |
| **M5** | Research | articles (all operations), versions, coverage, review state, check and lint, export and import, the `/article` pages; `research-verified`: the coverage and critique pairing | `oracle/research/*`; read and write equivalence; `CliHelpSnapshotSuite` lines for `article`; the pairing proved | 4.5–6 | M4 |
| **M6** | Catalogue | places (gazetteer, names, overrides, hierarchy, merge, footprints, fetch/load/rebuild, site types), periods (seed, PeriodO), events (catalogues, corrections, rederive, links, candidates, leads), attestations, evidence, map tiles and undated cells; gazetteer and event-catalogue plugins | `oracle/catalogue/*`; tile equivalence on the live copy; map budgets at live density | 6–8 | M3 |
| **M7** | Media | assets and IIIF, thumbnails, links, imports, covers, figures, licences, the pictures' map layer; media plugins | `oracle/media/*`; read and write equivalence | 3–4 | M6, M4 |
| **M8** | Data management | backup, restore (quiescing), vacuum, storage figures, bundle export (streamed, #139) and import, merge planning, sessions, apply and ledger, the Markdown mirror, the seed, the lint runner with every area's checks; `util.data`'s verified part: the merge planner's decisions (renames, folds, idempotence) and the merge lifecycle | `oracle/data/*`, `oracle/{data-tree,alias-tables,job-kinds}`, `MergePlanOracleSuite`; cross-reading of backups and bundles with the current app (`migration.md` §4.6); the planner's decisions proved | 6.5–9 | M5, M6, M7 |
| **M9** | Automation | runs, steps, leases, the toolbox and agent MCP endpoint, model chains, allowances, quotas, the AI providers (HTTP plugins; command-line runtimes as plugins, G40), workflows contributed by library and research, managers, scheduler (non-blocking tick), autopilot, approvals, goals and objectives, worklists, activity, the agent-definition generator; **tool grants as capabilities** per role (`design/agents.md` §2); a spike of TACIT as a sidecar runtime (`design/agents.md` §3, D18); `automation-verified`: the approval, autopilot and manager policies, the run and approval lifecycles, allowances and quotas | `oracle/automation/**` (transcripts a specification only, not regenerated: #67, #626), `toolbox.json`, `PluginTreeSuite`; write equivalence of scripted runs; the §5.8 canaries of `enforcement.md` for tool grants; the generated role → tool table equals today's `workflows.txt` allowlists; the policies and allowances proved | 11–15.5 | M5, M8 |
| **M10** | Web UI | Explore (map, timeline, layers, filters, results), Library, Research, Activity, Settings, Setup, windows, item pages, phone and tablet layouts | every line of `inventory/web.md`; browser tests and budgets at live density; screenshots for the docs | 10–14 (in parallel from M3) | M3 onward |
| **M11** | Packaging | both native images with generated metadata, Sloth, the bundle, installers, relink kit, JVM mode, signing and provenance, the install's Maven repository and plugin templates, `smoke.sh`, the docs site and reference pages generated from the registry | `inventory/packaging.md`; `smoke.sh` beside the live install; `plugin-template-check.sh` | 4–6 | M9 |
| **M12** | Verification and cut-over | the full §4 verification on a fresh restore, two rehearsals, the §6 decisions, the cut-over and the rollback window, the docs refresh (#87) | `migration.md` §4 and §5 | 3–4 | all |
| **M13+** | Planned features after the cut-over | the "after" lines of `inventory/planned.md`, each as its own issue: accounts (#99), notifications (#95), assistants (#112, #113), Docker, external Postgres, S3, OpenTelemetry (#103, #108–#110), offline web (#64), OCR plugins (#107), Windows bundles (#77), TACIT as an agent runtime if D18 adopts it, separation checking and capture checking in `plugin-api` once they are stable (`design/capabilities.md` §2, §6), …; every open issue by theme, with the first six weeks' order: [`post-cutover-roadmap.md`](post-cutover-roadmap.md) | per issue | — | M12 |

Where each milestone stands against its acceptance column: `STATUS.md` (2026-12-12: M0–M6 started, none accepted
whole; M8 and M10 only through pieces earlier slices needed — `util.data`'s storage figures and credits, the web
shell; M7, M9, M11–M13 not started), with the evidence in `m<N>/acceptance.md`.

**Total M0–M12: about 73–101 lane-weeks** (estimate; capture checking adds about a week to M0 and the tool grants and
the TACIT spike about two to M9; Stainless adds about five to seven and a half: 1–1.5 in M0 for the skeleton and the
kernel's proofs, 0.5 in M1, 0.5–1 each in M3 and M5, 1.5–2 in M8, 1–1.5 in M9). With three steady lanes and a fourth
on the web UI from M3, that is roughly five and a half to seven and a half months of calendar time, assuming the
owner reviews and decides within a few days. The largest uncertainties: the compiler plugin's rule set on real Scala 3
trees (M0), capture checking with the libraries' macro output on a stable compiler (M0, `design/capabilities.md` §5),
Stainless's fork compiler beside the stable one in sbt 2 and the cost of the proofs (M0, M8, M9,
`design/verification.md` §7, §8), the merge planner (M8, 2.4 k lines today), the automation engine (M9, the largest
area), and the web UI's budgets at live density (M10).

## Order and parallelism

```
M0 ─► M1 ─► M2 ─► M3 ─┬─► M4 ─► M5 ─┬────────────► M8 ─► M9 ─► M11 ─► M12
                      ├─► M6 ─► M7 ─┘
                      └─► M10 (web, follows each area as it lands)
```

The planned "core" items of `inventory/planned.md` are not separate milestones: each is built in the milestone of its
area (the registry, principals, revisions and idempotency in M1; plugin grants and the guard in M4; the non-blocking
scheduler in M9; virtualised lists in M10).

## Enforcement in place at each milestone

All of `enforcement.md` §5 is on from M0, capture checking included (§5.8; the web projects as the M0 spike decides)
and verification (§5.9: every verified part is generated with its check project from M0, empty until its milestone);
later milestones add no rule switches. The architecture table is written
whole in M0 (every area and part of `design/modules.md`, most of them empty projects at first), so no milestone needs
an enforcement change to start. What grows is what the rules look at: the registries gain operations, the
architecture tests gain services and stored shapes to check, the canaries stay as they are.
