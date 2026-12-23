# Research: T6 (web UI) and T7 (wire and data correctness, enforcement)

Status: **research for the owner**, 2026-12-23, read against `origin/next` `3f4312d4db`. It covers the 20 issues the
post-cut-over roadmap (`plan-post-cutover-roadmap:rewrite/post-cutover-roadmap.md` §6, §7, §10–§12) places in T6 and
T7. The web review on the same base (`.claude/notes/review-web-next.md`) lists the missing features and the bugs of
the rewritten page. This file does not repeat that list. It names the review only where an issue depends on one of
its findings.

Nothing here was built or run. Line numbers are at `3f4312d4db`. Sizes are lane-days, as in the roadmap.

Short forms used below:

- `W/` = `modules/web/src/main/scala/com/histmersion/web/`
- `K/` = `modules/web-kernel/src/main/scala/com/histmersion/web/kernel/`
- `S/` = `modules/server/src/main/scala/com/histmersion/server/`

## 0. What changed against the roadmap's verdicts

Seven findings move a verdict or a size in the roadmap's tables:

| # | roadmap says | next actually has | consequence |
|---|---|---|---|
| 14 | functionally done; close once the generated CLI is accepted | `article patch` still takes `--json <baseline>` (`ArticleOperations.scala:118`, `baseline = Some(name("json"))`), and JSON output for it only works through the global prefix (`migration.md` l. 266) | not done: a 0.5-day rename (§T7.4) |
| 140 | fold into MCP T2 | no `given Schema[A] = summon[KindlingsSchema[A]].schema` bridge exists. The two lines the roadmap names read `.schema` to build an agent tool's input schema, which is a legitimate use. E-SCHEMA refuses a hand-built `Schema` | close now as done, with the evidence (§T7.2) |
| 63 | 4–6 days | the CSP already lists no wildcard image host (`S/WebPage.scala:138-141`: `img-src 'self' data: blob:` + the configured tile origins). W8 (`rel` tokens kept) is done (`Html.scala:327-333`). Card pictures go through the local thumbnail route (`S/views/PictureViews.scala:61-64`). Remote `<img>` in stored text passes the sanitizer (`Html.scala:349`) and is then **blocked by the CSP**, so it shows as a broken image | 3–4 days. The proxy is now a bug fix, not a tightening (§T6.4) |
| 133 | verify, then close or fix the stragglers | every one of the 126 GET operations requires a `*Read` permission, and no GET operation requires a write permission (checked by parsing every `*Operations.scala`). Bundle export is `POST` plus a content-addressed `GET` download. Event links are the explicit `ApplyLinks`. But `Transactor.write` (`domain/kernel/database/Transactor.scala:11`) needs no grant, so the `enforcement.md` row "M-TYPE: service write methods require `Granted[P]`" (l. 318, 327) is a convention, not a type | the rule needs a real mechanism (§T7.5) |
| 66 | close: item 2 is under `-Wvalue-discard` | `val _ = files.delete(key)` compiles and drops an `Either[Problems, Unit]` (`TreeWriter.scala:44`, `CodexHome.scala:96`). The compiler flags force the `val _ =` but do not stop it. Item 3 is covered (`capture/TxClosureEscapes`). Item 1 is done (`77f91e318e`, `3609ec2d9c`) | item 2 becomes a new rule, E-DISCARD (§T7.7) |
| 71 | decide what `releaseToListMs` times | next declares the budget (`modules/web/test/budgets/figures.mjs:7`, 600 ms) but **no test measures it** | delete the figure, or measure rendered rows (§T7.10) |
| 78 | the owner decides two things | the Pleiades question is moot: the gitleaks rule "a key field in a copied oracle answer file" (`.gitleaks.toml:41-46`) already covers it. Providers: `agents.enabled = false` by default (`reference.conf:1425`) | one decision left, and it is #116's (§T7.9) |

## T6 — Web UI

### T6.1 #102 Lists without pagination

**Problem.** Every list fetches `ui.page-size` rows and appends more with "More". At live volumes this means 1,231
sources, 560 articles, 4,247 events and 24,597 pictures. The issue asks for windowed rendering, the whole key list in
one compact answer, filter changes within 100 ms, and the scroll position and selection kept.

**On next.**

- Offset paging everywhere:
  - `W/explore/results/Sidebar.scala:51` (sources), `:281` (events), `:313` (places), `:344` (pictures);
  - `W/library/LibraryLists.scala:40,65`;
  - `W/research/Lists.scala:103`;
  - `W/activity/LogSelection.scala:27`.
- `SearchOperations` pages with `limit`/`offset` (`api/library/search/SearchOperations.scala:148`).
- There is no windowed component in `K/`.
- The review's H1 (every map pan rewrites the `Filter`), H5 (the 20k-row worklog loaded unpaged) and H6 (a replaced
  request is never aborted) sit underneath this issue. A virtual list on top of H1 still re-queries on every pan.

**Options.**

1. Window over offset pages: render only the visible rows, and fetch the page under the viewport by offset. Small,
   but the count and the order drift while the list changes, and deep offsets are slow in Postgres.
2. **A key list plus a detail window.** One answer carries every row's id and sort key in the server's total order
   (the same order the InMemory twin keeps, per the deterministic-order rule). The page renders a window and fetches
   details for the visible ids in batches.
3. Keyset windows prefetched ahead of the scroll. No full key list, but the total count and the scrollbar size need a
   separate count.

**Recommended design: option 2.**

- **Wire.** Per listable kind, one `…Keys` operation next to the list: `SearchOperations.SourceKeys(filter, sort)`,
  `EventsOperations.Keys`, `PictureOperations.Keys`, `ArticleOperations.Keys`.
  - It answers `Keys(total, rows: Vector[(Id, SortKey)], revision)`, sorted by the same SQL `ORDER BY …, id` as the
    list.
  - At 24,597 pictures this is about 0.6 MB uncompressed, about 150 kB gzip: within one request.
  - A `ShowMany(ids ≤ 200)` returns the row details in the order asked.
  - Both are `GET` reads with the list's read permission, so they go into the registry and the generated CLI with no
    extra code.
- **Web-kernel.** `K/list/Window[A]` is a pure model with laws:
  - the visible range from `scrollTop`, the row height and the viewport height;
  - overscan of one screen;
  - a selection kept by id across a key-list change.
  - The Laminar view is a spacer whose height is `--list-h` and rows placed with `--row-y` (CSS custom properties, per
    "styling lives in CSS"). Detail batches go through `Request` newest-wins, with the review's H6 abort added.
- **Keyboard.** Up/Down/PageUp/PageDown/Home/End move the selection by index in the key list, and the window follows.
  The selection and the scroll anchor go into the hash (`UiState`), so a reload restores both.
- **Rule.** A list view with no total count and no `Window` is a finding. This is a review rule for M10 S5/S6. No
  lint is proposed here.

**Done when.** The issue's own bar: the browser budget test at live density (no long task over 50 ms when scrolling
the full source and picture lists; a filter change within 100 ms) and Playwright cases for keyboard navigation and a
kept scroll position.

**Size.** 6–8, if the review's H1 and H6 are fixed first (1–2 more otherwise).

**Order.** After M10 S5 and S6 build the lists. Fix H1 and H6 first.

**Owner question.**

- **Q-102.** Is one compact key list per list acceptable (≤ ~150 kB gzip for pictures), or must it be keyset windows?
  *Recommended: the key list.* It makes the count, the scrollbar and keyboard jumps exact, and its order is the
  server's total order.

### T6.2 #168 People and access says "one person for now"

**Problem.** The section must say what it does today, without a caveat.

**On next.** `W/settings/Installation.scala:37-44` shows "One person, one key" and then the caveat "Individual
accounts and role management are not available here." Meanwhile `InstanceOperations.Session`
(`api/settings/instance/Session.scala`) already answers the session's `principal` (`local | person | anonymous`), its
`permissions` and its `operations`.

**Design.**

- Render the session: "This browser acts as *local owner*", with the permissions as a read-only list.
- Show where access comes from: the network rule and the key, read from `Session`.
- Delete the "not available" sentence.
- No new operation is needed.

**Size.** 0.5. **Order.** Any time. It fits with M10 S7, where Settings is built.

**Owner question.** None here. #99 (accounts, T9) will later add the account list to this section.

### T6.3 #96 (rest) The task bar covers the timeline

**On next.**

- The task bar is the shell grid's last row (`e2d8ff56c2`; `.wm-taskbar` in `modules/web-kernel/src/main/css/style.css:434-448`).
- `DeskSuite` covers minimise and restore.
- Playwright 1.64.1 is a dev dependency (`package.json`), and the browser suites are in `modules/web/test/`.
- The oracle already defines the phone, tablet and desktop viewports (`modules/web/test/oracle.test.mjs:32`).

**Design.** Add `modules/web/test/desk.test.mjs`. In Explore it opens a window and minimises it, then asserts four
things:

- the timeline's bounding box does not intersect the task bar's;
- a drag on the timeline changes the hash's period;
- the task-bar button restores the window;
- the map canvas has the same size before and after.

It runs at the three oracle widths. The phone and tablet cases skip with a visible reason until M10 S11 builds those
layouts, and are then switched on.

**Size.** 1 now, plus 0.5 at S11. **Order.** After the review's own S1/S5 fixes. It needs no other issue.

### T6.4 #63 CSP: plugin image hosts, proxied stored images, sanitised SVG

**On next.**

- `WebPage.policy` (`S/WebPage.scala:118`) is `default-src 'self'` and so on. `mapPolicy` (`:138-141`) adds only the
  configured tile origins (`TileOrigins.of`, `S/Serving.scala:1750`). No wildcard host remains.
- Pictures shown in cards and the media popup are local:
  - `Picture.Url.thumbnail` (`S/views/PictureViews.scala:61-64`);
  - IIIF through `IiifOperations` (`W/explore/MediaPopup.scala:47-55`).
- The sanitizer admits `<img src>` with any http(s) raster URL (`Html.scala:175`, `:349`, `Href.scala:16-30`). The CSP
  then blocks it, so a stored-text image renders broken.
- W8 is done: `blankRel` keeps the page's own tokens and adds `noopener noreferrer` (`Html.scala:327-333`).
- SVG is in the refused list (`Html.scala:268`).
- The plugins' manifests already name their hosts (`plugin-api/.../Plugin.scala:50`, `Http.scala:7`).

**Recommended design.**

1. **An image proxy operation.** `MediaOperations.Remote(url)` is `GET /api/images/remote?url=…`, with `MediaRead`.
   - It fetches through the one outbound client.
   - It only fetches from hosts in the union of the enabled media plugins' manifest hosts plus
     `media.remote-image-hosts` (a new `reference.conf` key, default empty). This is also the SSRF guard: no private
     address, no redirect off the list.
   - It has a byte cap (`media.remote-image-max-bytes`) and accepts only `image/png|jpeg|gif|webp` by sniffing the
     magic bytes.
   - The answer is cached as a **named cache** under `util.storage`, keyed by the URL's SHA-256. This is one of #133's
     named exceptions.
   - It answers with `Content-Security-Policy: default-src 'none'` and `X-Content-Type-Options: nosniff`.
2. **The sanitizer rewrites rather than admits.** `Html.sanitize` takes a `RemoteImages` function. On the server
   renderers, an allowed host's `img src` becomes the proxy path. Any other remote `img` becomes a link with its `alt`
   text, so it is never a silent broken image. This stays pure: the function is a parameter, and wire-kernel learns
   nothing about servers.
3. **`media-src`.** No page plays remote media today, so `default-src 'self'` already covers it. Add an explicit
   `media-src 'self'` so that a later relaxation is visible in a diff.
4. **SVG** is decided by Q-63 below. Recommended: SVG only as an image (`<img src>` through the proxy, or a stored
   `data:image/svg+xml`). A browser runs no script inside an SVG loaded as an image. Inline `<svg>` markup stays
   refused. No SVG tag allow-list is then needed in `Html.sanitize`.
5. **Tests.**
   - Property suite: a remote `img` is rewritten for allowed hosts and turned into a link otherwise.
   - Proxy suite: a host off the list, a private IP, a redirect off the list, oversize, wrong magic.
   - Browser test: an article with an allowed remote image renders it, and the CSP report is empty.

**Size.** 3–4. **Order.** First in T6. #64's service worker must fit this CSP.

**Owner question.**

- **Q-63.** The owner asked (W3) "can't SVG be sanitised?". Options: (a) SVG only as an image (proxy or `data:`),
  inline markup refused; (b) an SVG tag allow-list in `Html.sanitize` (drop `script`, `foreignObject`, `on*`, external
  `href`/`xlink:href`, cross-document `<use>`). *Recommended: (a).* The browser's image context is the sanitizer, and
  every stored or upstream SVG still shows. (b) is a second parser to keep safe against a format with many escape
  routes.

### T6.5 #65 Structured log follow-ups

**On next.** Re-triaged item by item:

| item | next | left |
|---|---|---|
| 1 "What happened" tab | `LogOperations.Events` filters by subject (`Subject.Source/Job/AgentRun/Request`, `api/log/LogEvent.scala:88-93`); Activity reads it (`W/activity/LogSelection.scala`) | the tab on the job, run and source pages (M10 S9 item pages) |
| 2 plugin name on provider events | the plugin guard records `ProviderCalled(plugin, operation, took, outcome)` (`util/plugins/ProviderCalled.scala:14`, `guard/PluginCall.scala:20`), but the log's `What.ProviderCalled(upstream, host, status, ms)` has no plugin, and nothing feeds one into the other (`migration.md` l. 508, "open") | feed `PluginCall`'s journal into the log, adding `plugin` to `What.ProviderCalled` |
| 3 refused requests logged | `ServerLog` wraps every request, refused ones included, and records the status (`S/ServerLog.scala:110-146`) | a test only: a refused request (403 `access`) leaves a `RequestAnswered` with its status |
| 4 file at its cap | `JournalFiles` | a test filling it to the cap and reading it back |
| 5 G47self names | master code | close |
| 6 drain at shutdown | there is no `close()`. Shutdown calls `writer.round()` once (`S/Serving.scala:1777`, `:1787`), and `store(pending, recording.batch.limit)` takes a batch limit (`LogWriter.scala:31`); no test shows that one round empties a larger backlog | `LogWriter.drained(deadline)`: loop `round()` until the inbox and backlog are empty or the shutdown grace has passed, then write a `Lost` for the rest |
| 7 Activity from the log | owner: later | keep, as its own issue |

**Design.** Items 2, 3, 4 and 6 are one PR on `util.log` plus the plugin guard. Item 2 uses the plugin-id convention of
`design/plugin-ids-at-rest.md` §3.2 (`Creator.Automated(plugin, …)`, roadmap §10), so the plugin id is spelled
the same in the log and in the creator columns. Item 1 lands with M10 S9.

**Size.** 2–3 now (2, 3, 4, 6), plus 1 inside S9 (item 1). **Order.** After plugin ids §3.2, which it reuses.

### T6.6 #106 Interactive tutorial

**On next.** `W/setup/Wizard.scala` is the first-run setup. There is no tour model and no help menu yet. The screens
the tour explains are M10 S3–S10 and the floor and goal board (T2).

**Design.**

- **A tour is data.** `Tour.Step(target: Class, title, body, advance: Advance)`. `Advance` is one of: on a click of the
  target, on a hash change matching a predicate, or "Next".
- **Targets are existing CSS classes** (`Class.ExploreSidebar`, …), so a renamed class breaks `CssTokensSuite`-style
  checks rather than the tour silently.
- **Progress** is kept in `PersonalOperations` as a bookmark-like `tour:<name>` record, so it resumes in any browser.
  No new table is needed if personal notes can carry it. Otherwise it needs one small migration.
- **Accessibility.** The tour overlay is a `role="dialog"` with focus trapped and Escape to leave. The highlighted
  control gets `aria-describedby` pointing at the step.
- Four tours: map × timeline, search, articles, autopilot.

**Size.** 6–8 (less than the roadmap's 8–12 if the tours are data and the screens are stable). **Order.** Last in T6,
after M10 and T2's floor and board, so it describes the final screens.

**Owner question.**

- **Q-106.** Does progress live on the server (per person, survives a browser change) or in browser storage?
  *Recommended: the server*, as personal data. It survives a cleared browser, and backups and bundles carry it.

### T6.7 #64 The web UI works offline

**On next.** There is no service worker and no IndexedDB. The CSP already allows `worker-src 'self' blob:` on map pages
(`S/WebPage.scala:140`). No read operation answers "changed since"; only bundles take `since`.

**Design** (the owner's decisions of 2026-11-20 kept):

- **A service worker** (`web/sw.js`, plain JS, served by `WebPage` like the other assets) caches the app shell by build
  id. For `GET /api/**` it goes network-first. On a network failure it answers from IndexedDB and adds the header
  `X-Histmersion-Stale: <stored-at>`.
- **`K/request/Fetcher`** reads that header and sets a `Stale(at)` signal. The shell shows the "may be out of date"
  mark as a class (`is-stale`), not a style.
- **Writes** (`POST/PUT/PATCH/DELETE`) are refused locally while offline with `Outcome.Unreachable`, and the form keeps
  its draft (the drafts exist: `W/settings/Draft.scala`; notes have drafts).
- **Limits.** An LRU over 250 MB of data and 100 MB of tiles, counted in IndexedDB. These are two `reference.conf`
  keys served through `/api/config`.
- **Delta sync.** Each cached list answer stores its `revision`. On reconnect the worker re-asks
  `…Keys?since=<revision>` (T6.1's key lists grow an optional `since`) and fetches details only for changed ids. This
  makes #102's key lists a prerequisite and removes the need for a second sync protocol.
- **Across upgrades** the data store is kept and marked old. Only the shell cache is keyed by build id.

**Size.** 12–18 (below the roadmap's 15–25, because #102's key lists already give the delta source). **Risk H**
(invalidation). **Order.** After #63 and #102.

**Owner question.**

- **Q-64.** Delta sync through the list key operations' `since` (one mechanism with #102), or a separate change feed
  (`GET /api/changes?since=`)? *Recommended: the key lists' `since`.* There is no second protocol, and the revision is
  the one the floor's D2 polls with.

## T7 — Wire and data correctness, enforcement

### T7.1 #73 StrictJson's typed problem reaches the client

**On next.**

- `Undeclared.in` finds stray keys with their path and, for each key, where it belongs if it is declared elsewhere:
  `Key(name, belongs: Option[Vector[Name]])` (`boundary-json/.../Undeclared.scala:10-21`).
- `Undecodable.Failure.Stray(keys)` carries this (`operations/registry/Undecodable.scala:63`, `:98`).
- `ServerAnswers.scala:640` maps it to `Case("Unparsable")`.
- The wire `Problem` is `{group, case, text}` only (`api/kernel/problem/Problem.scala:12`).

**Design.**

- Map `Stray` to two cases:
  - `Misplaced` when every key has `belongs = Some(path)`;
  - `Undeclared` otherwise. A mixed body yields two problems, which the `Problems` non-empty vector allows.
- Give the wire `Problem` an optional `at: Vector[Problem.Pointer]`, RFC 6901 pointers such as `/patch/title`.
  - It is `Pure` on the client (rule 2: the server judges).
  - `Undecodable`'s other failures fill it from `Input` when it is a body field.
  - Every other problem leaves it empty.
- This is the first piece of "the wire `Problem` carries data" that `migration.md` l. 346/350 wait on (kubuszok/kindlings#415). Only an optional
  vector is added, so it does not wait on that issue.
- The web forms mark `[aria-invalid]` on the field whose pointer matches. The CLI prints `at /patch/title`. MCP returns
  it in the problem text.
- Tests: a route test per case (unknown key → `Undeclared` with its pointer; a field one level off → `Misplaced` naming
  where it belongs). The sentence ledger is updated (`Sentence.scala:26`).

**Size.** 2. **Order.** Early. Forms in M10 S6 and S7 can use it from the start.

### T7.2 #140 KindlingsSchema → Schema bridges

**On next.** The issue's target is the bridge `given Schema[A] = summon[KindlingsSchema[A]].schema`. None exists in
main.

- The only hand-written `Schema` given is the newtype lift `NewtypeJson.schema` (`boundary-json/.../NewtypeJson.scala:26`,
  `base.as[T]`), inside the one sanctioned home.
- E-SCHEMA refuses a `Schema` built anywhere else (`enforcement.md` l. 279).
- The `summon[KindlingsSchema[…]]` lines in the `*Operations` files pass the Kindlings instance itself to
  `Operation.json`. That is the API, not a bridge.
- The roadmap's two lines (`LibraryAgentTools.scala:184`, `ResearchAgentTools.scala:94`) read `.schema` to produce a
  tool's JSON input schema, the instance's intended use.

**Recommendation.** Close #140 as done on next, citing E-SCHEMA and the absence of bridges. The issue's literal
done-when ("no `summon[KindlingsSchema` in main") is no longer the right test, because next's operations summon the
Kindlings type on purpose.

**Size.** 0. **Owner question.** None; the decision needed is only the closure.

### T7.3 #74 (rest) Named provenance, slice 4

**On next.**

- `Creator` (`domain-kernel/.../creator/Creator.scala:7-16`) has `Manual`, `Automated(plugin, workflow, agent,
  surface)`, `Unattributed` and `Unknown`.
- `RequestedCreator.of(caller)` reads the `X-Histmersion-Creation` header on **every** request
  (`operations/registry/Calling.scala:18-25`, `Creation.scala:43`).
- `RequestedCreator.of(caller, body)` lets a body's `createdBy`/`via` override the header (`RequestedCreator.scala:33-35`).
- Bodies that carry `createdBy` today: sources (put, patch, import, rename), articles, goals, queue items, acquisition
  worklist, asset links.
- Bundles carry creators (`util/data/exchange/Carried.scala`).

So any caller, MCP included, can already name itself on any write through the header. The issue's "an MCP caller cannot
name itself" is true only for MCP clients that cannot set an HTTP header per call.

**Options for MCP Q9** (where the creator is declared):

1. Per call, in each write body.
2. **Per request, in the header, set once by the MCP session.** The MCP edge maps the session's declared creator
   (`initialize`'s `clientInfo` plus a `histmersion/creator` capability) to the same `Creation.Requested`.
3. Both, with the body overriding (today's state).

**Recommended: 2.**

- The header becomes the only way to state a creator, and the MCP edge sets it from the session.
- The `createdBy`/`via` body fields are removed from the wire records that have them. Wire changes are allowed before
  release.
- One mechanism, and no write body grows a provenance field.
- The architecture check the issue asks for becomes: every create path takes its `Creator` from
  `RequestedCreator.of(caller)` or from a run's context (`Creator.Automated` built by the engine). That is a
  `Creator`-typed parameter with no default, which E-DEFAULT already refuses.

**Remaining work after Q9.**

- Views and the web card show `creation` and `createdAt`: M10 S9 item pages, plus `RequestedCreator.creation`, which
  exists.
- A model step names its model: M9 S7.
- Approval effects carry the run: M9 S8.
- Imports name their plugin: plugin ids §3.2.

**Size.** 3 for the header-only cut and the views, once the M9 slices it reads from exist. **Order.** After MCP T2,
which settles Q9 in practice.

**Owner question.**

- **Q-74 (= MCP Q9).** Is the creator declared per session or per call? *Recommended: per session, by the
  `X-Histmersion-Creation` header the MCP edge sets*, with the body fields removed. An agent that switches role
  mid-session opens a new session.

### T7.4 #14 patch `--json`

**On next.** The CLI is generated from the operation descriptors (`b018676a21`), but `ArticleOperations.PatchArticle`'s
projection still declares `baseline = Some(name("json"))` (`api/research/articles/ArticleOperations.scala:118`).
`cli/kernel/Invocation.scala:64-68,116-118` therefore withholds the `--json` switch from that command, and JSON output
only works through the global prefix (`migration.md` l. 266, accepted as a difference). Source patch and put take
`--body`, so they are fine.

**Design.**

- Rename the projection's baseline option to `--patch` (`baseline = Some(name("patch"))`). It stays the "whole patch as
  JSON" input.
- `--json` becomes the output switch, as on every other command.
- Check that `Invocation.supplied` then needs no `baseline.isEmpty` branches. With no command whose baseline is named
  `json`, the special case can go: one less branch in the CLI kernel.
- Update the CLI help snapshot, `docs/user-guide/reference/cli.md` and the `migration.md` row.

**Size.** 0.5. **Order.** Any time (no JVM-heavy dependency).

**Owner question.**

- **Q-14 (G112).** Name the input flag `--patch` or `--baseline`? *Recommended: `--patch`*, which says what the value
  is. Then close #14.

### T7.5 #133 No GET writes except named caches and the log

**On next.**

- The permission side holds. 126 `GET` operations, each with a `*Read` permission. 0 `GET` operations with a
  `*Write` permission.
- Writes needing a body are POST (`BundleOperations.scala:160-168`, `EvidenceOperations.ApplyLinks`).
- `Transactor.read` runs on a read-only connection (`util/database/PostgresTransactor.scala:25`,
  `setReadOnly(true)`).
- But `Transactor.write[A](work: WriteTx ?=> …)(using NotGiven[ReadTx])` (`domain/kernel/database/Transactor.scala:11`)
  asks for no grant. Service write methods take `Granted.XWrite` by convention (e.g. `SourceService.put`,
  `SourceService.scala:55`), not because the transactor demands it.
- So a read handler, which holds only `Granted.XRead`, can reach a service method or repository path that opens
  `write` without a grant. `enforcement.md` l. 318 and l. 327 claim M-TYPE for both rules, but no type carries them.

**Recommended rule (enforcement-only PR).**

- **The type.** `Transactor.write` requires `(using Writing)`.
  - `Writing` is a sealed capability (an `Authority`, so capture checking keeps it inside the request).
  - It is minted only from a `Granted[P]` whose `P <: Permission.Writes`. `Permission.Writes` is a new marker trait
    that the seven write permissions extend.
  - Or it is minted from `Writing.Housekeeping`, constructible only in `util.log`, `util.jobs` and the named cache
    services (`util.storage` caches, basemap tiles, thumbnails, the remote-image cache of T6.4). This is E-GRANT's
    `Minting` macro with a second allowed locus.
- **Background jobs** run under `Principal.System` and receive their write grant from the scheduler that started them,
  as runs do.
- **The registry law** (M-ARCH, in the `architecture` project's registry checks): for every declared operation,
  `method == GET ⇒ Requires[P]` with `P` not `<: Permission.Writes`. It is true today, so it starts at zero findings.
- **Canaries.**
  - Type-level, in `CanarySuite`'s set: `WriteWithReadGrant` (a service method holding only `Granted.CatalogueRead`
    calls `transactor.write`: does not compile) and `HousekeepingMintedOutsideUtil`.
  - Admitted: `WriteWithWriteGrant`.
  - Build: a fixture catalogue with a GET operation requiring `CatalogueWrite`, which the registry law refuses.
- **Baseline effect.** No baseline exists or is created. The PR that adds the rule must also add `using Writing` (or a
  `Granted.XWrite` that implies it) to every call site the compiler then names. There are about 54 `.write` calls in
  the infra and surface parts, plus the server composition. Most already sit inside a method that holds a write grant.
  A read path that does not is a #133 straggler and moves to an explicit POST.

**Size.** 2–4, as the roadmap says, most of it at the call sites the type finds. **Order.** Early. The stragglers it
finds decide whether #139's closing note is true.

**Owner question.**

- **Q-133.** Approve the `Writing` capability (write grants or the util housekeeping mint) as the mechanism for E43,
  and correct the two `enforcement.md` rows that claim it already exists? *Recommended: yes.* Without it, rows 318 and
  327 overstate what the compiler checks.

### T7.6 #139 (rest) Bundle export from the first byte

**On next.** Export is `POST /api/bundle?since=` staging a content-addressed archive, then `GET /api/bundles/{sha256}`
streaming it (`BundleOperations.scala:160-186`). Writing and reading stream with bounded memory (`15f0fbb5e5`,
`f47637c81d`, `171d5d290d`, `99b63a0db3`). The open items are:

- no recorded cold whole export of the live-size copy through REST and the CLI;
- a *since* export taking 75 s against master's 1.7 s (`m8/acceptance.md` §70, l. 4429);
- the staging `POST` being synchronous. With `server.request-timeout-seconds = 1800` it does not hit tapir's old 60 s
  cut, but a proxy's idle cut can still empty the reply.

**Design.**

1. **Use the backup's pattern for export** (`backups.request-wait-seconds`, `reference.conf:88`: "goes on as a job").
   - The `POST` waits up to `bundles.request-wait-seconds` (new key, default 20).
   - It then answers `202` with the job.
   - The CLI follows the job as it does for `init`, `places load` and `basemap fetch` (`migration.md` l. 324), then
     downloads by digest.
2. **Profile the since export.** The 75 s is a performance bug, not a protocol one. The likely cause is the detached
   owner snapshots planning every owner even when `since` selects few rows. Measure per owner on the restored copy,
   then push `since` into each owner's snapshot query.
3. **Record** the cold whole export and a since export, through REST and the CLI, at live size, in M12's data check.

**Size.** 2–3 (1 for the job wrapper, 1–2 for the since profile). **Order.** Close together with #133 (roadmap §10).

### T7.7 #66 Data-safety follow-ups → one new rule, E-DISCARD

Item 1 is done (`77f91e318e`, `3609ec2d9c`). Item 3 is done by capture checking: `WriteTx` is a capability, and
`modules/enforcement-canaries/canaries/capture/TxClosureEscapes` proves a write permit cannot be captured into a
closure that outlives it.

**Item 2 on next.** `-Wvalue-discard` and `-Wnonunit-statement` (`enforcement.md` l. 175, 307) force a discard to be
written as `val _ = …`, and `val _ =` is accepted for any type. Sites that drop an `Either[Problems, Unit]` from a file
store:

- `automation/.../generation/TreeWriter.scala:44` (`val _ = root.delete(key)`);
- `automation/.../models/CodexHome.scala:96` (`val _ = files.deleteEmpty(child)`).

There are 800 `val _ =` in main overall. Most discard `AtomicReference.updateAndGet`, builders or row counts.

**Recommended rule (enforcement-only PR).**

- **E-DISCARD** (M-RULES, typed): a `val _ = e` or a discarded statement whose type conforms to
  `Either[Problems, ?]` (`domain.kernel.problem.Problems`) is refused: "the outcome of a write is discarded: return it,
  fold it, or record it".
- The sanctioned handling is explicit, never silent:
  - propagate it;
  - `fold` both sides;
  - or `.recorded(using LogInbox)`, a kernel extension that turns the problem into a `ProblemRaised` log event and
    returns `Unit`. It is a call that leaves a trace, not a suppression.
- **Out of scope:** `Int` row counts from `.update.written` (`PostgresGoalRepository.scala:151-242` and many others).
  Making `written` return a typed `Written` that must be compared is a larger change. If wanted, it is a separate
  issue.
- **Canaries.** `compile/E-DISCARD/util/val-underscore-either`, `…/statement-either`, `…/lambda`. Admitted:
  `admitted/DiscardRecorded` (the `.recorded` call) and `admitted/DiscardUpdateAndGet`.
- **Baseline effect.** None kept. The PR fixes every site the rule finds. A grep cannot type them; the two file-store
  deletes above are certain, and the rule's first run lists the rest. An estimate is low tens.

Then close #66.

**Size.** 1.5–2. **Order.** After #661 lands, so that `base-canaries` can see the new rule's canaries as additions
under the corrected script.

### T7.8 #54 SQL readability follow-ups

**On next.** Items 2, 3 and 4 are master code:

- `SqlNumber` is replaced by E-SQL's typed literals.
- `NonFatal` lets `InterruptedException` through by design.
- The `//> using scala 3.7.4` directives in `tools/refactor/*.scala` belong to scalameta scripts, which parse sources
  and do not need the build's Scala.

Item 1 still applies in a new shape. There is no shared AND/OR combinator. Six hand-written reducers exist:

- `PostgresSearchRepository.scala:259` (`all`, **no parentheses around its parts**) and `:263` (`any`, parenthesised);
- `PostgresEventRepository.scala:100,102,123` (parenthesised per pair);
- `PostgresEventSourceFilter.scala:34-35`;
- `PostgresArticleRepository.scala:402` (no parentheses).

`all` is safe today only because every OR part it receives is already wrapped by `any`.

**Design.**

- `util.database.Condition` with `allOf(parts: Vector[Frag])` and `anyOf(parts)`:
  - each part is wrapped in parentheses;
  - an empty `allOf` is `TRUE` and an empty `anyOf` is `FALSE`. The current `any` answers `TRUE` when empty. Every
    caller guards it with `Option.when(….nonEmpty)` (`PostgresSearchRepository.scala:298`, `:306`, `:363`), so this is
    not a bug today, but the identity is wrong for the next caller who forgets the guard.
- Replace the six reducers.
- Law suite: `allOf(Vector(a OR b, c))` binds as `(a OR b) AND c`; empty identities.
- The SQL snapshot suite must stay byte-identical except for the added parentheses.

**Size.** 0.5–1. **Owner question.** None. Close #54 with this PR, and note the superseded items in the closing comment.

### T7.9 #78 Deploy rehearsal follow-ups

Re-checked on next:

| item | next | verdict |
|---|---|---|
| plugin config resolved with the system environment | `PluginsConfig.scala:94`, `Layers.scala:212`, `ReferenceConf.scala:21` all use `ConfigResolveOptions.noSystem`; no bare `.resolve()` in main | done |
| settings editor and `server.host` as a list | `server.host = ["127.0.0.1"]` (`reference.conf:20`); the editor is M10 S7 | re-check in S7's settings round-trip test |
| `/api/agents/autopilot` 0.94 s | the autopilot is M9 S13 | carry into S13's 100 ms budget |
| `ClusterMotion` wall-clock `setTimeout` | no `setTimeout` in `W/` or `K/`; the canvas layers are M10 S4 | the motion-clock law goes into S4's plan |
| no event for a cancelled request | `ServerLog` records a `RequestResult.Failure` as 404 (`S/ServerLog.scala:125-127`), which is wrong for "client gone" | add `What.RequestAbandoned(operation, ms)` when netty reports the channel closed |
| `smoke.sh --url` | `scripts/bundle/smoke.sh` takes only a bundle directory | add a `--url` mode (no JVM; lane D) |
| AI providers off by default | `agents.enabled = false` (`reference.conf:1425`) | #116 decides the per-provider default |
| gitleaks for Pleiades ids | `.gitleaks.toml:41-46` allows key fields in oracle answers | done |

**Size.** 1–1.5 (the abandoned-request event and `smoke.sh --url`), with the rest folded into their slices. **Owner
question.** Only #116's default, which is #116's lane.

### T7.10 #71 Runner flakes and budget figures

Master's flake list does not carry over: `DataOracleSuite` and `LabelPlacementSuite` are master suites. What applies to
next:

- **`releaseToListMs` is declared but never measured** (`modules/web/test/budgets/figures.mjs:7`; no other reference
  under `modules/web/test`). A budget nothing measures cannot fail.
- **Fixed sleeps.** `waitForTimeout` is used in `budgets/paths.mjs:128,130,139,189` and `oracle/capture.mjs:53`. The
  ones at 128 and 130 pace input, the others wait.

**Design.**

- Measure `releaseToListMs` as the time from the pointer release to the first frame in which `#list` holds rows for the
  new filter (a `MutationObserver` on row count plus `requestAnimationFrame`), not `is-busy`. This is the owner's
  real-time rule. Or delete the figure.
- Pace input with `page.mouse.move(x, y, { steps })` and wait on a state, not on time.
- A build check (M-CHECK, the JS sibling of E-SLEEP): `waitForTimeout(` is refused under `modules/web/test/**` outside
  the capture tooling of the frozen oracle (`modules/web/test/oracle/`), which records master and is not a test.
- **Canary:** `builds/E-JSSLEEP` adds a test file with `waitForTimeout(300)`.
- **Baseline effect:** the four `paths.mjs` sites are rewritten in the same PR.

**Size.** 1–1.5. **Owner question.**

- **Q-71.** Measure `releaseToListMs` as rendered rows, or drop it? *Recommended: measure rendered rows.* Dragging the
  timeline is the main real-time interaction.

### T7.11 #661 Unused E-NULL map-facade exception; deleting an admitted canary

**On next.**

- `KernelRules.scala:43-47` admits `null` and `.nn` in package `com.histmersion.web.kernel.map` of `web-kernel`.
- The facade has no null literal and no `.nn` (checked by searching `K/map/`).
- `admitted/NullInMapFacade/web-kernel/Options.scala` proves the admission.
- `CanarySuite.scala:69-82` lists the admitted cases by name and asserts that the directory set equals the list
  (`:204`).
- Branch `revert-enull-map` (`b2198fae22`) removes the exception, deletes the admitted canary and adds
  `compile/E-NULL/web-kernel/map-package`.

**Why `base-canaries` refuses it.** `scripts/enforcement/integrity.sh:70-131` has two runs:

1. **The judge** overlays the base's `project/`, canary suite and admitted canaries, and keeps only the PR's compiler
   plugin. The base `CanarySuite` still lists `NullInMapFacade` and requires it to compile. Under the PR's stricter
   plugin it does not, so `judged ≠ 0`.
2. **The PR's build** copies every base canary over the PR's (`cp -R "$base_canaries/." "$head_canaries/"`, l. 103).
   `canary-coverage.py` then requires a passing test for `admitted/NullInMapFacade/web-kernel` (l. 129).

An admitted canary proves only that something **compiles**. It can never catch a loosening: a looser rule still
compiles it. Making an admitted canary fail is by definition a tightening. Yet as written, **no admitted canary can
ever be removed**, and so no admission can ever be withdrawn. That contradicts "rules no looser than needed".

**Recommended change (enforcement-only PR, owner-signed).**

- **`integrity.sh base-canaries`.**
  - Compute `withdrawn` = the `admitted/<case>` directories present at `base_sha` and absent at `head_sha`
    (`git diff --name-status --diff-filter=D base_sha head_sha -- "$canaries_path/admitted"`).
  - The judge: remove the withdrawn directories from the judge's admitted root and from `judged_canaries`, and run the
    base suite with `-Dhistmersion.canaries.withdrawn=<cases>`.
  - The PR's build: after the `cp -R`, remove the withdrawn directories from `head_canaries` again.
  - Print `tightening: admitted/<case> withdrawn by the pull request` for each.
- **`CanarySuite`.** `admittedCases` still has to equal the directory set (the guard against an admission vanishing by
  accident), minus the withdrawn set the property names. The judge only runs the base's suite, and a PR cannot change
  the base suite, so the property is read by the PR-side script, not trusted from the PR's code.
- **`canary-coverage.py`.** Takes an optional `--withdrawn` list and does not require those paths. It still fails if a
  withdrawn path is a `compile/`, `capture/`, `builds/` or `verify/` canary: only admissions can be withdrawn.
- **The integrity test** (`scripts/enforcement/tests/integrity-test.sh`) gains three cases:
  - a PR deleting an admitted canary and tightening its rule passes;
  - a PR deleting a `compile/` canary fails, as today;
  - a PR deleting an admitted canary **without** changing a rule passes as well. Deleting a passing admission is
    harmless; the owner sees it in review.
- **Baseline effect.** None; there are no baselines. Canary count: −1 admitted, +1 compile, once `revert-enull-map` is
  rebased on this change.

**Order.** This PR first, then `revert-enull-map` rebased. **Size.** 1–1.5.

**Owner question.**

- **Q-661.** Should the integrity check read the deletion of an admitted canary as a tightening, or keep the unused
  E-NULL exception? *Recommended: change the check.* An admitted canary cannot detect a loosening, so withdrawing one
  never weakens the guard, while today the guard makes every admission permanent.

### T7.12 #539 (rest) arch4s for the remaining invariants

**On next.** arch4s 0.1.0 runs in `architecture` over the JVM TASTy. One rule is on, M-ARCH-CONVERSION
(`enforcement.md` §5.10, l. 411-443). `rewrite/m0/arch4s.md` records four stopped rules with their exact findings and
one upstream gap.

**Recommendation, rule by rule.**

| rule | blocker (`m0/arch4s.md`) | recommended answer | canary | effect |
|---|---|---|---|---|
| **M-ARCH-CYCLES** | 17 package cycles: 8 between a package and its own `stored` child (`util.database`, `util.identity`, `util.jobs`, `util.log`, `catalogue.events`, `catalogue.periods`, `library.acquisition`, `personal`) and 9 others | **cycle unit = the feature package with its `stored` child** (a stored shape is the feature's own representation, `design/modules.md`); every other cycle stays refused | `canaries/cycles/` two features importing each other: refused; `feature`/`feature.stored`: admitted | the 9 other cycles are fixed in the same PR: `api.library ↔ citations`, `domain.library ↔ citations`, `domain.media ↔ assets`, `util.plugins ↔ guard`, `automation.subjects ↔ automation.stored`, `research.articles ↔ review`, `server ↔ views`, `cli ↔ cli.kernel`, `plugin.testkit ↔ recorded` (about 3–4 days) |
| **M-ARCH-TRANSACTION** | `TracedTransactor` (a decorator) and `AcquisitionItems` call the `Transactor` outside a service | a class that **implements `Transactor`** is machinery, not a caller (decorators forward), which the TASTy edge can see as `extends`; `AcquisitionItems` delegates to a named service method | `Runner` (refused), `Decorator extends Transactor` (admitted) | 1 site moved |
| **M-ARCH-REPOSITORY** | 5 cross-feature repository uses plus the server composition building repositories | allow a repository's **port** (`…Repository` trait in the feature's model part) in another feature only if it is passed in as a transaction-scoped port (the "shared transactions" decision, `project-shared-transactions`); the composition builds stores through each feature's `…Store.live` factory | `ForeignReader` (refused), `LocalReader` (admitted) | 5 sites + `histmersionServer.scala:785` behind factories (2–3 days) |
| contract-suite wiring | arch4s merges a type with its companion (upstream) | an upstream arch4s issue (owner's library); until then E-SERVICE (compile) keeps the twins existing | — | upstream |
| `@publicApi`/`@internal` | needs `arch4s-core` outside test scope | do not add the dependency to `plugin-api`. Instead, a rule that every public definition of `plugin-api` is in `plugin-api.txt`'s SPI surface (M-CHECK, exists) | — | none |
| permission matrix | `Catalogue.Declared` already requires `Requires[?]` | covered. Add T7.5's GET ⇒ read law to the same registry check | T7.5's | none |

**Size.** 6–9 (cycles 3–4, repository 2–3, transaction 1). **Order.** After the cut-over's fix-forward, one rule per
enforcement PR.

**Owner questions.**

- **Q-539a.** Is the cycle unit the feature package together with its `stored` child? *Recommended: yes.* The other
  nine cycles are real and get fixed.
- **Q-539b.** May a repository port cross features when passed in as a transaction-scoped port, with construction
  moved to feature store factories? *Recommended: yes.* It matches the shared-transactions design.
- **Q-539c.** Is a `Transactor` implementation (decorator) machinery rather than a caller? *Recommended: yes.*
- Which first? *Recommended: CYCLES, then TRANSACTION, then REPOSITORY*, in rising order of code moved.

### T7.13 #514 Versioned migrations that also upgrade old bundles

**On next.**

- A bundle's manifest stamps `format`, `formatVersion` (now `Version(2)`, `util/data/exchange/Bundle.scala:34`) and
  `schemaVersion`.
- `BundleEncoding.compatibility` (`BundleEncoding.scala:94-105`) refuses only a newer format or schema. An older
  bundle is accepted and its rows decoded with **today's** codecs, with no upgrade step anywhere.
- It works now because no carried shape has changed since V117. The first change that does will make an old bundle
  fail decoding (`Unreadable`) or decode wrongly.
- Migrations are SQL (V109–V117) under E-MIG.

**Options.**

1. Flyway Java migrations that also rewrite bundle records: couples the bundle reader to Flyway and JDBC.
2. **Typed bundle upgrade steps keyed by schema version.** One chain keyed by the schema version the bundle already
   stamps.
3. A bundle format version chain of its own: a second version to keep in step with the schema.

**Recommended: 2.**

- **The step.** `BundleUpgrade(from: Schema.Version, kind: CarriedKind, step: RawJson => Either[Problems, RawJson])`,
  pure, in each owner's `…Exchange`. It is registered beside its `CarriedKinds`.
- **The import.** Lines of a bundle stamped `vN` run through every step with `from ≥ vN`, in order, streamed per line,
  before the normal decode and checks. Bounded memory holds because a step sees one line.
- **The build check (M-CHECK, E-CARRIED).** Every migration `V<n>` that touches a carried table must have either a
  `BundleUpgrade` with `from = n` for each affected kind, or a declaration `carried-unchanged: <table>` in the
  migration's owner `…Exchange`. The tables come from the migration's `ALTER/CREATE/DROP` targets, matched against
  `CarriedKinds`' tables.
  - **Canary:** `builds/E-CARRIED` adds a migration altering `sources` with neither.
  - **Baseline effect:** none. V117 is the first, and new migrations start at V118 (#124's `goal_status_history`,
    roadmap §11.1).
- **Golden bundles.** The cut-over's own export (V117) is kept as a fixture under `modules/util/data/infra/src/test/
  resources/bundles/v117/`, synthetic and with no personal data. Every later version imports it in `BundleUpgradeSuite`.
  A new fixture is added only when a step is added.
- Interaction with V109's squash: the chain starts at V117. An older bundle (master's, V109–V116) is accepted as today,
  because M8 §70 proved master → next.

**Size.** 5–8, below the roadmap's 8–12, because nothing needs Flyway Java migrations. **Order.** Before the first
post-cut-over migration that changes a carried shape. V118 (`goal_status_history`) is a new table: if it is carried,
it needs only `carried-unchanged` for existing tables plus the new kind.

**Owner question.**

- **Q-514.** One version (the schema's) with typed upgrade steps, or a separate bundle-version chain? *Recommended:
  the schema version.* Bundles already stamp it, and a build check can tie each migration to its step.

## Decisions needed, in one list

| id | question | recommended | blocks |
|---|---|---|---|
| Q-661 | read a deleted admitted canary as a tightening | yes: change `base-canaries` | #661, then E-DISCARD's landing |
| Q-133 | `Writing` capability for writes; fix `enforcement.md` rows 318/327 | yes | #133, #139's closure |
| Q-66 | new rule E-DISCARD on `Either[Problems, ?]` with `.recorded` as the explicit path | yes | #66 |
| Q-71 | `releaseToListMs` measures rendered rows; JS fixed sleeps refused by a build check | yes, both | #71 |
| Q-539a/b/c | cycle unit with `stored`; ports may cross as transaction-scoped; `Transactor` implementations are machinery | yes, yes, yes | #539 |
| Q-514 | upgrades keyed by schema version, E-CARRIED check | yes | #514 |
| Q-74 | creator per session via header; body `createdBy`/`via` removed | yes (= MCP Q9) | #74 |
| Q-14 | `--patch` for the article patch's JSON input | `--patch` | #14 |
| Q-63 | SVG only as an image, not inline markup | yes | #63 |
| Q-102 | compact key list per list | yes | #102, #64 |
| Q-64 | delta sync via the key lists' `since` | yes | #64 |
| Q-106 | tour progress stored on the server | yes | #106 |
| — | close #140 (done on next), #54 after its 1-day PR, #78 after its 1-day PR | close | — |

Enforcement-only PRs, each the owner's to sign, **none loosening**: #661 (integrity script), #133 (`Writing`), #66
(E-DISCARD), #71 (E-JSSLEEP), #539 (three arch4s rules), #514 (E-CARRIED).

## Implementation order

Lane kinds as in the roadmap: sbt lanes (S) and the no-JVM lane (D).

1. **Close #140** (D, bookkeeping) and **#14's rename** (S, 0.5).
2. **#661 integrity change** (S, 1–1.5), then `revert-enull-map` rebased. This comes first among the enforcement PRs
   because every later rule PR runs through `base-canaries`.
3. **#73 typed `Undeclared`/`Misplaced` with pointers** (S, 2). Forms in M10 S6 and S7 use it from the start.
4. **#133 `Writing` capability plus the GET ⇒ read registry law** (S, 2–4). The stragglers it finds feed into:
5. **#139 export as a job and the since-export profile** (S, 2–3). Close #133 and #139 together.
6. **#66 E-DISCARD** (S, 1.5–2), then close #66.
7. **#54 `Condition.allOf/anyOf`** (S, 0.5–1) and **#78's abandoned-request event** (S, 0.5). Close both.
   `smoke.sh --url` goes to D (0.5).
8. **#63 image proxy, sanitizer rewrite, SVG as image** (S, 3–4).
9. **#65 items 2, 3, 4, 6** (S, 2–3), after plugin ids §3.2.
10. **#71 releaseToList plus E-JSSLEEP** (S with Playwright, 1–1.5) and **#96's desk test** (1), in one browser lane.
11. **#168** (S, 0.5) with M10 S7.
12. **#514 upgrade steps plus E-CARRIED plus the V117 golden bundle** (S, 5–8), before any migration that changes a
    carried shape.
13. **#74 header-only creator plus the views** (S, 3), after MCP T2 and M10 S9.
14. **#539 CYCLES → TRANSACTION → REPOSITORY** (S, 6–9), one enforcement PR each.
15. **#102 key lists and `Window`** (S, 6–8), after M10 S5/S6 and the review's H1/H6.
16. **#64 offline** (S, 12–18), after #63 and #102.
17. **#106 tours** (S, 6–8), last, after M10 and T2's floor and board.

Totals: T7 is about 27–40 lane-days (the roadmap said 30–45). T6 is about 30–42 if M10 builds the screens (45–70 in the
roadmap; the difference is #63's smaller scope and #64 reusing #102).
