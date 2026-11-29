# Issues drafted by the comment audit

One issue per underlying shortcut that an "excuse" comment justified. The comment is deleted from the code; the issue
keeps what it said and what a proper fix looks like. The coordinator files them (the repository is public).

## 1. Legacy installer flags kept for old command lines

- **Where:** `scripts/bundle/install-linux.sh:39`, `scripts/bundle/install-macos.sh:50` (`--local-build`);
  `scripts/bundle/codesign-identity-macos.sh:20-25` and `scripts/bundle/signing.sh:126` (`--no-trust`).
- **Excuse text:** "the default; kept so older command lines still work"; "--no-trust, the default, is still accepted".
- **Proper fix:** nothing is published, so there are no old command lines to keep working (no compatibility
  engineering). Drop `--local-build` from both installers and `--no-trust` from `codesign-identity-macos.sh` and
  `histmersion-signing setup-macos` (an unknown flag is then a usage error), update `docs/user-guide` where they appear,
  and extend `scripts/bundle/tests/kit-scripts-test.sh` to assert the refusal.

## 2. Legacy `oa-index` plugin switch still maps onto its successors

- **Where:** `scripts/bundle/smoke.sh:114-115` (the check), the mapping in `util/plugins/LegacyPlugins` (server).
- **Excuse text:** "one plugin per open-access index (D4): the former oa-index's switch still turns all four off — a
  successor's own setting wins — with a deprecation warning".
- **Proper fix:** remove the legacy `oa-index` mapping and its deprecation warning; a config that still names
  `oa-index` is reported as an unknown plugin like any other. Remove the smoke check and add a config test for the
  unknown-plugin report. Only the user's own live config needs a one-off edit, which the release notes can state.

## 3. Runless manager items counted under the review pipeline by habit

- **Where:** `modules/values/src/main/scala/com/histmersion/domain/automation/Pipeline.scala:113-115`
  (`Pipeline.Fallback`) and its callers in the managers' counting.
- **Excuse text:** "The pipeline a manager's item that starts no agent run of its own is counted under (the review's,
  as the managers have always counted them)."
- **Proper fix:** an item that starts no agent run has no pipeline; model that (an `Option[Pipeline]`, or a manager
  item kind of its own) and count such items under their manager rather than under `ReviewArticle`. The managers' pages
  and their tests then show them separately instead of inflating the review's numbers.

Issues 1-3 were filed as #9, #10 and #11.

## 4. plugin-api binary-compatibility shims

- **Where:** `modules/plugin-api/src/main/scala/com/histmersion/plugin/AiCapabilities.scala:23,32`,
  `AiTurn.scala:63,87`, `AiUsage.scala:16,26` (secondary constructors and `Apply…` aliases), and the defaults of
  `Plugin.Context`'s later registries (`sourceFetchers`, `quota`, `licences`, `gazetteerSources`, `sourceCollections`)
  in `Plugin.scala`.
- **Excuse text:** "The constructor of a provider compiled before the loop's notes and verbatim failures existed";
  "The request as a host or a test compiled before the rendered schema and its description were passed wrote it";
  "The constructor of a provider compiled before reasoning tokens were counted"; "a default that refuses every
  addition, so a context written for an earlier extension point — a test's — still compiles".
- **Proper fix:** nothing is published and Histmersion is the only plugin provider (G55), so there are no old plugin
  builds to keep linking. Remove the secondary constructors and aliases; make the later registries and members abstract
  (or give them defaults only where "the host lends none" is a real host configuration, said in the contract), and
  update the first-party plugins, plugin-host, the testkit, the fixtures and the testkit API snapshot in the same change.

## G22 pass 3 (2026-11-29)

Lines are at 10f24f834, before the pass removed the comments. Already filed, so their comments went with a pointer
only: `util/plugins/LegacyPlugins` (#10) and `util/problem/Legacy`, `Problem.Unclassified` and its G60 temporary
(#55).

## 5. The command-line AI runtimes read host settings until they are plugins

- **Where:** `modules/plugin-host/src/main/scala/com/histmersion/pluginhost/FirstPartySettings.scala:37-40`; the
  runtimes in `server/agents/BuiltinAi` wrapped by `server/util/plugins/HostProvided`.
- **Excuse text:** "The command-line AI runtimes read their settings at each use, from the host (until they move into
  plugins of their own): no path, and a host key never rebuilds them."
- **Proper fix:** move `ai-claude-code`, `ai-codex` and `ai-opencode` into first-party plugins on the AI SPI
  (`docs/research-domain-model.md` §9.2, SPI-9 in §19), give them their settings paths in `FirstPartySettings`, so a
  settings change rebuilds them like every other plugin, and delete `HostProvided`.

## 6. The Calibre gaps listing still accepts a server without `storedOriginal`

- **Where:** `modules/api/src/main/scala/com/histmersion/api/library/AcquireMarkdown.scala:281` (`calibreGaps`).
- **Excuse text:** "An older server's listing has no `storedOriginal`: the column only when the server sent it."
- **Proper fix:** nothing is published, so the CLI and the server ship together. Make `storedOriginal` required on the
  wire, always render its column, and update the Markdown and contract tests in the same change.

## 7. Stored bodies still hold host-path figure links, normalised on every render

- **Where:** `modules/api/src/main/scala/com/histmersion/api/library/SourcesMarkdown.scala:77-78`.
- **Excuse text:** "Normalised here as well as at import: older bodies still carry [absolute host-path figure links:
  a home directory, then `…/figures/x.png`], which a browser resolves against the server root and draws 0×0."
- **Proper fix:** a one-off data migration that runs `AssetLinks.normalizeBody` over every stored `ocr_markdown`, then
  normalise at import only and drop the render-time pass; a test that a stored body holds no host path.

## 8. The time histogram's defaults keep its JSON byte-identical for older clients

- **Where:** `modules/api/src/main/scala/com/histmersion/api/library/TimeHistogram.scala:16` (`by`, `unit`, `total`,
  `depth`, `asOf`, `tree` defaults).
- **Excuse text:** "Defaults keep the `by=time` JSON byte-identical for older clients."
- **Proper fix:** no compatibility engineering before publishing: make the fields required where every server answer
  sets them, update the wire snapshots in one reviewed commit, and let the web page and CLI read them as sent.

## 9. Old web addresses are still rewritten by `Route.legacy`

- **Where:** `modules/web/src/main/scala/com/histmersion/web/Router.scala:38` (`settle`), `Route.legacy`.
- **Excuse text:** "Read the address: an old one ([[Route.legacy]]) is replaced by its new page in place (no history
  step)."
- **Proper fix:** decide which old addresses still matter (bookmarks of the owner's own install); drop
  `Route.legacy` and its `LegacyPath`, so an unknown address lands on the default page, or keep only the ones a server
  page links, as ordinary routes.

## 10. The motion preference keeps a listener shim for Safari before 14

- **Where:** `modules/web/src/main/scala/com/histmersion/web/map/MotionPref.scala:46`.
- **Excuse text:** "Safari before 14 knows only the older addListener".
- **Proper fix:** Safari 14 is from 2020 and below every supported browser; call `addEventListener("change", …)` only
  and drop the `addListener` branch and its `js.typeOf` test.

## 11. Settings › People and access serves one person "for now"

- **Where:** `modules/web/src/main/scala/com/histmersion/web/settings/PeopleSection.scala:7`.
- **Excuse text:** "Settings › People and access: one person for now."
- **Proper fix:** track the multi-user work (`docs/research-multi-user.md`) as an issue that names this section; until
  then the section states in its own text what it manages, so no comment is needed.

## 12. `JobPool` holds its scope thread in a `var`

- **Where:** `modules/server/src/main/scala/com/histmersion/util/jobs/JobPool.scala:35-37`.
- **Excuse text:** "A `var` because the pool is started by the composition root AFTER construction (no side effects in
  initialisers) and stopped by tests."
- **Proper fix:** split construction from running: `start` returns a running-pool value that owns the scope thread and
  has `stop`, so neither the composition root nor the tests need a mutable field.

## 13. A `catch` in `BackgroundJob` only parses with its comment

- **Where:** `modules/server/src/main/scala/com/histmersion/util/jobs/BackgroundJob.scala:141` (comment kept).
- **Excuse text:** "the database failed before the body ran, or while its end was recorded: logged, the slot freed
  below". Without the comment scalafmt folds `catch case NonFatal(e) => val _ = …` onto one line that does not parse.
- **Proper fix:** restructure the handler (a named method returning `Unit`, or a block body), delete the comment, and
  check that `scalafmtAll` leaves it compiling.

## 14. The netty override waits for tapir

- **Where:** `project/Dependencies.scala:9-11` (`V.netty`), `build.sbt` (`dependencyOverrides` of `netty-all`).
- **Excuse text:** "tapir-netty-server-sync brings netty-all 4.2.19; overridden build-wide to the newest 4.2 patch for
  its security fixes (4.2.20: two out-of-bounds reads in netty-buffer, among others). Drop when tapir brings it."
- **Proper fix:** when a tapir release depends on netty 4.2.21 or later, bump tapir, remove `V.netty` and the override,
  and update ADR 0034.

## 15. The MCP `ingest` path is unconfined when `corpus.dir` is unset

- **Where:** `modules/server/src/main/scala/com/histmersion/server/ServerToolFiles.scala:14-16`.
- **Excuse text:** "confined to `corpus.dir` when that is set; when it is not, the old behaviour stands and the
  operator is told why."
- **Proper fix:** a model-chosen path is never unconfined: refuse the `path` argument (a problem that names the
  setting) when `corpus.dir` is unset, or default `corpus.dir` to the data directory; drop the warning, and update
  ADR 0037.
