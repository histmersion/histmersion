# M12 parity sweep: what next still lacks against master (2026-12-31)

`origin/next` at `0773b7fd1f`, `origin/master` at `f232071fa7`. Read only with `git show`, `git grep` and the
committed contract files; nothing was built, run or exercised. The bar is the owner's (2026-12-22): every capability
of master exists in next or in its agreed replacement (`../migration.md` §6, the stricter checks, the new UI, the
plugin model); no data is lost; research in flight continues. Names and shapes of MCP, CLI and REST do not count.

An item counts as missing only where next's code was read and the capability is not there.

## 1. Summary

| status | count | what |
|---|---|---|
| met | 93 of the audit's 139 rows, plus every config key, lint rule, plugin, MCP tool and CLI command (§3) | |
| agreed difference | 44 of the audit's rows | unchanged; G8 left this group (built), master's ignored `sort` on articles joined it (§2) |
| in flight | 6 open PRs | Settings screens, the linked plugin set (server and page), bundles carrying personal marks and gazetteer corrections, the bundle docs, the proof 2 record (§5) |
| missing, server | 3 | jobs list by time and subject, a gazetteer fetch's dry run, allowance usage per limit |
| missing, page only (the operation exists) | 10 | header badges, background jobs list, focus controls, manager settings, plan a goal, goal-filtered links, acquisition re-check buttons, a run's queue items, resume with a raised budget, event fade playback |
| slow | 1 | the open-approvals list, 121–170 ms |
| to observe at the rehearsal | 2 | L17 and L20 of `live-inflight.md` (need agents on) |

**None of the 14 missing or slow items blocks the switch under the bar.** Each is a readout, a convenience, or a page
control over an operation next already serves on REST, MCP and the CLI. The capability audit's two blockers (G1
vaults, G2 the 80–119 s source writes) have landed. What still gates the switch is the M12 process itself: the
in-flight PRs (#858 above all, since it is about what a bundle carries), the S1/S2 rehearsals with agents on (L17,
L20), and the owner's acceptance.

## 2. The capability audit's gaps (G1–G17), checked against next's code

| gap | state on next | evidence |
|---|---|---|
| G1 secret vaults (KeePassXC, 1Password, Bitwarden) | met | `416437e2a8`; `META-INF/histmersion/plugins/{keepassxc,1password,bitwarden}.conf` in the vaults part |
| G2 source PUT/PATCH 80–119 s | met | `0f96ad4373`: placement reads only the written source's findings; `SourcePlacementVolumeSuite` |
| G3 events ignore source facets | met | `7fde90befd`: `/api/events`, geo, leads and tiles declare `status`, `author`, `topic`, years, box, `goal` |
| G4 `goal` filter gone | met (server) | `7fde90befd`: sources, facets, histogram, findings, events take `goal`; `/api/agents/schedules?goal=` declared. The page does not send it yet (W6) |
| G5 an event's citing articles empty | met | `96a652ec6f`: `EventCitations`, setting `histmersion.events.citing-articles` |
| G6 unknown query parameters ignored | met | `cfd357adab`: 400 `request/UnknownParameter` on every route; `UnknownParameterSuite` |
| G7 `GET /api/ui/counters` | met (server) | `2f656cd609`; the page does not read it yet (W1) |
| G8 merged activity feed | met | `d7403dba50` (server, REST/MCP/CLI), `290fcc7b4b` (Research, Activity, goal History) |
| G9 dashboard readouts | met | `edac5a1972`, `ce65115b34`, `435a24c3a3`, `311a311062`, `f7a40fb489`, `61b4a4f0ef` (slices 1–10) |
| G10 page config keys | met | `d791250e47`: `baseMapSource`, `mapLanguage`, `agentsEnabled`; `plugins` left out (the page reads About and `/api/plugins`), proposed as a §6 row |
| G11 plugin settings | met | `fc23ca007e`, `75ac76d7fe` |
| G12 research state grouping | met | `68e1c965e5` |
| G13 CLI raw JSON | met | `592e38fefc` |
| G14 small surface faults | met | `ed1fb42f8b`, `eb05f2fc0a` (F9), `7906d9455b` (F10) |
| G15 header reads 15–300× slower | met but one | `5f2a450ee1`, `0b73c17ca2`, `ca99736335`, `d88b8cc2e5`; the open-approvals list is still 121–170 ms (S1 in §4) |
| G16 F7, F8 | met | `e4d42a651c` (plan per value: "ro" 21 s → 2 ms), `40c637490b`, `52dcf5b39b`, `76f35b30b5` (union kept, V123) |
| G17 schema hides personal and log tables | met | `a5180ed4b4` (owner veto of that part of §6) |

The audit's other "different" rows: `run_status` needs `compare` (fixed, G14), `provides` empty for AI plugins (fixed,
G14), local `plugin` commands undocumented (fixed, `cli.md` l.295–299; every master subcommand incl. `api-jar`,
`approve`, `kinds` present). Three dropped query parameters were re-checked: `sort` on `/api/articles`,
`/api/events`, geo, leads and tiles is the shared filter's field, which master's article and event reads never applied
(no `sort` handling in master's `ArticleSearch` or the events' repository), so it is no capability and joins the agreed
group. `since`/`until`/`subject` on `/api/jobs` and `dryRun` on `/api/places/fetch` were real filters on master and
are missing (S2, S3).

## 3. What the audit did not walk, mechanically

| surface | master | next | result |
|---|---|---|---|
| REST operations (`contract/openapi.json` against next's `reference/openapi.json`, path captures normalised) | 283 | 310 | 276 by method and path; the other 7 are the audit's agreed renames (`GET /api/bundle` → `POST`, autopilot on/off/drain → `mode`, run/job/manager `{action}` → named routes, `/api/lint/markdown` → `/api/lint/text`) |
| query parameters of shared operations | – | – | dropped: `sort` (no capability, §2), `since`/`until`/`subject`/`upTo` on jobs (S2), `dryRun` on places fetch (S3), ingest attribution and cover `mime` (agreed) |
| config keys (`reference.conf`, nested keys) | 714 | 847 (settings + media) | 0 missing |
| corpus lint rules (`api/checks/Lint.scala` against next's `Rule.Name`s) | 33 | 35 | 0 missing (next adds `duplicate-sha256`, `source-places-current`) |
| first-party plugins (`contract/plugins.json` against next's `META-INF/histmersion/plugins`) | 33 | 33 + fixtures | 0 missing |
| MCP tools (`contract/mcp-tools.json`) | 83 | – | 79 names in next's code; `job_control`, `job_status`, `ping`, `rename_label` are the renames in `surface-renames.md` (`rename_label`'s four kinds are each a rename tool) |
| agent toolbox (`contract/toolbox.json`) | 10 tools | – | all ten are next MCP tools |
| CLI top-level commands (`cli-help.txt` against `reference/cli.md`) | 59 | 73 | 0 missing (`geo-when` → `geo when`) |
| the page (master `web/ApiClient.scala` call sites against next's `…Operations.…` uses in `modules/web`) | – | – | 10 page affordances missing over existing operations (W1–W10) |

## 4. Missing items

Severity: **blocks** the switch / **soon** (fix before or right after) / **can wait**. Size: S under a day, M one to three
days, L more.

| # | item | master evidence | next instead | severity | size |
|---|---|---|---|---|---|
| S1 | The open-approvals list (Decisions) at 121–170 ms; it reads every row's proposal text to page 20 | header read in rehearsal F12 (`rehearsal-2026-12-28.md` l.94), live 22 ms | `ApprovalControllers.scala:281` `pageOf` after `d88b8cc2e5`; the narrower list read is recorded as open | soon | S |
| S2 | Jobs list by time window and subject (`since`, `until`, `subject`, `upTo`) | `modules/api/.../Api.scala:2395–2407` (`ListFilters.jobQuery`), `ListFilters.scala:109,170`; the page's "Every background job" filters | `/api/jobs` takes `kind`, `status`, `limit`, `before` (now refused, not ignored); the activity feed has `since`/`goal` | can wait | S |
| S3 | A gazetteer fetch as a dry run | `Api.scala:1712` `query[Boolean]("dryRun")`; `GazetteerControllers.scala:84` | `/api/places/fetch` takes `source` only; `places load` keeps its dry run (`GazetteerControllers.scala:71`) | can wait | S |
| S4 | Allowance usage per limit (used, remaining, usable, frees at) | `api/automation/ModelChains.scala:456–465` `LimitStatus`, in `AllowanceStatus` (l.492) | `ModelsInfo.scala:106` `AllowanceStatus(target, source, limits, reservePct, readable)`: the limits as set, no usage; a model's standing and "frees at" are on the chains | soon | S–M |
| W1 | Header board badges (tasks, approvals, acquire with counts; goals, log new-since-seen) and marking a board seen | `web/Notices.scala:72` (`uiCounters`), `:104` (`markSeen`) | the server answers both (`2f656cd609`); no web code reads `ui_counters` or posts a seen mark; the pills poll their own reads | soon | S |
| W2 | Background jobs list ("Background jobs", "Every background job" tabs) | `web/JobsView.scala:184` (`ApiClient.jobs`) | `activity/Activity.scala:76` says "The background jobs list is not available yet."; `GET /api/jobs` exists; jobs appear in the merged feed and one job page | soon | S–M |
| W3 | Autopilot focus controls: pin, unpin, set the cap, back to default | `web/ManagersView.scala:588,615,626` (`setFocus`) | `SchedulerView` shows the goals in focus read-only; `POST /api/agents/autopilot/focus` exists | soon | S |
| W4 | Edit a manager's settings | `web/ManagersView.scala:1954` (`managerUpdate`) | `ManagerPage` has no editor (`rewrite/m10/acceptance.md` §18.1); `PUT /api/agents/managers/{id}` exists | can wait | S |
| W5 | "Plan this goal" on a goal | `web/GoalsView.scala:444,546` (`startRun(PlanGoal)`) | the only run the page starts is the currency check (`research/Research.scala:870`); `start_run plan-goal` on MCP/CLI | can wait | S |
| W6 | A goal's sources in Library and on the map (goal-filtered links) | `web/GoalPage.scala:132` `libraryOf`, `:477` | `explore/Filter.scala:127` sets `goal = None`; the server filter exists since `7fde90befd` | soon | S |
| W7 | Re-check the acquisition list from To acquire (all, one item) | `web/QueueView.scala:432` (`acquireRecheck`) | no web call; `POST /api/queue/acquire/recheck` exists and the re-check also runs on its cadence | can wait | S |
| W8 | The work-list items a run or job wrote, on its page | `web/QueueView.scala:815` (`queueOfJob`) | `RunPage` shows none (`acceptance.md` §18.1); `/api/queue/{list}` still takes the job | can wait | S |
| W9 | Resume a budget-paused run with a raised budget from the page | `web/RunsView.scala:259,275` | `automation/RunControls.scala:29` resumes with `budgetUsd = None`; the REST/CLI resume takes a budget | can wait | S |
| W10 | Event fade playback (events appear and fade over `fadeYears`) | `web/EventPlayback.scala:46` (`alpha`), `FadingLayer.scala` | no fading in `modules/web` (Play steps the period) | can wait | M |

Not counted: the page's browser replays and the live-density 100 ms run (`rewrite/m10/acceptance.md` §3.6, `notYet`),
master's plan refresh mode and plan type on the models page, and the Places/Pictures tabs' filter (listed as partial in
`rewrite/m10/missing-features.md`); these were not read in code here.

## 5. In flight (open PRs into next)

| PR | what it carries | CI |
|---|---|---|
| #823 | master's Settings screens: twelve sections, curated cards, Keys as checked references, plugin switches, backups, Advanced, credits, About | 14 green, 1 pending |
| #838 | the linked plugin set on `GET /api/plugins` and the plugins tool (master's `set`: digest, jars, SHA-256, provides, mode, kit, link time) | 14 green, 1 pending |
| #857 | Settings › Plugins "Added to this install" from that set | 14 green, 1 pending |
| #858 | bundles carry notes, bookmarks, read marks, place overrides, removals and gazetteer aliases (owner decision 2026-12-30) | 14 green, 1 pending |
| #859 | the backups guide's bundle section | in batch #868 |
| #848 | M12 proof 2 record after B6 and the volume tests | in batch #868 |

## 6. Research in flight

`live-inflight.md`: 17 of 20 rows covered by tests. L10 (pending items naming a done run) and L16 (stored
candidate-watch errors) have since been proved (`740341b2b4`, `9d1b28150e`). Two stay to be observed on the restored
copy with agents on: **L17** (a run paused on a held plan pool requeues at the reset; nothing is held live today) and
**L20** (all seven pipelines registered under the owner's real config). Neither is a missing capability; both are the
S1/S2 rehearsal's to check.
