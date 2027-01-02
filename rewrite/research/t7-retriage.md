# T7 re-triage against next (2027-01-02)

The roadmap's theme T7 (`rewrite/post-cutover-roadmap.md` §7) asked for #14, #66, #54, #71 and #78 to be re-checked
against next's code, with a recommendation each: close with evidence, or the fix that remains. This lane did not close
any issue. The coordinator closes them from this page. The re-check starts from `rewrite/research/web-wire.md` T7.4 and
T7.7–T7.10, and checks each claim at `origin/next` as of this branch (`0e48df0385`). The last section records the #133
audit that this lane's check (`GetGrantSuite`) closes.

## Summary

| issue | state on next | recommendation |
|---|---|---|
| #14 patch `--json` | still open: `article patch` declares its whole-patch input as `--json` | fix (0.5 d): rename the input to `--patch`, then close |
| #66 data-safety follow-ups | items 1 and 3 done; item 2 open (4 file-store deletes discard an `Either`) | fix as one enforcement PR (E-DISCARD, 1.5–2 d), then close; or close and move item 2 to its own issue |
| #54 SQL readability | items 2–4 superseded; item 1 open in a new shape (6 hand-written AND/OR reducers, two unparenthesised) | fix (0.5–1 d): `util.database.Condition.allOf` / `anyOf` with laws, then close |
| #71 runner flakes, budgets | master's flake list does not carry over; `releaseToListMs` is declared and never measured; 5 fixed sleeps in the web tests | fix (1–1.5 d), once Q-71 is settled; then close |
| #78 deploy rehearsal | 3 of 8 items done, 3 belong to M9/M10 slices, 2 open (abandoned-request event, `smoke --url`); one owner decision | fix the 2 open items (1–1.5 d). **Owner decision needed**: do AI providers ship off for a new install? |

## #14 — `patch` / `article patch`: `--json` takes the patch

**On next.** The CLI is generated from the operation descriptors (`b018676a21`). `histmersion patch` (source) takes
its body as `--body` and has the ordinary `--json` output switch, so half of the issue is gone. `article patch` has not
changed: `ArticleOperations.PatchArticle`'s projection declares `baseline = Some(name("json"))`
(`modules/research/wire/src/main/scala/com/histmersion/api/research/articles/ArticleOperations.scala:118`). The CLI
kernel therefore withholds the `--json` output switch from that command (`cli-kernel/.../Invocation.scala`, the
`baseline.isEmpty` branches). `docs/user-guide/reference/cli.md:131` and `:188` still document the exception.

**Recommendation: fix, then close.** Rename the baseline input to `--patch` (Q-14 / G112, which the owner accepted as
recommended). `--json` then becomes the output switch, as on every other command, and the `baseline`-named-`json`
special case leaves the CLI kernel. Update the CLI reference (the generator rewrites the table; the prose at l. 131 and
188 by hand) and the `migration.md` row. Size 0.5.

## #66 — data-safety follow-ups

**Item 1, the restored copy's schema diff:** done. `77f91e318e` ("Data check: jobs read through the row type, and
the restored copy's schema") and `3609ec2d9c` ("Compare restored schemas with the active migration version") put it in
the data check.

**Item 3, write permits captured into deferred code:** done by capture checking. `WriteTx` and `Granted[P]` are
capabilities. The canaries `modules/enforcement-canaries/canaries/capture/TxClosureEscapes`, `TxReturned` and
`GrantEscapes` prove that a write permit cannot be captured into a closure that outlives its scope.

**Item 2, no discarded outcome of a file-store write:** open. `-Wvalue-discard` and `-Wnonunit-statement` force a
discard to be written as `val _ = …`, but `val _ =` is accepted for any type. On next, four file-store deletes drop an
`Either[Problems, …]`:

- `util/plugins/infra/.../guard/GrantedFiles.scala:43` (`val _ = folder.delete(temporary)`)
- `cli/.../PluginInstall.scala:201` (`val _ = plugins.delete(sum)`)
- `automation/infra/.../models/CodexHome.scala:98` (`val _ = files.deleteEmpty(child)`)
- `automation/infra/.../agents/generation/TreeWriter.scala:44` (`val _ = root.delete(key)`)

**Recommendation: fix item 2 with the E-DISCARD rule (`web-wire.md` T7.7), then close #66.** The rule refuses a `val
_ =` or a discarded statement whose type conforms to `Either[Problems, ?]`. The sanctioned handling is to propagate it,
fold it, or record it as a `ProblemRaised` log event. It is an enforcement-only PR and the owner signs it, so it gets a
branch of its own, after #661 (below) has corrected `base-canaries`. The PR fixes every site the rule finds, the four
above included. Size 1.5–2. If the owner wants #66 closed now, close it with items 1 and 3 as evidence, and open a
one-item issue for E-DISCARD.

## #54 — SQL readability and three small follow-ups

**Items 2–4: superseded.**

- 2 (`SqlNumber` counted apart): next has no `SqlNumber`. E-SQL types SQL literals.
- 3 (`IngestQueue` loses the interrupt flag): master code. On next, `NonFatal` lets `InterruptedException` through, and
  a catch that relies on an interrupt names it (AGENTS.md).
- 4 (Scalafix fixtures pin a Scala version): the `//> using scala` directives left in `tools/refactor` belong to
  scalameta scripts, which parse sources and do not need the build's Scala.

**Item 1: open, in a new shape.** No shared AND/OR combinator exists, and six hand-written reducers remain:

- `library/infra/.../search/PostgresSearchRepository.scala:337` `all`: AND-joins its parts **without parentheses**;
- `…/PostgresSearchRepository.scala:341` `any`: parenthesised, but its empty case is `TRUE`;
- `catalogue/infra/.../events/PostgresEventRepository.scala:100`, `:102`, `:123`: parenthesised per pair;
- `research/infra/.../articles/PostgresArticleRepository.scala:402`: AND-joins **without parentheses**.

Both unparenthesised `all`s are correct today only because every OR part they receive comes already wrapped. `any`'s
empty-is-`TRUE` is guarded by `Option.when(….nonEmpty)` at each caller.

**Recommendation: fix, then close.** Add `util.database.Condition.allOf(parts)` / `anyOf(parts)`: each part
parenthesised, empty `allOf` = `TRUE` and empty `anyOf` = `FALSE`. Replace the six reducers, and add a law suite
(`allOf(Vector(a OR b, c))` binds as `(a OR b) AND c`; the identities). The SQL snapshot suite may change only by the
added parentheses. Size 0.5–1. No owner question.

## #71 — runner flakes and budget figures

**Master's flake list does not carry over.** `DataOracleSuite`, `LabelPlacementSuite`, the autopilot window test, the
split test and the camera-eases test are master suites, or master canvas code that M10 S4 rewrites. Next's CI
timeouts had a different cause, fixed by ADR 0126 (batch linking on CI).

**What applies to next:**

- `releaseToListMs` is declared (`modules/web/test/budgets/figures.mjs:7`, 600 ms) and never measured: nothing else
  under `modules/web/test` names it. A budget that nothing measures cannot fail.
- Five fixed sleeps: `budgets/paths.mjs:131`, `:133`, `:142`, `:194`, and `oracle/capture.mjs:54`. The ones at 131–142
  pace input; 194 waits for a state. `oracle/capture.mjs` records master's frozen oracle and is no test.
- The detection-power and "measurement changed" items refer to master's budgets job. Re-check them once next's budgets
  job has history.

**Recommendation: fix, then close.** Measure `releaseToListMs` as the time from the pointer release to the first frame
in which `#list` holds the new filter's rows (a `MutationObserver` on the row count plus `requestAnimationFrame`). Pace
input with `page.mouse.move(…, { steps })`, wait on states, and add a JS build check that refuses `waitForTimeout(`
under `modules/web/test/**` outside `oracle/` (E-JSSLEEP, with a build canary). Size 1–1.5.

**Owner question Q-71:** measure `releaseToListMs` as rendered rows, or drop the figure? Recommended: measure rendered
rows. Dragging the timeline is the main real-time interaction.

## #78 — follow-ups from the deploy rehearsal

| item | next | verdict |
|---|---|---|
| plugin config resolved with the system environment | `PluginsConfig`, `Layers`, `ReferenceConf` resolve with `ConfigResolveOptions.noSystem`; no other bare `.resolve()` in main | done |
| gitleaks allowlist for the Pleiades ids | `.gitleaks.toml` allows the key fields in oracle answers | done (the owner's question answered in practice) |
| the settings editor and a text `server.host` | `server.host` is a list in `reference.conf`; the editor is M10 S7's | fold into S7's settings round-trip test |
| `/api/agents/autopilot` at 0.94 s | the autopilot is M9 S13's | carry the 100 ms budget into S13 |
| `ClusterMotion` ends on a wall-clock `setTimeout` | the canvas layers are M10 S4's; no such `setTimeout` in `web/` or `web-kernel/` | put the motion-clock law into S4's plan |
| no event for a cancelled request | `ServerLog` records any `RequestResult.Failure` as a 404 (`server/util/.../ServerLog.scala:137`); no "client gone" case exists | **open**: add `LogEvent.What.RequestAbandoned(operation, ms)` when netty reports the channel closed, with a test |
| `smoke.sh` cannot target a running server | `scripts/bundle/smoke.py` takes only a bundle directory (`--mode`, `--settings`, `--pg-bin`, …; no `--url`) | **open**: add a `--url` mode that runs the HTTP checks against a running server |
| AI providers off by default | `histmersion.agents.enabled = false` switches every embedded agent off for a new install. The first-party AI provider plugins (`ai-anthropic`, `ai-openai`, `ai-local`) and the CLI runtimes (`claude-code`, `codex`, `opencode`) have no switch of their own and load like any first-party plugin | **owner decision** |

**Recommendation:** fix the two open items (1–1.5 d, one PR), move the three slice items into their slices' plans, and
close #78 once the owner has decided the default.

**Owner decision (not decided here):** should every AI provider ship disabled for a new install? Today the one master
switch, `agents.enabled`, is off. Each provider and runtime loads once agents are switched on, as long as its command
or key is present. The options are: (a) keep the one master switch; (b) give each provider and runtime its own
`enabled`, defaulting to off, so that switching agents on enables nothing until a provider is chosen; (c) default
everything on. #116 (provider defaults) owns the per-provider default, whichever option is chosen.

## #133 — the audit behind `GetGrantSuite`

What "no GET writes except named caches and the log" needs, and how each part is held:

1. **Every GET operation declares a read permission.** 146 GETs (the generated REST index), each with one of the
   seven read permissions. `ReadOnlyGetSuite` (`ce9aed983e`) holds it over the production composition's references.
2. **No GET handler lends a write grant.** A handler names the grant it lends, independently of the operation's
   declaration. `GetGrantSuite` (this lane) serves the test composition to the fixture role `every-reader`, which holds
   the seven read permissions and nothing else, and sends every GET with a placeholder for each capture. No answer may
   be a grant refusal, and more than half of the GETs must reach their handler, so that the sweep is not vacuous.
3. **No read path reaches a write transaction without a write grant.** This is a convention, not a type:
   `Transactor.write` asks for no grant. The audit listed every `transactor.write` call in main (186 sites in 58
   files). It took the enclosing method of each. 103 of them take no write grant, among them the jobs, managers,
   leases, model settings, plan pools, queue, goals, personal marks, identity exchange and upstream quota services.
   Then it listed every call of those methods from surface, controller, handler and server code. None runs on a GET
   path. The hits on read paths were name collisions: `Paging.Size.capped`, `ApprovalService.pending`, and
   `StorageCache.claim`/`release`, an in-memory named cache.
4. **master's GET writes are gone or are named exceptions.** The bundle export is a POST; since #139 it streams and
   stages nothing (`bundle_stage` is the explicit staging action). The event-link apply is a POST
   (`EvidenceOperations.ApplyLinks`). The tile and basemap caches are the named caches. The archive and collection
   searches start a read-only process, which the owner allows as a read. The CORE upstream quota ledger
   (`UpstreamQuotaService.reserve`/`observe`) is written only by candidate searches in acquisition runs and by the
   `oa-core` fetcher behind a POST, not by a GET handler.

**Remaining hardening (optional, an enforcement PR the owner signs):** make item 3 a type, as `web-wire.md` T7.5
proposes. `Transactor.write` would require a `Writing` capability, minted from a write `Granted[P]` or from a
housekeeping mint allowed only in `util.log`, `util.jobs` and the named caches. This would touch about 100 methods and
their callers, and it would correct `enforcement.md`'s rows for E43 and "Agent tools cannot write". Both rows claim an
M-TYPE check that no type carries today.
