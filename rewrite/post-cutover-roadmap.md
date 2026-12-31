# The roadmap after the cut-over (proposal, 2026-12-23)

Status: **proposal** for the owner. It covers the work that starts once `next` replaces `master` (about New Year). Every
issue open on 2026-12-23 (93, from `gh issue list --state open`) is placed in a theme. Three bodies of designed work
without an issue of their own are placed too: the MCP redesign (`design/mcp-redesign.md`), the plugin ids at rest
(`design/plugin-ids-at-rest.md` on branch `plan-plugin-ids`, `8a15928cd9`) and the post-cut-over designs
(`design/post-cutover.md`: chat #696, artifacts #697, goal board #475; `design/workflow-floor.md`: #149). The verdicts
build on the issue audit of 2026-12-23 against `origin/next` `ab2fba45bd`. This document re-checks them at
`dc2065c47b` where the tree has moved since.

How to read an item:

- **delivers**: what changes in the app for the person using it, or for whoever builds it.
- **size**: lane-days, meaning one lane working continuously with tests and docs. These are planning figures, not
  commitments.
- **risk**: L, M or H, with the reason when it is not L.
- **decision**: what the owner must choose before or during the work. "—" means nothing to decide.

Lanes: at most **three sbt-building lanes** at once on the owner's Mac, plus at most one lane that never starts a JVM
(the Python converter, shell scripts, docs, investigations). That keeps the four-lane ceiling.

## 0. Summary

| theme | open issues | scheduled in weeks 1–6 | size of the whole theme (lane-days) |
|---|---:|---:|---:|
| T1 Closes at the cut-over, done or superseded | 9 | — (closures only) | ~2 (bookkeeping) |
| T2 Goals and automation you can read | 17 | 13 (incl. the floor, the board and #131 begun) | 115–140 |
| T3 Agent surfaces and AI | 7 (+ the MCP redesign) | MCP redesign T0–T5, chat C1 begun | 135–175 |
| T4 Acquisition, ingest, converter, collections | 11 (+ plugin ids) | 5 + plugin ids | 60–85 |
| T5 Places, periods, events, media data | 8 | 2 | 55–80 |
| T6 Web UI | 7 | 0 | 45–70 |
| T7 Wire and data correctness, enforcement | 13 | 5 (#140 in MCP T2; 4 re-triaged) | 30–45 |
| T8 Build, CI, release | 14 | 4 (#52 only prepared) | 45–65 |
| T9 Deployment and platform | 7 | 0 | 60–90 |
| **total** | **93** | | **~550–750** |

The first six weeks (§12) deliver four things. The goals say why they stall, with history, reasons, decide-by dates
and the decision split (T2). The agents get the redesigned MCP tools (T3). The floor and the goal board ship (T2), and
the data fixes and plugin ids land (T4, T7). A no-JVM lane takes the converter, docs and investigations alongside.

## 1. T1 — Closes at the cut-over, done on next, or superseded (9)

None of these is post-cut-over work. They are listed so the issue count adds up, and so the owner can close them on
the day.

| # | item | verdict | evidence | action |
|---|---|---|---|---|
| 179 | Re-implementation plan | closes at the cut-over | the plan's own tracking issue | close when `next` becomes `master` |
| 626 | Retire the master oracle replays | in progress (M12 S5), finishes at the cut-over | `rewrite/m12/oracle-retirement.md`: 15 suites retired, reduced or converted (`02558979b2` and earlier) | close at the cut-over |
| 67 | Regenerate the stale engine transcripts | **superseded** by #626 | `milestone-status.md` M9 S0: "no longer required (#626)". `migration.md` §4.2 and `m9/acceptance.md:555` still ask for it and need aligning | close; fix the two docs |
| 171 | Drop the netty override | **done on next** | `3a35472e24`: tapir 1.14.2, whose POM depends on `netty-all` 4.2.21.Final; next has no override | close |
| 255 | plugin-api POM needs histmersion-lint_3 | **done on next** | `c274c38939`: generated plugin projects compile and package against the installed `maven/` offline, "without a resolver or the caller's Maven repository"; recorded in `dc2065c47b` (M11 S4) | close after M11 S4 is accepted |
| 10 | Legacy `oa-index` mapping | **decided** (owner, 2026-12-23: drop it); removed | `design/plugin-ids-at-rest.md` §1. The smoke block went in `2569b0bca3`; the plugin-ids lane reports a block naming no installed plugin (§3.5) | close when that lane lands, before the cut-over |
| 130 | Scheduler tick blocks on searches | **cut-over scope** (M9 S12, the non-blocking tick) | `m9/plan.md` Q6 keeps #130 before the cut-over | close with M9 S12 |
| 79 | Dependabot alerts | closes at the cut-over | `master` takes next's fresh dependency set | re-scan on day 1; open one issue for any alert left |
| 87 | Refresh the docs site last | M12 owns the cut-over pass | `roadmap.md` M12 | keep open: it repeats before the first release (§8) |

## 2. T2 — Goals and automation you can read (17)

The owner's research stalls without saying why (#121's diagnosis: 214 goals, 82 seeding, 49 untouched since October,
416 acquire items linked to no goal). This is the theme with the most direct value. The M9 parity+ issues (#121,
#124–#129, #131, #148, #72, #11, #116) were moved to after the cut-over. #130 stays before it (T1).

Two corrections to the plan files go with that move. `milestone-status.md` (line 159 and item 17) and `m9/plan.md` Q6
still say "before the cut-over", and need updating to match.

| # | item | delivers | size | depends on | risk | decision |
|---|---|---|---:|---|---|---|
| 124 | Goal status history, progress, estimated finish | each goal shows its transitions, recent rate and an ETA, or "can't estimate: blocked on X"; CLI, MCP, web | 3–4 | migration `V118__goal_status_history.sql` (owner decision 2026-12-18); M9 S2's transition point; S12's `ObjectiveProgress.facts` | L | **when V118 ships.** `migration.md` line 188 says "the first release after the rollback window", while `m12/plan.md` §0 (2026-12-22) dropped the window ("fix forward", S3 may carry V118+). Recommendation: the first release after the cut-over |
| 148 | "Needs your decision" splits *waiting for you* from *autopilot will handle* | the decisions pill, approvals pane and digest count only what waits for the person, and say when the autopilot will decide the rest | 4–5 | M9 S8 `DecisionPolicy`/`AutopilotPolicy` (one copy of the rules) | M: the disposition must come from the same policy code, or a law fails | — (the body is decided) |
| 72 | A held auto approval shows its decide-by date | `CapReached`/`PlanTooLarge` holds show their reason and date on three surfaces | 2 | #148 (same disposition); `approvals.auto_wait` storage, so a migration unless it is derived | L | whether `auto_wait` is stored (migration) or computed from the policy on read. Recommendation: computed |
| 128 | Every hold, drop and starve reason is shown on its goal | the latest reason per goal on the goal page, overview, CLI and MCP; the confusing texts fixed | 3 | S12 `Pass.Why`, `Manager.Item.Hold` | L | — |
| 125 | Unfinished-goals limit deadlocks planning; stopped reviews never reopen | 45 never-planned goals get planned; stopped reviews restart | 3–4 | S12/S13 scheduler | M: changes what the autopilot does on the live data, so rehearse on a restored copy | how a goal "stuck past N passes" is reported (N as a setting) |
| 11 | Runless manager items counted under the review pipeline | manager pages stop inflating the review's numbers | 2 | S11 managers | L | — |
| 121 | Goals say why they are not finishing (the umbrella; what is left after its children: "waiting for you" with acquire items linked to the goals they block) | a goal whose automatic acquisition is exhausted is marked *waiting for you* and lists what to obtain; importing an item un-blocks it | 4–5 | #124, #128, #148; acquire↔goal links (T4 #176 data) | M | whether the owner inbox waits for #95 or starts as a list on the goal page and overview. Recommendation: the list now, #95 later |
| 126 | A done-definition per goal and a convergence check | goals close when their definition is met; divergent goals pause spawning and ask to narrow, split or accept | 5–6 | #124; the planning workflow's answer schema | **H**: a new concept in planning, and it changes the agents' prompts | the done-definition's fields (scope, needed articles, coverage) and the divergence threshold |
| 127 | Dropped proposals and empty sweeps become goal-linked work; sweeps rank relevance | about 580 wasted sweep runs stop; a source-starved proposal creates goal-linked acquire items | 5 | `AcquisitionSweepRules`, M9 S9 workflows | M: ranking quality is judged on live data | — |
| 131 | Auto-ingest linked off-topic papers to goals | a relevance check refuses an off-topic link; a report of the 170 suspect links for review | 3 | #127's relevance measure | M | the owner reviews the suspect list before anything is unlinked |
| 129 | Scheduler view and a user-guide page on scheduling | what runs next, when, and which limit holds each goal; `histmersion agent schedule` | 4 | S12 `SchedulerService.dry`; shares the floor's F2/F3 read of the last pass | L | — |
| 116 | Switch AI providers on and off from the web UI; say clearly when none is on | the owner never again runs with no AI and no sign of it | 3–4 | M10 S7 settings; plugin enable/disable through `SettingsOperations.Save` | L | whether new providers are off by default (#78's open decision) |
| 117 | Agent runtimes reach the agent MCP endpoint on loopback; every refusal logged | Codex and other CLI runtimes stop failing behind a public proxy URL | 1–2 | — (next still defaults `mcp-url = ""` to `public-url + /mcp/agent`, `reference.conf:1476`) | L | — |
| 149 | Workflow floor | a live isometric view of where work stalls and why (`design/workflow-floor.md`) | 11.5–12.5 after the cut-over (F2, F3, F5b, F6); 17.5–20 if F1, F4 and F5a have not ridden along with M9/M10 | S12's pass, #148's `DecisionPolicy`, M10 S1/S2/S10, the Playwright harness | M: the art (F5a) needs the owner's review | floor D1–D8 (§11) |
| 475 | Goal board (kanban with nested goals) | columns per status, swimlanes per root goal, drag to change state or parent (`post-cutover.md` §4) | 10–13 | #124/V118, S12 facts, M10 S1/S8 | M | KQ1–KQ7 (§11) |
| 95 | Notifications: one feed, inbox, CLI and MCP | decisions waiting, runs and jobs finished, backups and so on, in one inbox with subscriptions | 10–14 | #148's disposition (what is worth interrupting for) | M | event kinds and default subscriptions; browser notifications on or off |
| 48 | Review Orca; borrow cost per task advanced and comparing models on results | a written comparison, then issues for what is worth taking (token cost per goal advanced; `agent compare` across models) | 2–3 review + per issue | — | L | which findings become issues |

Theme total: about 115–140 lane-days, including #95 and the Orca follow-ups.

## 3. T3 — Agent surfaces and AI (7 issues + the MCP redesign)

| # | item | delivers | size | depends on | risk | decision |
|---|---|---|---:|---|---|---|
| — | **MCP redesign** T0–T5 (`design/mcp-redesign.md` §7) | about 25 task-shaped tools in toolsets instead of one tool per operation; token budgets and cursors; structured refusals; an eval set with a baseline. Target: input tokens per review step down by at least a third | 22.5–30 | M9 accepted (the cut-over); D6(a) superseded for MCP (owner: the redesign follows the cut-over, 2026-12-22) | M: composite tools can hide permissions (R8 mitigates); small models and union schemas | Q2–Q9 (§11). Q1 is answered: after the cut-over |
| 696 | Chat with the corpus | a read-only chat on a chosen model whose answers cite sources, places and events; web and CLI (`post-cutover.md` §2) | 20–27 (C0–C7); +3–4 for token streaming (C8) | MCP T2 (else C0's 2-day fallback), M9 engine and budgets, M10 S1 windows | M: ungrounded text; cost of long conversations | CQ1–CQ10 |
| 697 | Artifacts | agent-made pages from the corpus, versioned like articles (AQ12 decided), served in a sandbox (`post-cutover.md` §3) | 27–30 (A1–A8); +3–4 for free HTML and export (A9) | chat C1–C4; an enforcement-only PR for `artifact-runtime`; the Playwright harness | **H**: browser sandbox behaviour (opaque origins, CSP `sandbox`); a new Scala.js part | AQ1–AQ11 |
| 112 | Research assistant in the app | progress questions, creating goals and acquisitions through the app's write paths with confirmation | 12–18 | chat (#696) as the conversation engine; T2 (#121/#124/#128) for "why" answers | M: writes from a chat need the confirm path | which writes it may do, and whether each one needs a confirmation |
| 113 | Admin assistant in the app | explains settings, reads logs and health, retries jobs, with confirmation | 12–18 | chat; T7 #65 log follow-ups | M | which admin actions it may take |
| 114 | Development context in this repo; research sessions use the app only | the research workspace holds no development context; it reaches everything through the app's MCP and assistants | 3–5 | MCP T5 (skills rewritten once), #112 | L | where the research workspace's skills live after the split |
| 82 | Local models: a measured trial on the extractor role, then local embeddings | the extractor runs on a local `llama-server` if its quote-check pass rate holds | 5–8 | M9 providers (`ai-local`); MCP T0's eval set gives the harness | M: hardware-bound results | llama.cpp's server vs Laya (licence); which model |
| 865 | Semantic search over sources, passages and articles (`research/semantic-search.md`) | hybrid lexical + vector search (pgvector in the bundled PostgreSQL, a keyless local embedder plugin, reciprocal rank fusion after the filters); `mode` on `search`/`passages`, `similar` on `related`, for the agents and the web | 25–32 (S0–S8) + 9–12 agent side (A0–A4) | S0/S1 on lane D (no JVM); S2–S7 after MCP T2; shares llama-server with #82 L1, whose M2 it absorbs | M: retrieval quality on this corpus (S0 gates it); backfill takes one to two nights | D1–D11, A1–A6 (`research/semantic-search.md` §14) |
| 75 | Mistral Vibe as an AI provider | a fourth CLI runtime beside Claude Code, Codex and opencode, off by default | 3–4 | M9 S5 CLI runtime plugins | L | whether it passes the no-paid-third-party rule (check its auth first) |

Theme total: about 135–175 lane-days, and about 170–220 with #865 (opened 2026-12-31, after this plan's issue count).

## 4. T4 — Acquisition, ingest, converter, collections (11 + plugin ids)

| # | item | delivers | size | depends on | risk | decision |
|---|---|---|---:|---|---|---|
| — | **Plugin ids at rest, §3.2 recording** (`design/plugin-ids-at-rest.md`) | new acquisition attempts and import reports record which plugin answered (`acquire_attempts.source_plugin`, a nullable column; `"plugin"` in the answers' JSON) | 2–3 | the next forward migration after V118; the design's §3.1/§3.3–§3.5 (pre-cut-over, per its §3.6) | L | confirm the split: pages and total reads before the cut-over, the recording migration after it |
| 164 | Stored bodies hold host-path figure links | no stored OCR body holds a host path; the render stops normalising them every time | 2 | a one-off idempotent data migration, backed up first | M: rewrites user data | approve the data migration (and its version slot) |
| 163 | Calibre gaps listing accepts a server without `storedOriginal` | the field is required end to end; the column is always shown | 0.5–1 | — (next: `Collection.Export` keeps an `Option` with a CLI fallback to `false`) | L | — |
| 176 | Open-access acquire items aren't fetched | of the 172 OA items fetched by none, most get fetched: bot-wall hosts handled, timeouts tuned, unlisted copies found | 6–10 | acquisition plugins; owner's `--legal-only` stance | M: bot walls are external; no circumvention | which hosts are worth a browser-like fetch or a manual hand-off list |
| 98 | Edited books, corporate authors, non-Latin names get proper authors and citekeys | no more `anon…`/`editedby…` citekeys; editors marked "(ed.)" | 3–4 | the citekey rules (`Citekeys`) | L | transliteration scheme for Cyrillic and others in citekeys |
| 97 | Fetched originals reach Calibre automatically | the end-of-turn "N sources not in Calibre" reminder stops firing for ordinary ingests | 3–4 | the Calibre plugin's write-back; a host-side follow-up after ingest | M: Calibre's GUI lock | — |
| 135 (rest) | Zotero as a second "local library" collection; subprocess providers; data-only web plugin panels | Zotero next to Calibre under the generic `library <name>` command (done: `b018676a21`) | 8–12 | the collection SPI | M | whether Zotero is first-party or a user plugin |
| 94 | Converter: upgrade docling and pymupdf4llm, side by side (no-JVM lane) | newer OCR, with a recorded comparison of text, speed and memory | 2–3 | — | M: pymupdf4llm 2.0 is a major version | accept the comparison before pinning |
| 93 | Converter: page numbers and running heads leak into text (no-JVM lane) | cleaner book text, so quotes match their passages | 2–3 | #94 first (measure on the new versions) | L | whether to re-OCR the affected books (a job, user data) |
| 101 | OCR without shipping Python | a JVM/native OCR experiment (ONNX via FFM) with a packaging fallback; unblocks Windows | 10–15 | — | **H**: research spike | go/no-go after the spike |
| 107 | OCR providers as plugins | docling behind an SPI, byte-identical; a second provider per job | 6–8 | plugin SPI; #101 optional | M | SPI shape (part of the plugin generation) |
| 84 | Semantic Scholar key how-to (no-JVM lane) | a verified sign-up row in the credentials guide | 0.5 | secret references done; a human sign-up | L | the owner follows the sign-up (it needs an account) |

Theme total: about 60–85 lane-days.

## 5. T5 — Places, periods, events, media data (8)

| # | item | delivers | size | depends on | risk | decision |
|---|---|---|---:|---|---|---|
| 655 (rest) | Histogram year 0 | the page's workaround (`Bar.of`, `Astronomical.of`) goes, since the bins were fixed in `0665c96fda` | 0.5–1 | — | L | — |
| 85 | Verify the GVP licence and citation (no-JVM lane) | the Credits page meets GVP's actual terms | 0.5–1 | the site reachable past Cloudflare | L | — |
| 91 | Deterministic, order-independent place merge | the same places whatever the import order; duplicates such as Asine ×5 merged by cross-ids | 10–15 | — | **H**: rewrites the derived place table at 1.79 M sites; needs a rehearsal at live density | merge precedence per field (names, geometry, dates) |
| 92 | Built-in gazetteers as plugins | Pleiades, GeoNames, Wikidata, TGN, Natural Earth and the seed become disable-able plugins on the SPI | 10–15 | #91 (plugins contribute observations) | M | the order: #91 first (recommended) |
| 90 | Gazetteer coverage: dating, OSM heritage, national registers | fewer undated sites (94 % today); medieval, Byzantine and Ottoman monuments | 10–20 | #91, #92 | M: licences of national registers | which registers (licence check per source) |
| 89 | Pleiades import keeps more; the place card shows it | descriptions, types, connections, references, links, accuracy, name periods on the card | 4–6 | #92 if Pleiades has moved by then | L | — |
| 88 | Period presets beyond Europe and the Near East | PeriodO presets for Asia, Africa, the Americas, Oceania, grouped by region | 3–4 | — | L | which authorities |
| 83 | Rijksmuseum media collection | an eleventh keyless media plugin | 3–4 | media SPI | L | — |

Theme total: about 55–80 lane-days.

## 6. T6 — Web UI (7)

| # | item | delivers | size | depends on | risk | decision |
|---|---|---|---:|---|---|---|
| 102 | Lists without pagination | scroll through thousands of sources, articles, events, pictures | M10 scope (`roadmap.md`: virtualised lists in M10, core D7); 6–10 if it slips past the cut-over | M10 | M: ≤100 ms at live density | — |
| 168 | People and access says "one person for now" | the section says what it does today | M10 S7 scope; 0.5 if it slips | — | L | — |
| 96 (rest) | The task bar covers the timeline | the browser test at three widths and the phone and tablet layouts (grid row done: `e2d8ff56c2`) | 1–2 | the Playwright harness | L | — |
| 63 | CSP: plugin image hosts, proxied stored images, sanitised SVG | `img-src` and `media-src` stop allowing any https host | 4–6 | media plugins declare hosts (SPI); a server image proxy | M | — (decided 2026-11-20) |
| 65 | Structured log follow-ups | a "What happened" tab per job, run or source; provider names; refused requests logged | 5–8 (re-triage first: items 5–6 are master code) | next's log has three open §6 rows (tool and provider events, resumed traces, problem id) | L | — |
| 106 | Interactive tutorial | a guided tour of map × timeline, search, articles, autopilot, which can be resumed | 8–12 | M10 done; after T2 so it explains the final screens | L | — |
| 64 | The web UI works offline | cached data served when the server is unreachable, marked possibly stale | 15–25 | M10; service worker plus IndexedDB | **H**: cache invalidation across upgrades | — (decided 2026-11-20); delta sync later |

Theme total: about 45–70 lane-days (more if #102 slips).

## 7. T7 — Wire and data correctness, enforcement (13)

| # | item | delivers | size | depends on | risk | decision |
|---|---|---|---:|---|---|---|
| 73 | StrictJson's typed problem reaches the client | forms, CLI and agents can point at the offending field (`Undeclared`, `Misplaced`) | 2–3 | partly done (`Undecodable.Failure.Stray`) | L | — |
| 140 | KindlingsSchema → Schema bridges | the last two bridges go (`LibraryAgentTools.scala:184`, `ResearchAgentTools.scala:94`), or a Kindlings issue | 1 (+ upstream) | Kindlings release schedule (owner's) | L | whether next's two bridges are what the issue means; else close as superseded. These files are rewritten by MCP T2 anyway, so fold it into T2 |
| 74 (rest) | Named provenance slice 4 | catalogue and acquisition write bodies name their creator; views show it | 3–5 | request attribution done (`63425b4fbb`); MCP Q9 (creator per call or per session) | L | MCP Q9 |
| 14 | patch `--json` | functionally done (`b018676a21`) | 0 | the generated CLI's acceptance (`migration.md` §6 "needed") | L | accept the generated CLI and close |
| 133 | No GET writes except named caches and the log | bundle export, event links and searches become explicit actions | 2–4 (verify first) | `enforcement.md`: read handlers get `ReadTx` | L | verify the rule holds on every operation, then close or fix the stragglers |
| 139 (rest) | Bundle export streams from the first byte | a cold live-size export via REST and CLI recorded (export is about 75 s since `15f0fbb5e5`, `f47637c81d`, `171d5d290d`, `99b63a0db3`) | 1–2 | — | L | — |
| 66 | Data-safety follow-ups | item 1, the restored copy's schema diff, belongs in M12's data check | 0.5 (re-triage) | — | L | close: item 2 is G94 under `-Wvalue-discard`/`-Wnonunit-statement` (`enforcement.md` §5, `DiscardedOutcome`), item 3 is the `Transactor` capability under capture checking |
| 54 | SQL readability follow-ups | master code. Next has E-SQL and nested `Frag`s; the one idea that may carry is `allOf`/`anyOf` parenthesising OR parts | 0.5 (re-triage) | — | L | close as superseded, or keep only `allOf`/`anyOf` if next's `joined` has the OR grouping bug |
| 78 | Deploy rehearsal follow-ups | master bugs (re-check each on next) and two owner decisions | 1 (re-triage) + fixes | — | L | AI providers off by default for a new install (yes/no); gitleaks allowlist for Pleiades ids |
| 71 | Runner flakes and budget figures | master's flake list; next's suites differ | 0.5 (re-triage) | #626 | L | what `releaseToListMs` should time, or drop the question (it measured master's page) |
| 661 | Unused E-NULL map-facade exception | the exception goes, and the integrity check reads a deleted admitted canary as a tightening | 1–2 | an enforcement change the owner signs | L | which option: teach `base-canaries`, or keep the exception |
| 539 (rest) | arch4s for the remaining invariants | twins, repository confinement, layering cycles and permissions checked over TASTy (one rule on: M-ARCH-CONVERSION) | 6–10 | M-ARCH's registries (no lane today) | L | which rules first |
| 514 | Versioned migrations that also upgrade old bundles on import | a bundle from an older version imports into a newer one | 8–12 | the first migration that changes a carried shape after the cut-over | M | typed migration steps shared with bundles, or a separate bundle version chain |

Theme total: about 30–45 lane-days.

## 8. T8 — Build, CI, release (14)

| # | item | delivers | size | depends on | risk | decision |
|---|---|---|---:|---|---|---|
| 9 | Legacy installer flags | `--local-build` and `--no-trust` become usage errors (still in next's `install-common.sh`, `codesign-identity-macos.sh`, `signing.sh`) | 0.5 (no-JVM lane) | — | L | — (design says "not carried"); could also land before the cut-over |
| 120 (rest) | GraalVM 25.6 | the bundle smoke on 25.6 (pin moved: `25be21d3ec`) | 0.5–1 | M11 S7 smoke | L | — |
| 69 (rest) | sbt-kubuszok | `projectType` per module and the POM metadata (plugin adopted: `ad3319cf7a`, now 0.2.7) | 1 | #80 for ScalaLibrary modules | L | — |
| 70 (rest) | CI native image | a smoke test and a broken-metadata canary added to the native job (`e8084fe20d` builds and self-checks both images) | 1–2 | — | L | — |
| 111 | Stale entries in the reachability metadata | a build check fails on an entry naming nothing on the class path | 1–2 | M11 S2 (generated metadata) may already cover it | L | — |
| 136 | Crema re-test per GraalVM release, verdict as an ADR | an ADR on runtime plugin loading | 2–3 | heavy native builds; free memory | M | — |
| 137 | Check oracle/graal for the two Crema bugs (no-JVM lane) | links or "not known" recorded in the Crema ADR | 0.5 | #136's ADR | L | — |
| 51 | Docs are the user guide and ADRs (no-JVM lane) | buried decisions become ADRs; next's `docs/research-*.md`, `plan.md` and `design.md` go | 3–5 | — | L | the owner confirms each extracted ADR's wording |
| 52 | Purge refactor-audit/ and the research docs from history | a slim repository (6.1 GiB of history gone) | 1–2 + owner session | #51; every open branch merged; a verified bundle of every ref | **H**: rewrites published history and force-pushes `master` | when; the owner runs or approves the force-push |
| 80 | Snapshot publication and signing | third-party plugins build against published snapshots | 2–3 | the owner's GPG key and Sonatype credentials | L | provide the credentials |
| 86 | MiMa on plugin-api at the first release | binary compatibility checked from release 1 | 1–2 | a first release | L | — (by its title, at the first release) |
| 81 | One memory budget for the bundled Postgres | `runtime.postgres.memory` = auto, the rest derived and checked | 2–3 | — | L | accept the proposal (RAM/8 within 512 MB…8 GB) |
| 76 | PostgreSQL 19 | the bundle and test cluster on 19 | 4–6 | 19 and PostGIS on conda-forge | M: moving the live data | `pg_upgrade` or dump/restore, after a rehearsal |
| 77 | Windows bundles | a Windows bundle in the optional workflow | 15–25 | #101 helps (no 1 GB Python) | **H** | — (optional until a release) |

Theme total: about 45–65 lane-days.

## 9. T9 — Deployment and platform (7)

| # | item | delivers | size | depends on | risk | decision |
|---|---|---|---:|---|---|---|
| 99 | Accounts and sign-in | an install that trusts no network; accounts, then SSO | 15–25 | D8: the principal model is already in place, so accounts add sign-in and storage | **H**: security | password storage, session model, OIDC later |
| 103 | Use an existing PostgreSQL | connect, migrate and back up against a server the app did not start | 4–6 | secret references | M | — |
| 108 | S3-compatible storage | originals, figures and caches on MinIO, S3 or R2 | 6–10 | `util.storage` as the one gate (already true) | M | — ("maybe" in the issue) |
| 110 | Docker images | `docker compose up` gives a working instance | 4–6 | #103, #108 | M | — |
| 109 | OpenTelemetry with a lean local viewer | connected traces of requests, jobs and runs | 6–10 | the structured log | L | which local viewer |
| 105 | Outgoing HTTP through a proxy | every upstream request, plugins included, through a configured proxy | 3–5 | the one outbound client (M4 P1) | L | — |
| 104 | Evaluate a desktop wrapper | an ADR: Tauri or an alternative, or no | 2–3 | — | L | the ADR's decision |

Theme total: about 60–90 lane-days. None of it is in the first six weeks.

## 10. Duplicates and overlaps

| issues | relation | proposal |
|---|---|---|
| #121 ⊃ #124, #125, #126, #127, #128, #129, #131 | #121 is the umbrella; its children carry the work | close #121 when its last child and the "waiting for you" item (T2) land |
| #67 ↔ #626 | #626 makes #67 moot | close #67 (T1) |
| #171 ↔ #79 (netty item) | the same netty override | #171 done; drop the netty line from #79 |
| #168 ⊂ #99 / M10 S7 | the caveat text is M10's; the multi-user part is #99 | close with M10 S7 |
| #129 ↔ #149 | both show the scheduler's last pass; F1's declarations document the topology for #129's guide | one read (F2/F3) serves both; build them in one lane |
| #148 → #72, #149, #95 | the disposition is shared | build #148 first; the others read it |
| #112, #113 → #696 | the assistants are roles on chat's engine (`post-cutover.md` §2.1) | schedule after chat; no second conversation model |
| #114 ↔ MCP T5 | the skills are rewritten once, for the new tools | do #114's split at T5 |
| #140 ↔ MCP T2 | the two bridges sit in the hand-written agent tools T2 deletes | close #140 with T2 |
| #91 → #92 → #90, #89 | plugins contribute observations to the deterministic merge | #91 first |
| #101 → #107, #77 | the JVM OCR is one provider, and it removes Windows' biggest blocker | spike #101 before #77 |
| #51 → #52 | purge only what #51 removed | in that order, one owner session |
| #65 item 2 ↔ plugin ids §3.2 ↔ #74 | recording which plugin did something | one convention (`Creator.Automated(plugin, …)`) |
| #133 ↔ #139 | bundle export was one of the GET writes | close together |
| #136 ↔ #137 ↔ #120 | the Crema ADR is re-checked at every GraalVM bump | one lane, one ADR |

**Done on next or superseded:** #171 (`3a35472e24`), #255 (`c274c38939`, recorded `dc2065c47b`), #67 (superseded by
#626), #66 (superseded by `-Wvalue-discard`/`-Wnonunit-statement` and the capability `Transactor`; item 1 goes to
M12), #14 (functionally done, `b018676a21`, waiting on the generated-CLI decision), #10 (decided, removal on
`plan-plugin-ids`). **Likely superseded, to re-triage:** #54, #71, #78 (master code). **Partly done** (the rest is
in the tables): #69 (`ad3319cf7a`), #70 (`e8084fe20d`), #120 (`25be21d3ec`), #655 (`0665c96fda`), #96 (`e2d8ff56c2`),
#135 (`b018676a21`), #74 (`63425b4fbb`), #139 (`15f0fbb5e5` …), #73, #539.

## 11. Decisions needed

Grouped by when they block. Each has a recommendation in its source document where one is given.

**Before week 1:**

1. **V118's release.** Ship `V118__goal_status_history.sql` in the first release after the cut-over. Then
   `migration.md` line 188 ("after the rollback window") has to change to match `m12/plan.md` §0's fix-forward.
2. **The post-cut-over migration order.** V118 (#124), then the plugin ids' `acquire_attempts.source_plugin`, then
   #164's one-off normalisation of stored bodies (rewrites user data; backed up first). Versions are consecutive
   (E-MIG), so these lanes take migration slots one at a time. Approve #164 as a data migration.
3. **Plugin ids split.** The pages, total reads and settings notes (design §3.1, §3.3–§3.5) go before the cut-over,
   and the recording migration (§3.2) goes after it. Confirm.
4. **The parity+ move.** Confirm that #121, #124–#129, #131, #148, #72, #11 and #116 are after the cut-over, and that
   #130 stays before it. Then `milestone-status.md` and `m9/plan.md` Q6 get updated to match.
5. **MCP redesign** Q2 (toolsets: one path each, or a parameter; default set research + curation + acquisition), Q3
   (do interactive sessions write directly, or propose?), Q4 (Markdown only, or also `structuredContent`), Q5 (keep
   raw `sql`), Q6 (verb-first names, R3), Q7 (the CLI stays per operation), Q8 (batched reads as operation changes),
   Q9 (the creator declared per session or per call).
6. **Floor** D1 (add a fourth status, "scheduled": recommended), D2 (poll with a revision), D3 (canvas with DOM
   proxies, a new ADR), D4 (own layout), D5 (declared topology with laws), D6 (did F1, F4 and F5a ride along before the
   cut-over? This changes the floor's size by 7–8 days), D7 (sub-goals in goal scope), D8 (no index on
   `manager_events(at)`).

**During weeks 1–3:**

7. **#126** the done-definition's fields and the divergence threshold. **#125** N for "stuck past N passes".
   **#72** `auto_wait` stored or computed.
8. **#78** AI providers off by default for a new install (yes/no), which also sets #116's default; the gitleaks
   allowlist for Pleiades ids.
9. **Goal board** KQ1–KQ7. All recommendations: five status columns with blocked as a badge, swimlanes per root,
   `PatchGoal` with a revision, free moves with confirmation, focus order, REST and CLI only, S12's facts as the
   measure.
10. **#661** teach `base-canaries` that deleting an admitted canary is a tightening (an enforcement change you sign),
    or keep the exception.
11. **Closures:** #14 (accept the generated CLI), #54, #66, #71 (drop `releaseToListMs`), #133 (after verification),
    #140 (fold into MCP T2).

**Before weeks 5–6 (chat and the later themes):**

12. **Chat** CQ1–CQ10. All recommendations: a workflow in the engine, an event-level long-poll, REST and CLI only,
    backups but not bundles, model knowledge shown apart, no raw `sql`, a picked place and no geolocation, caps of
    0.50 USD and 12 calls per turn and 5 USD per conversation, tools after T2, a fresh CLI invocation per turn.
13. **Artifacts** AQ1–AQ11 (AQ12 is decided). The most consequential is AQ3, letting the agent write artifact versions
    directly, an exception to "agents read; people write". Next come AQ1, typed blocks first, and AQ10, a new Scala.js
    part.
14. **#121's owner inbox:** a list on the goal page now and #95 later (recommended), or wait for #95.

**Later, per theme:** #91 merge precedence; #90 which registers; #98 transliteration in citekeys; #101 go/no-go; #76
upgrade method; #52 when to purge (force-push of `master`); #80 credentials; #81 the memory proposal; #99 the account
model; #75 the provider rule check; #82 llama.cpp's server or Laya.

## 12. The first six weeks

Assumptions: the cut-over has happened and the release carrying V118 is allowed (decision 1). The weeks are lane-weeks
of five lane-days each. **The first two days of week 1 in every lane are kept for fix-forward** on the live app
(`m12/plan.md` §0). Lanes A, B and C build with sbt; lane D never starts a JVM. Lane A carries the migrations in order
(decision 2), so no two lanes race for a version.

| week | lane A: goals and automation (sbt) | lane B: agent surfaces (sbt) | lane C: data, then floor and board (sbt) | lane D: no JVM |
|---|---|---|---|---|
| 1 | fix-forward; #117 (1–2); #116 provider switch (3–4) | fix-forward; MCP **T0** baseline and eval set (0.5–1) | fix-forward; plugin ids §3.2 recording (2–3, migration after V118); #164 data migration (2); #163, #655 rest (1–2) | #9 installer flags; #85 GVP licence; #84 the Semantic Scholar row (with the owner's sign-up); #79 re-scan |
| 2 | **#124** + V118 (3–4); #148 decision split (start) | MCP **T1** the projection (5) | **floor F2** model (3.5); #129's read shares it | #94 converter upgrade, side by side |
| 3 | #148 (finish, 4–5 total); **#72** (2) | MCP **T2** research toolset (5–7.5); folds in #140 | **floor F3** snapshot and operation (3); **#129** scheduler view (start) | #93 running heads on the new versions; #48 Orca review (reading only) |
| 4 | **#128** reasons (3); **#11** runless items (2) | T2 (finish); MCP **T3** curation (start) | #129 (finish, 4 total); floor **F5b** window and canvas (3–4), after the owner's F5a review | #51 docs become ADRs (the owner checks the wording) |
| 5 | **#125** deadlock (3–4); #121's "waiting for you" (start) | MCP **T3** (finish); **T4** acquisition and automation (2.5–5) | floor **F6** browser tests and budgets (2); board **K1** (3) | #137 Crema bugs upstream check; #66, #54, #71 and #78 re-triage notes for the owner |
| 6 | #121's "waiting for you" (finish, 4–5); #131 off-topic links (start) | MCP **T5** instructions and docs (2.5); chat **C1** model (start, 3) | board **K2** (2–3) and **K3** (start) | #52 preparation (every branch merged, verified bundles); the force-push waits for the owner's session |

If floor F1, F4 and F5a did not ride along before the cut-over (floor D6), lane C needs about 7–8 more days. Then F4
and F5a take week 2 and everything in lane C slides about 1.5 weeks; the board moves to weeks 7–8.

**Delivered by the end of week 6:** providers you can switch on and off, with a visible "no AI" state; agent runtimes
that reach the MCP endpoint behind a proxy; goal history with ETAs; *waiting for you* split from *autopilot will
handle*, with decide-by dates; a reason on every goal; the planning deadlock fixed; goals blocked on acquisitions say
what to get. Agents work on the new task-shaped tools, with a recorded eval showing whether the token target was met.
The scheduler view and the workflow floor ship, and the goal board is mostly done. Plugin ids are recorded for new
acquisitions, host-path figure links are cleaned out of stored bodies, and the converter is upgraded with running
heads stripped. Several stale issues get closed.

**Next in line (weeks 7–12, same lanes):**

- lane A: #126, #127, #131 (finish), then #176, #98 and #97 (acquisition quality).
- lane B: chat C2–C7, then artifacts A1–A8.
- lane C: board K3–K4, then #95 notifications, then #73, #74 and #139.
- lane D: #101 spike notes and #136 (needs a native build, so it runs only when lane D has the memory), and #88
  research.

T5's gazetteer work (#91, #92, #90, #89) and T9 start after week 12, unless the owner moves them up.

## 13. Risks across the plan

- **Fix-forward eats the first week.** The first days after the cut-over may surface parity gaps the checks missed.
  The plan keeps two days per lane. If more is needed, lane C's data items move first, because they carry no
  dependency.
- **Migrations serialise lanes.** V118, the plugin ids column and #164 must land in order, each rehearsed on a
  restored copy. Lane A owns the order.
- **The owner's review is on the critical path** for F5a's art, the #126 definition, the MCP eval verdict after T2, and
  the decisions in §11. A decision that takes longer than about three days slides that lane by the same amount.
- **Behaviour changes on live research.** #125, #126, #127 and #131 change what the autopilot does. Each is rehearsed
  on a restored `*_test` copy with the scheduler's dry pass before it goes live.
- **Memory on the Mac.** Three sbt lanes plus the Playwright runs of the floor and board are near the ceiling. Native
  builds (#136, release smoke) run only when free memory allows, and never beside three sbt lanes.
