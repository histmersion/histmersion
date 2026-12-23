# Research: acquisition, ingest, converter, collections (T4) and places, periods, events, media data (T5)

Input: `rewrite/post-cutover-roadmap.md` §4, §5, §10–§12 (branch `plan-post-cutover-roadmap`) and
`rewrite/design/plugin-ids-at-rest.md` (branch `plan-plugin-ids`). Code references are to `next` at `3f4312d4db`. Live
figures were read on 2026-12-23 through the read-only `query` tool (SELECT only, statement timeout). Queries over the
1.8 M-row place tables time out under that tool, so the place sizes below come from the grouped counts that did run, and
the rest is measured on a restored `*_test` copy as a step of the work.

Each section: problem, what `next` does, live size, options, recommended design, size, order, owner questions. The
implementation order is at the end (§21), the decisions in one list at §22.

Conventions used in the designs below:

- "Operation" means one descriptor in the feature's `…Operations` (REST route, MCP tool and CLI command from the one
  descriptor, `b018676a21`); every new one gets its contract snapshot updated and its reference page.
- "Both twins" means the feature's Postgres service and its `InMemory` twin, run by the feature's contract suite.
- Migration slots: V117 is unused on `next`, V118 is #124's goal history (decision 1 of the roadmap). This document asks
  for **one** slot (V119, plugin ids §3.2) and argues that #164 needs none (§2).

---

## 1. Plugin ids at rest — §3.2 recording

**Problem.** Only the contribution id (`unpaywall`, `gvp`) is stored. For a third-party plugin that is later removed,
"fetched by plugin X" is lost, except inside failure details (`why.data.plugin`). The design (`plugin-ids-at-rest.md`)
splits the work: §3.1 and §3.3–§3.5 (pages, total reads, settings notes) before the cut-over, §3.2 (recording) after.

**What next does.** `AttemptRow.Answer(fetcher, said, why)` (`modules/library/infra/.../stored/AttemptRow.scala:77`),
`Attempt.Answer` (`modules/library/model/.../acquisition/Attempt.scala:101`), `Fetching.Answer(fetcher, said)`
(`Fetching.scala:82`). The finder of a copy is only `acquire_attempts.source`. `ChainFetching`
(`modules/library/infra/.../acquisition/ChainFetching.scala:15-38`) already holds the live `PluginSet`, so the plugin of
each registered fetcher is at hand when the answer is made.

**Live size.** `acquire_attempts.answers[].fetcher` holds the eight first-party fetchers plus `doab`/`oapen` (from the
owner's own `oabooks` plugin, 1 415 answers each, per the design's §2.1). The design's verdict stands: every stored id
reads into an open newtype; nothing is unreadable today.

**Recommended design** (the design's §3.2, made concrete):

1. `Fetching.Answer` and `Attempt.Answer` gain `plugin: Option[Attempt.Plugin]` (open `Newtype[String, Pure]`; `None`
   on rows written before). `AttemptRow.Answer` writes `"plugin"` into the JSON element; old elements decode with
   `None`. No migration for the JSON.
2. `Fetching.Outcome.Found` carries the finder's plugin; `Attempt.Outcome.Fetched(source)` becomes
   `Fetched(source, plugin: Option[Attempt.Plugin])`.
3. **V119** `ALTER TABLE acquire_attempts ADD COLUMN source_plugin text, ADD CONSTRAINT acquire_attempts_source_plugin
   CHECK (source_plugin IS NULL OR source IS NOT NULL)`. No backfill.
4. `jobs.result` of `events-import` and `media-import` gains `plugin` beside `provider` (JSON, no migration):
   `EventReports` and the media import report.
5. Rendering: `AcquisitionMarkdown` / `AcquireWording` show `unpaywall (oa-unpaywall)` from the stored plugin when
   present, else from §3.1's `ContributionDirectory` (`Known`/`NotInstalled`).

**Laws/tests.** `AttemptServiceContract` (both twins): an attempt written with `plugin = Some(p)` reads back equal; a row
without the key reads `None`; `source_plugin` without `source` is refused by the store and by the `InMemory` twin
(the twin checks the same invariant in `record`). Migration rehearsal on a restored copy: row count and a checksum of
`answers` unchanged.

**Size** 2–3 days. **Order:** after V118 lands; before #176 (whose per-fetcher before/after report uses the column).

**Owner question.** *Confirm the split: pages and total reads before the cut-over, V119 recording after.*
Recommended: yes, as the design says.

---

## 2. #164 — stored bodies hold host-path figure links

**Problem as filed.** A one-off migration should run the figure-link normaliser over stored `ocr_markdown`, and
normalisation should happen at import only.

**What next does.**

- The render still normalises every time: `SourcePage.prose` runs `fromFigures` → `numbered` → `toWeb`
  (`modules/library/surface/.../page/SourcePage.scala:328-370`); `Body.Text.normalized` holds a second copy of the same
  regex (`modules/library/model/.../sources/Body.scala:172-210`), used only when a **note** is read
  (`notes/SourceNote.scala:107`). `FigureText.absolute` (`modules/media/wire/.../assets/FigureText.scala`) is a third
  image-link regex.
- The write path does not normalise: `SourceService.converted` stores `scan.written`, which only removes NUL
  (`SourceService.scala:249-269`, `Body.scala:165`).
- The check `Check.Rule.LegacyFigureLinks` counts only `…figures/…` targets
  (`modules/library/infra/.../checks/PostgresCheckRepository.scala:40-45`).
- The converter rewrites only images it collected; any other link passes through unchanged (`converter/app.py:293-299`,
  `return m.group(0)`).

**Live size — the problem is not the one filed.**

| measure | count |
|---|---:|
| sources with a body | 1 410 (339 MiB) |
| bodies with a `figures/` link (what the normaliser fixes) | **0** |
| bodies with an image link to an absolute host path | **24** (636 links) |
| …of which point at `<home>/Documents/research/md/<key>/paper_artifacts/image_<n>_<sha>.png` (docling artifacts of the retired research tree) | 24 |
| …whose link points at **another** source's directory | 2 |
| bodies with `assets/` links (correct) | 1 200 |
| bodies with picture-text markers (render-time collapse) | 342 |
| of the 24: with a stored original (`sha256`) | 0 (all 24 are in Calibre) |
| of the 24: with an asset whose SHA-256 matches the link's hash | 0 (checked on the largest, 166 links, 117 assets) |
| attestations anchored in the 24 bodies | 4 (in 3 sources) |

So the stored `figures/` links were already cleaned on the way to `next`; what is left are 636 **dead** links into a
directory that is off limits and no longer used. Their files cannot be matched to stored assets (different names,
different hashes: docling hashed something other than the PNG bytes). `reocr_source` cannot regenerate them either: it
refuses without a stored original (`Ingest.scala:156-163`, `NoOriginal`), and none of the 24 has one.

**Options.**

- A. Flyway SQL migration with `regexp_replace`. Rejected: body offsets anchor attestations (`char_start`/`char_end`),
  and chunks are derived from the body; SQL cannot re-anchor or re-chunk. It would also duplicate the Scala rule in SQL.
- B. A one-off Scala job in a migration slot. Not needed: there is no schema change.
- C. **A check with a safe fix** in the library's existing checks (`LibraryChecks`, `Check.Rule`), run once by the
  owner after a backup, plus normalisation at write. Re-anchors and re-chunks through `SourceService` in one
  transaction, idempotent, re-runnable, visible in `lint`.
- D. Re-OCR the 24 from Calibre's originals: restores real figures, but needs an "import original from Calibre" step
  for each, and changes the whole text (and so the 4 anchored attestations). A per-source choice, offered by C's
  output, not the default.

**Recommended design (C).**

1. One image-link model: `Body.Text` gets `links: Vector[Body.Link]` with `Body.Link.Target` an enum
   `Asset(name) | Remote(url) | Figures(name) | HostPath(path) | Other(text)`. The three regexes (`Body.scala`,
   `SourcePage.scala`, `FigureText.scala`) become one parser in `Body`, and `FigureText` keeps only the absolute-URL
   rewrite over `Asset` targets.
2. `Body.Text.stored(assets: Set[Asset.Name]): Body.Text` — the write-time normal form: `Figures(n)` → `assets/<safe
   n>`; `HostPath(p)` → `assets/<safe basename>` when that name is among the source's assets, else the link becomes its
   alt text in italics with the label `Figure n` when the alt is empty (the picture is gone; the caption stays). Picture
   text and boilerplate headings stay render concerns (`cleaned`), because quotes are anchored in them.
3. Every write path stores `stored(...)`: `SourceService.converted`, `imported`, `carried`, and the note import.
   `SourcePage.prose` drops `fromFigures`; render keeps `numbered` and `toWeb`.
4. `Check.Rule.LegacyFigureLinks` becomes `HostImageLinks` and counts `Figures | HostPath` targets (SQL: image targets
   that do not start with `assets/`, `http`, `https`, `data:`). Its safe fix `SourceService.restored(citekey)` rewrites
   the body with `stored`, re-chunks, and re-anchors each attestation with the existing `Body.Text.reanchored`; an
   attestation that does not re-anchor is left as is and reported (expected none: alt text replaces links, it does not
   move quoted text).
5. Operation: no new one. `lint` lists the rule, `lint --fix host-image-links` applies it (the existing check/fix
   operations). Dry run first; the owner runs it once after `backup`.

**Laws/tests.** Property: `stored` is idempotent; its output has no `Figures` or `HostPath` link; it never changes text
outside image links. Contract (both twins): `converted` with a host-path body stores none; the fix leaves the 4
attestations of a fixture anchored. A check law: after the fix, `HostImageLinks` reports nothing on the fixture
corpus. Converter (pytest): every image link in a conversion is `assets/…` or absolute `http(s)`.

**Size** 2 days (as planned), with no migration slot. **Order:** any time after the cut-over; independent.

**Owner questions.**

- *#164 asked for a data migration in a version slot. The live problem is 636 dead links in 24 sources, not `figures/`
  links. Approve a check-and-fix run once after a backup, instead of a Flyway migration?* Recommended: yes; it
  re-anchors attestations, which SQL cannot.
- *For the 24 sources, keep the captions as text (recommended), or re-OCR from Calibre per source (loses nothing of
  the figures but rewrites the text and its 4 anchored quotes)?*

---

## 3. #163 — Calibre gaps listing accepts a server without `storedOriginal`

**What next does.** `Collection.Gap.storedOriginal: Flag` is already required, but `Collection.Export` (the "pending"
listing row **and** the one-source `meta` answer) keeps `storedOriginal: Option[Flag]`
(`modules/library/wire/.../collections/Collection.scala:125-138`). `meta` sends `None`
(`CollectionsControllers.scala:246-252`), and the CLI turns a missing value into `false`
(`modules/cli/.../CollectionCommands.scala:475`). The Markdown shows the `original` column only for counted rows
(`CollectionMarkdown.scala:66-70`).

**Recommended design.** Split the one record into the two answers it serves:
`Collection.Pending(… , storedOriginal: Flag)` for the listing, and `Collection.Meta(…)` without the field for `meta`
(the field means nothing for one source's metadata). Remove the CLI fallback. The Markdown always renders the column.
Snapshot rewrite (`HISTMERSION_UPDATE_CONTRACT=1`), reference page update.

**Tests.** Wire round trip of both records; a Markdown test that the column is present with zero, one and many rows;
the CLI suite with a pending row of each value.

**Size** 0.5 day. **Order:** first week, with #655's rest. No question.

---

## 4. #176 — open-access acquire items are not fetched

**What next does.**

- All OpenAlex and Unpaywall locations are tried, not only the best (`upstreams/openalex/.../OpenAlex.scala:20,43-50`,
  `upstreams/unpaywall/.../Unpaywall.scala:40-41`); image targets are skipped (`plugins/fetchers/.../Downloads.scala:47-50`).
  Items 2 of the issue: done.
- CORE uses the v3 API with the key (`upstreams/core/.../CoreApi.scala:16-29`). Item 1, for CORE: done.
- A bot wall turns the item into `ManualDownload(url)` (`acquisition/Verdict.scala:53-56`), and the browser hand-off
  exists (`BrowserAcquiring.scala`). Item 5: mostly done.
- **Every 401/402/403 is a "bot challenge".** `GrantedHttp.failure` maps all three to `Plugin.Failure.Refused`
  (`modules/util/plugins/infra/.../guard/GrantedHttp.scala:145-147`), and `Downloads.failed` / `HostDownload` map every
  `Refused` to `Refusal.BotChallenge` (`Downloads.scala:28`, `HostDownload.scala:125`).

**Live size** (latest non-legacy attempt per open item; 450 open acquire items, 174 labelled open access, 430 with an
attempt).

| latest attempt of an open item | items |
|---|---:|
| at least one "bot-challenge" answer | 185 |
| …from CORE only | 37 |
| …of which CORE's own API answered **403 "no PDF"** (not a bot wall: CORE has no file for that output) | 33 |
| unanswered (timeout) | 33 |
| rate-limited | 16 |
| none of these (no fetcher knows a copy) | 213 |

Open-access-labelled items with an attempt (169): 114 hit a real host wall, 11 only CORE's "no PDF", 7 only timeouts,
3 only rate limits, 34 no known copy. The walls, by host (items): onlinelibrary.wiley.com 16, hdl.handle.net 16, doi.org
14, sciencedirect.com 12, doaj.org 12, stockholmuniversitypress.se 11, brill.com 10, researchprofiles.ku.dk 8, a tail of
university repositories (worktribe ×3 hosts, Pure, DSpace) at 2–5 each. CORE's API answered 403 with "no PDF" 78 times
and `core.ac.uk/download/*.pdf` answered 403 36 times.

**Options**, each legitimate (no challenge solving, no browser impersonation, no rotation):

1. Classify refusals truthfully. Today the hand-off list mixes "CORE has no file" with real walls.
2. Ask the API, not the page: CORE v3 (done), Wiley's TDM API (free token for subscribers and OA content), Elsevier's
   ScienceDirect article API for OA articles (free key), DOAJ's API (keyless) for the article's full-text link instead
   of its landing page, handle resolution through the Handle API (`hdl.handle.net/api/handles/<h>`, keyless) to reach
   the repository record and its bitstream.
3. Retry timeouts with backoff and a recorded due time.
4. More indexes for unlisted copies: Semantic Scholar `openAccessPdf` (keyless, key optional), Europe PMC (already an
   upstream for `pmc`), BASE (needs IP registration: excluded under the keyless-first rule unless the owner registers).
5. The browser hand-off for what remains (exists).

**Recommended design.**

1. **Refusal taxonomy** (`plugin-api` SPI): `Plugin.Failure.Refused(reason)` gains a kind:
   `Refused(kind: Refused.Kind, reason)` with `Challenge` (HTTP 403/503 with `cf-mitigated: challenge`, a
   `server: cloudflare` 403 with a challenge body marker, Akamai/Imperva block pages), `Entitlement` (401, 402),
   `Forbidden` (any other 403). `GrantedHttp.failure` classifies from status, headers and a bounded body prefix (pure
   function `Refusal.of(status, headers, prefix)`). `Downloads.failed`: `Challenge` → `BotChallenge`, `Entitlement` →
   `NoEntitlement`, `Forbidden` → `Miss(NotHeld)` unless the URL was the item's only OA location, then `BotChallenge`
   (a person may still reach it). `CoreApi.output`: a 403 whose body is "no PDF" → `NotFound`.
2. **Retry policy**: `Attempt.Said.Unanswered` and `RateLimited` items get `next_try` from the existing `Verdict`
   give-up settings, with exponential backoff (1 h, 6 h, 24 h, 3 d) and the upstream's `retry-after` when larger. It is
   computed from the attempts (no column): `Verdict.due(attempts, settings)`, a pure function, shown in `acquire_why`.
3. **New keyless fetchers**, as first-party plugins in `plugins/fetchers` (each one SPI contribution, reserved id per
   the plugin-ids design §3.1):
   - `doaj` — DOAJ article API by DOI → `bibjson.link[type=fulltext]`, then the normal download.
   - `handle` — resolve `hdl.handle.net/<h>` through the Handle API to its URL; for DSpace/Pure repositories read the
     record's `citation_pdf_url` (the `landing` upstream already does this, `RepositoryLanding.scala:44`), so `handle`
     is a resolver step in front of `landing`, not a new downloader.
   - `semantic-scholar` — `graph/v1/paper/DOI:<doi>?fields=openAccessPdf` (keyless; the existing optional key raises
     the limit, `reference.conf:1010-1015`).
   - Optional, behind free keys the owner may set: `wiley-tdm` (token header `Wiley-TDM-Client-Token`) and `elsevier`
     (`X-ELS-APIKey`, OA articles only). Off without a key, like Europeana.
4. **Report** (the issue asks for it): a read-only operation `acquire report --by fetcher --since <date>`
   (`AcquisitionOperations`, REST+MCP+CLI) that groups the latest attempts by fetcher, plugin (§1) and said-word.
   Before/after numbers come from running it before and after a `recheck` pass.

**Laws/tests.** `Refusal.of` is total and pure: a table test over recorded answers (Cloudflare challenge, plain 403,
401, 402, CORE "no PDF"). `Verdict.due` is monotone in the number of failures and never earlier than `retry-after`.
Each new fetcher has the plugin-testkit's recorded-traffic oracle (record once, replay in CI). The contract suite of
`AttemptService` checks the report's grouping on both twins.

**Size** 6–10 days (taxonomy 1.5, retry 1, three keyless fetchers 3–4, two keyed 1.5, report 1). **Order:** after §1
(the report groups by plugin), after #97 is designed (both touch the end of an acquisition).

**Owner questions.**

- *Which walls are worth an API fetcher?* Recommended: DOAJ, Handle resolution and Semantic Scholar now (keyless);
  Wiley TDM and Elsevier only if you will register the free keys; everything else stays on the browser hand-off list.
- *Should a 403 with no challenge marker on the item's only OA location go to the hand-off list (a person may get
  through) or count as "not held"?* Recommended: hand-off list, labelled "refused", not "bot challenge".

---

## 5. #98 — edited books, corporate authors and non-Latin names

**What next does.** The citekey is built in `Work.Proposal.citekey` (`modules/library/model/.../acquisition/Work.scala:228-250`):
the first non-empty author's surname (text before a comma, else the last word), folded by NFD plus a small table of
Latin letters (`multi`, l. 200-220), then `[^a-z]` removed; empty → `"anon"` (l. 244). Crossref is read for `author`
only, never `editor` (`HttpScholarly.scala:367-375`); OpenAlex authorships by `display_name` (l. 316). A Cyrillic or
Han surname folds to the empty string, hence `anon`.

**Live size.**

| measure | sources |
|---|---:|
| citekeys starting `anon` | 15 |
| …Cyrillic authors (Bulgarian, Russian, Kazakh) | 13 |
| …Han characters | 1 |
| …an author written as `Name .` (surname folds to nothing) | 1 |
| `editedby…` citekeys | 0 (the one prefixed author string, "Edited by …", produced a usable key by luck) |
| no authors at all | 1 |
| sources with at least one Cyrillic author | 36 |
| sources with an author outside Latin scripts | 122 |
| `anon` sources in Calibre | 10 of 15 |

Russian names in the corpus come in both orders: "Given Family" (OpenAlex display names) and "Family Given
Patronymic" (eLibrary-style records). The last-word rule picks the patronymic in the second form.

**Options for transliteration.**

- ICU4J `Transliterator("Any-Latin; Latin-ASCII")`: every script, one call. About 13 MB, Unicode licence (compatible),
  needs native-image resource metadata for its data files, and its romanisation is not one scholarly standard.
- A hand table per script, in `Work.Proposal`: Cyrillic (BGN/PCGN-style ASCII: zh, kh, ts, ch, sh, shch, yu, ya; plus
  Ukrainian і ї є ґ, Kazakh ә ғ қ ң ө ұ ү һ і, Bulgarian ъ → a), Greek (ELOT 743 simplified ASCII). Small,
  deterministic, reviewable. Han, Arabic, Hebrew and others have no table.
- Prefer the upstream's own Latin form: OpenAlex often carries a Latin display name or a Latin alternative; Crossref
  rarely.

**Recommended design.**

1. **Authors** (`HttpScholarly` and the `Work` model): Crossref `editor[]` read beside `author[]`; `Work.Author` gains
   a role (`Author | Editor`). Fallback chain when no person author: editors (rendered "Name (ed.)"/"(eds.)"), then
   OpenAlex authorships, then the corporate author (`Work.Corporate`: Crossref `institution`/`publisher`, OpenAlex
   `host_organization`). A prefixed string (`Edited by:`, `Eds.:`, `Herausgegeben von`) is split into editors by a
   pure parser.
2. **Surname choice** (`Work.Proposal.surname`): comma form → text before the comma; three tokens with a patronymic
   ending (`-ович/-евич/-ич/-овна/-евна/-ична`, Kazakh `-ұлы/-қызы`) → the first token; otherwise the last token.
3. **Romanisation** (`Work.Proposal.romanised`): the Latin form an upstream gave for that author, if any; else the
   per-script table (Cyrillic, Greek); else none.
4. **Never `anon`**: when no surname survives, the corporate author's first significant word; else the venue's; else
   the title's first keyword without a surname (`nd`/year rules unchanged). `Citekey` gains no new shape.
5. **Lint rule** `Check.Rule.PlaceholderCitekey` (citekey starts `anon` or `editedby`, or a surname that does not
   romanise from any author), with a fix that proposes `rename_source` (aliases kept by the existing rename, Calibre
   updated by the existing `library calibre push` of metadata). The fix is **proposed**, not safe: the owner applies it
   per source.

**Laws/tests.** Fixtures per case (Crossref edited volume, OAPEN prefixed string, Bulgarian "Given Family", Russian
"Family Given Patronymic", Kazakh, Han with and without an upstream Latin form, `Name .`). Properties: the proposal is
`[a-z0-9_]+` for any input; never starts `anon`; transliteration is a function of the letter (no context), so equal
names give equal keys; the Latin path is unchanged for names already in Latin (regression over the 1 427 current keys:
recomputing gives the same key, except the 15).

**Size** 3–4 days. **Order:** weeks 7–12 (lane A), after §1.

**Owner questions.**

- *Transliteration scheme for citekeys.* Recommended: BGN/PCGN-style ASCII for Cyrillic and ELOT 743 for Greek, from a
  hand table; the upstream's Latin form first; no ICU. Han/Arabic without an upstream Latin form fall back to the
  corporate author or title word.
- *Rename the 15 existing `anon` keys (aliases kept, Calibre metadata pushed)?* Recommended: yes, through the lint
  rule's proposed fix, one source at a time.

---

## 6. #97 — fetched originals reach Calibre automatically

**What next does.** Calibre writes exist: `Collections.push`/`sync` (`modules/library/model/.../collections/Collections.scala:38,49`),
the plugin's `add`/`replace`/`update` over `calibredb` (`modules/plugins/calibre/.../Calibre.scala:213-290`); a busy
library is `Refused("Calibre is busy or refused the command")` (l. 54). Nothing calls a push after an ingest; the gap
reminder (`collection gaps`) is the only signal.

**Live size.** 163 sources not in Calibre; 131 of them have a stored original, 128 of those added since 2026-11-01; 5
of the 131 have no usable author (they would be refused or produce junk Calibre entries until §5 lands).

**Options.** (a) push inline at the end of the ingest job: couples OCR to Calibre's lock; (b) a follow-up job queued by
the ingest; (c) a periodic sync pass with a limit. (b)+(c) together cover both the normal path and retries.

**Recommended design.**

1. New job kind `collection-push` (library, `IngestJobKinds` beside `ingest`/`reocr`), queued by
   `ConversionService` when a source with a stored original and no `calibre_id` is converted, if the setting
   `library.calibre.auto-push` (reference.conf, default `true` when the Calibre plugin is enabled) is on.
2. The job calls `Collections.push(Calibre, citekey, Push.Stored, Creator.Automated(...))`. Outcomes: done → record
   `calibre_id`; `Refused(busy)` → the job ends `deferred` with the next due time (backoff 10 min, 1 h, 6 h); any other
   refusal → the job fails with the reason, which `log`/Activity shows (the job outcome is already logged).
3. The scheduler's existing pass enqueues `collection-push` for gaps older than a day, at most N per pass
   (`library.calibre.auto-push-batch`, default 10), so a missed push is retried without a person.
4. A refusal for a missing author is skipped until the author is fixed (§5), and reported once, not every pass.

**Laws/tests.** Plugin-testkit Calibre suite with a temporary library (the plugin tests already run `calibredb` when
present, skipping visibly otherwise): an ingest ends with the book in the library; a locked library (a held
`metadata.db` lock or a fake `calibredb` answering busy) defers and then succeeds; a refused push shows its reason in
the job and the log. Contract (both twins): `gaps` after a batch of fixture ingests lists only the refused one.

**Size** 3–4 days. **Order:** after §5 (authors), weeks 7–12. No owner question beyond the default (`auto-push` on).

---

## 7. #135 (rest) — Zotero, subprocess providers, data-only web panels

**What next does.** The generic `library <name>` group exists (`b018676a21`, `ca57996e4e`); collections declare their
options as data (`SourceCollection.options`, `Calibre.scala:171-175`). Missing: a second collection proving that no CLI
code is needed, subprocess providers, web panels.

**Zotero, the facts.** Zotero 7 serves a **local read-only API** on `http://localhost:23119/api/` (the web API's shape,
enabled in Settings › Advanced), and the connector server (`/connector/saveItems`, `/connector/saveSnapshot`) accepts
new items locally. `zotero.sqlite` can be read read-only while Zotero runs only from a copy (it locks the file), like
Calibre's sqlite fallback. No key is needed for either local path; the web API needs a free key and sync.

**Recommended design.**

1. `plugins/zotero` (first-party, `SourceCollection`): `search`/`item`/`original` over the local API (attachments by
   `items/<key>/file`), `add` over the connector (metadata, then the PDF attachment), `reach` = a GET of
   `/api/users/0/items?limit=1`. Settings: `plugins.zotero.url`, `enabled = false` by default.
2. Done-when proof: `library zotero list|search|import` work with **no** CLI change (`PluginEdgesSuite` gains the case).
3. Subprocess providers: a `plugin-api` contribution `Subprocess(tool, protocol = JsonLines)` whose requests and answers
   are the existing collection SPI records serialised as JSON lines, launched through `util.process` with the plugin's
   grants. One fixture provider in `plugin-fixtures`.
4. Web panels (E37 "data only"): a collection may declare `Panel(fields: Vector[Field])` rendered by a generic Laminar
   view; no code from the plugin reaches the page.

**Size** 8–12 days (Zotero 4–5, subprocess 3–4, panels 2–3). **Order:** after T4's quality items; not in weeks 1–12.

**Owner question.** *Zotero first-party or a user plugin?* Recommended: first-party, disabled by default. It proves the
generic path in CI with the testkit, and keeps one maintained example for authors.

---

## 8. #94 — converter upgrade, the side-by-side record

**What next does.** Already pinned: docling ≥ 2.158, pymupdf4llm ≥ 2.2 (`converter/pyproject.toml:10,20`), tests pass
(`3c3a11b21f`). Missing: the recorded comparison.

**Recommended design (no JVM).** A script `converter/bench/compare.py` (PEP 723 header; `uv run`) that converts the
same files with two locked environments (`git show <old>:converter/uv.lock` → a temporary project) on the fast and the
quality path, and writes a Markdown table: pages, characters, `difflib` ratio old/new, seconds per page, peak RSS
(`resource.getrusage(RUSAGE_CHILDREN)`), images found. Sample: three openly licensed books, named by URL in the script
(a public-domain scan from archive.org, a CC BY born-digital monograph from OAPEN, a two-column CC BY journal issue);
the files are downloaded to a cache, never committed. The table goes into the PR and an ADR line.

**Size** 1–1.5 days (the upgrade itself is done). **Order:** week 2, lane D. **Owner question:** accept the comparison
before the pin is considered final (as planned).

---

## 9. #93 — page numbers and running heads in book text

**What next does.** Fast path: `pymupdf4llm.to_markdown(..., write_images=True, ...)` with no `header`/`footer`
arguments (`converter/app.py:151-154`); in 2.x both default to `True` and are honoured in layout mode (`margins` is not).
Quality path: docling with default OCR options (`app.py:184-211`); a bad text layer is kept. The textless-page check
exists (`_has_text_layer`, l. 180).

**Live size.** Not measurable with the read-only tool (a regex over 339 MiB times out). 1 220 sources have a stored
original and could be re-OCR'd; 190 bodies have no stored original.

**Recommended design.**

1. `header=False, footer=False` on the fast path.
2. Quality path: when `_has_text_layer` is false on more than half the pages, or the layer's ratio of dictionary words
   is low (a pure check over `page.get_text()`), set `opts.do_ocr = True` and `opts.ocr_options.force_full_page_ocr =
   True`.
3. A deterministic post-pass `_strip_running_lines(md, pages)`: a short line (≤ 8 words) that recurs at the top or
   bottom of at least 30 % of pages, normalised by digits → `#`, is removed; bare page numbers at page boundaries are
   removed. Pure, tested.
4. Measurement in the PR with #94's script: running lines left, characters lost, on the three sample books.

**Re-OCR of the affected books** is a separate, owner-run job: `reocr_source --quality` per source exists; a batch
selection operation is not needed (a shell loop over a `query` result suffices), and every re-OCR rewrites quoted
text, so attestations must re-anchor (the existing `reanchored`) and those that do not are listed.

**Size** 2–3 days. **Order:** after #94 (lane D, week 3).

**Owner question.** *Re-OCR existing books after the fix?* Recommended: not in bulk. Re-OCR only sources where a quote
failed to match (the attestation check lists them), one at a time, after a backup.

---

## 10. #101 — OCR without shipping Python (spike)

**What next does.** The converter is an HTTP sidecar behind `Converter` (`modules/library/model/.../ingest/Converter.scala:16-17`),
one implementation `HttpConversion`.

**Recommended spike plan** (10–15 days, go/no-go at the end):

1. Day 1–2: a JVM CLI (`spikes/ocr`) binding onnxruntime's C API with jextract/FFM; load RapidOCR's PP-OCR detection
   and recognition ONNX models; run on one page image.
2. Day 3–6: detection post-processing (DB threshold, contours, min-area boxes, perspective warp) in plain Java;
   Clipper2 Java for unclip; CTC decode.
3. Day 7–8: native-image build of the helper with FFM downcalls registered (`reachability-metadata.json`
   `foreign` section); measure size and start-up.
4. Day 9–11: compare with docling on 20 sampled corpus PDFs (text similarity, reading order, time/page, RSS).
5. Day 12: the packaging fallback measured only if 4 fails: PyInstaller one-folder vs today's relocatable folder on
   disk, start-up, signing.
6. ADR with the numbers and the decision.

Risks: PP-OCR's layout is line-level only (no tables, no reading order across columns); docling's layout model has an
ONNX export, TableFormer does not. A "go" likely means Java OCR for scans plus pymupdf for born-digital text, with
docling retired, and tables degraded.

**Owner question.** *Go/no-go after the spike* (as planned). Pre-agreed criterion recommended: go when text similarity
on scans is within 2 points of docling, time/page is no worse, and the helper's binary is under 150 MB with models.

---

## 11. #107 — OCR providers as plugins

**Recommended design.** `plugin-api` gains `OcrProvider`: `convert(file: SourceFetcher.File, options:
OcrProvider.Options): Either[Plugin.Failure, OcrProvider.Document]` with `Document(markdown, pages, images)` mirroring
`Converter.Document`. `Converter` in the library becomes a host adapter over the registry: the chain is a setting
(`ingest.ocr.providers = ["docling"]`), and `ingest`/`reocr` take an optional `--provider`. The bundled converter is the
`ocr-docling` first-party plugin over HTTP (byte-identical: the adapter passes the same request). Testkit: an
`OcrProvider` harness and a fixture provider (`plugin-fixtures/hello-ocr`, returns fixed Markdown).

**Laws.** The docling plugin's output equals today's `HttpConversion` output on the converter's test books (recorded).
Choosing the fixture provider per job yields its fixed Markdown.

**Size** 6–8 days. **Order:** after #101's decision (the JVM OCR becomes the second real provider); the SPI shape is
part of the plugin generation (decision listed in the roadmap).

---

## 12. #84 — Semantic Scholar key row

**What next does.** The setting exists (`acquire.semantic-scholar.api-key`, `reference.conf:1010-1015`);
`docs/user-guide/how-to/credentials.md` has rows for CORE and Europeana (l. 139-141) but none for Semantic Scholar.

**Checked 2026-12-23** on semanticscholar.org/product/api: the "Request an API key" button opens a form on the same page
(`#api-key-form`); the key is delivered **by e-mail**; without a key requests share a pool "rate-limited to 1000
requests per second shared among all unauthenticated users"; the introductory key limit is **1 request per second**.
The form's fields are not visible without opening it in a browser.

**Recommended row:** sign-up URL, "the key arrives by e-mail", the 1 RPS gotcha (a key is slower per call than the
shared pool but not throttled in busy periods), the setting with a secret reference example. The fields are filled in
after the owner opens the form (a human step; the row stays unverified until then).

**Size** 0.5 day. **Order:** week 1, lane D. **Owner action:** open the form and note its fields (no submission needed).

---

## 13. #655 (rest) — histogram year 0 in the page

**What next does.** The server bins are fixed and proved (`0665c96fda`). The page still has the workaround:
`Bar.of` drops a `[0, 0]` bucket (`modules/web/.../explore/timeline/Bar.scala:28`), and `Astronomical.of` maps 0 to 1
(`Astronomical.scala:15-17`).

**Recommended change.** Remove the filter. `Astronomical.of` becomes the plain historical → astronomical map (`y < 0 →
y + 1`, else `y`), total over `Year` (a client type is `Pure`, rule 2), with no special case: if 0 ever arrived it would
show as 1 BCE's slot, and the server's law (`BinsLawSuite`) is what guarantees it does not. Tests: the existing timeline
suites, plus `Astronomical.of(-1) == 0`, `of(1) == 1`, and `historical ∘ of == id` on non-zero years.

**Size** 0.5 day. **Order:** week 1, lane C.

---

## 14. #85 — GVP licence and citation

**What next does.** The credit is in three places that agree with each other: `reference.conf:274-278` (data credits),
`reference.conf:961` (`events.catalogues`: licence "Smithsonian Terms of Use (non-commercial use with attribution)",
citation "Global Volcanism Program, Volcanoes of the World (v. 5.x), … https://doi.org/10.5479/si.GVP.VOTW5-2024.5.2"),
`plugins/events/.../GvpCatalogue.scala:31-34`, and the docs (`exploring/events.md:37`, `how-to/open-data.md:133`).

**Checked 2026-12-23.** volcano.si.edu still answers 403 to automated fetches (Cloudflare). From search results of
GVP's own pages (`gvp_cite.cfm`, `gvp_termsofuse.cfm`): GVP's terms defer to the **Smithsonian Terms of Use** (personal,
educational and non-commercial use; no selling the content); the recommended citation names the **exact version and
upload date** and a version-specific DOI of the form `10.5479/si.GVP.VOTW5-<year>.<version>`; previous versions are not
kept, so the version used must be stated; v. 5.3.x DOIs are `VOTW5-2025.5.3`, and a v. 5.4.0 of 7 Aug 2026 has a 2026
DOI. So "v. 5.x" with the 2024 DOI is wrong for any import made now.

**Recommended change.** The citation becomes a template filled at import: the plugin reads the database version and
date that GVP's WFS service or its "About the database" page states, and the import report (already carrying
`citation`, design §2.3) records "Global Volcanism Program, <year>. [Database] Volcanoes of the World (v. <version>;
<date>). Distributed by Smithsonian Institution, compiled by Venzke, E. https://doi.org/10.5479/si.GVP.VOTW5-<…>".
When the version cannot be read, the citation says "version as of <import date>". The licence line stays, with
"non-commercial" kept. The wording is checked word for word by a person in a browser (the site refuses tools), and the
PR quotes it.

Note for the owner: Smithsonian's non-commercial term travels with the data. A `.hmx` bundle that carries GVP events
(`event_catalogue` records are carried, design §2.5) passes that term on; the bundle's credits should name it.

**Size** 0.5–1 day. **Order:** week 1, lane D (the person's browser check), then the template change rides with any
lane touching `plugins/events`.

---

## 15. #91 — deterministic, order-independent place merge

**What next does.** The loader writes places with `INSERT … ON CONFLICT (id) DO UPDATE SET label = EXCLUDED.label, …`
(`modules/catalogue/infra/.../gazetteer/PostgresGazetteerRepository.scala:319-343`), names, links and descriptions the
same way (l. 381, 438, 485). The last import wins every field. A place's id is derived per dataset
(`GazetteerLoader.placeIdOf`, `GazetteerLoader.scala:253-260`; `Gazetteer.placeIdFor`), so the same site from two
gazetteers is two places unless ids coincide.

**Live size.** 1 818 744 places: Wikidata 1 056 272, GeoNames 664 717, Pleiades and Natural Earth seed (no
`import_source`) 60 666, TGN 37 087, local 2. `site_type` is set on almost none outside the Wikidata extract. The
duplicate count (places sharing a Pleiades/Wikidata/GeoNames/TGN id through `place_links`) could not be measured with
the read-only tool (timeout); it is step 1 of the work, on a restored copy.

**Recommended design.**

1. **Observations, not places.** New table `place_observations(gazetteer text, ref text, version text, label text,
   names jsonb, geom geometry, precision text, period int8range, start_unknown boolean, date_source text, types text[],
   cross_ids jsonb, licence text, PRIMARY KEY (gazetteer, ref))`. An import replaces its own gazetteer's rows
   (`DELETE … WHERE gazetteer = $g AND ref <> ALL($refs)` then upsert), so an import is idempotent and affects only
   its key. `places`, `place_names`, `place_links`, `place_types` become **derived**.
2. **Identity.** Union-find over cross-ids (`pleiades`, `wikidata`, `tgn`, `geonames`): two observations are one place
   when they share any id (Wikidata's P1584/P1566/P1667 give Pleiades/GeoNames/TGN for most sites). A component's id is
   the smallest id by scheme rank Pleiades < Wikidata < TGN < GeoNames < own ref, so it is a function of the set.
   An id that changes because components merge is kept in `place_aliases` (exists), and `finding_places`,
   `place_overrides` and events follow the alias.
3. **Merge per field** (a join-semilattice: commutative, associative, idempotent). Precedence is a total order on
   `(field rank of the gazetteer, precision, ref)`:
   - names: union of `(name, lang, period)`; label = the top of the rank (manual override first, then the rank below);
   - geometry: best precision (`precise > approximate > rough > related > unlocated`), ties by gazetteer rank, then ref;
   - dates: the hull of the dated observations' spans, each span's source kept; `start_unknown` only if no observation
     has a start;
   - types and site type: union; `site_type` = top-ranked type;
   - licence/attribution: the set of the contributing gazetteers' credits.
   `place_overrides` apply after the merge, as now.
4. **Pure core.** `PlaceMerge.merge(observations: Vector[Observation]): Vector[Place.Merged]` in `catalogue/model`,
   used by both twins; Postgres rebuilds derived rows per **changed component** (components touched by the import),
   not the whole table, in batches inside the import job.
5. **Migration.** One schema migration (the table) and a rebuild job, not SQL backfill: the job derives observations
   from today's rows (their `import_source`/`import_ref` are the key), then rebuilds. Rehearsed on a restored copy with
   counts before and after (places, names, links, finding_places resolved, overrides applied).

**Laws/tests.** Property (both twins): for any observations and any two permutations, the derived places are equal;
`merge(a ++ b) == merge(merge-as-observations(a) ++ b)`; importing the same file twice changes nothing; removing a
gazetteer's observations and re-importing restores the same places. Fixture: Asine's five records (Pleiades, Wikidata,
GeoNames, TGN, a seed) collapse into one place with all names. A rebuild over the fixture equals a fresh build. A
performance budget on the restored copy: a Pleiades re-import (≈ 60 k observations) rebuilds in under 10 minutes.

**Size** 10–15 days. **Order:** after week 12, first of T5's gazetteer chain (#91 → #92 → #90/#89). Needs one migration
slot when it starts (after V119).

**Owner questions.**

- *Merge precedence per field.* Recommended gazetteer rank for labels and geometry ties: manual > Pleiades > Wikidata >
  TGN > GeoNames > Natural Earth; geometry by precision first; dates as the hull of attested spans (not "best source
  wins"), sources kept per span.
- *Question 12: the same edit model for sources, findings and articles?* Recommended: no. Imported observations merge
  mechanically; authored content keeps the merge planner with a person deciding.

---

## 16. #92 — built-in gazetteers as plugins

**What next does.** `GazetteerSource` is `fetch(http): Either[Failure, Vector[GazetteerPlace]]`
(`modules/plugin-api/.../GazetteerSource.scala:6-10`): one in-memory answer, fine for Cliopatria/AWMC/ChronOntology
(`plugins/gazetteers`), unusable for Wikidata's 1 M records. Pleiades, Natural Earth and the curated layer are committed
LPF files built by `db/places/build.py`; GeoNames, TGN and Wikidata are extracts built by `db/gazetteer/build.py` and
pinned by SHA in `db/gazetteer/extracts.json`.

**Recommended design.**

1. SPI: `GazetteerSource.read(context): GazetteerSource.Feed` where `Feed` is either `Pages(next: Cursor => Page)` for
   APIs or `Dump(url, sha256, format)` for bulk files the **host** downloads, caches under the data directory and pins.
   Records are `GazetteerPlace` extended with `crossIds`, `precision`, `dateSource` — i.e. the observations of §15.
2. Each source becomes a first-party plugin (`gazetteer-pleiades`, `-geonames`, `-wikidata`, `-tgn`,
   `-natural-earth`, `-curated`), with `enabled` and its credit declared in the plugin (`GazetteerRights`), shown on
   Credits from the registry, not from `data.credits`.
3. `build.py` logic moves into the plugins (Scala parsers over the dumps: Pleiades JSON, GeoNames TSV, TGN N-Triples,
   Wikidata via QLever SPARQL pages). The committed seeds stay as the fallback dump the Pleiades and Natural Earth
   plugins point at when offline.
4. Architecture rule: only the gazetteer import service writes `place_observations` (an `ArchitectureLint` repository
   rule), and nothing writes `places` except the merge.

**Size** 10–15 days. **Order:** after #91. **Owner question:** *the order, #91 first* — recommended, as planned.

---

## 17. #90 — gazetteer coverage: dating, OSM heritage, national registers

**Live size.** Of 1.82 M places, the Wikidata extract (1.06 M) carries dates and site types; GeoNames, TGN and the seed
mostly do not. The issue's "94 % undated" is consistent with these source shares; the exact share is measured on the
restored copy in step 1.

**Recommended design** (after #91/#92; every source is a plugin):

1. Dating as observations: Wikidata P571 (inception), P580/P582 (start/end), P2348 (time period → PeriodO via its
   P9350 mapping); OSM `start_date`, `historic:civilization` → a PeriodO period; Pleiades name periods. Each yields a
   dated observation with its `date_source`; the merge's hull does the rest.
2. `gazetteer-osm-heritage`: Overpass API (keyless) for `historic=*` and `heritage=*` per region, Greece first; ODbL
   credit; paged by bounding box.
3. National registers, Greece first: a licence check per register before any code. Wikidata already mirrors many
   registers' ids (P1435 designation plus the register's own id property), which is CC0 and covers the identity side
   even where the register's own data is not openly licensed.
4. Coverage audit operation `places coverage --region <bbox>`: dated share, duplicate components, missing named
   monuments, before/after.

**Size** 10–20 days. **Owner question:** *which registers?* Recommended: only registers with an open licence (CC BY,
CC0, ODbL, or an explicit open-data release); otherwise use their ids through Wikidata. For Greece, check the
Ministry of Culture's open data release first.

---

## 18. #89 — Pleiades keeps more, the place card shows it

**What next does.** The seed is built from Pleiades' **CSV** dumps (places + names, `db/places/build.py`), which lack
connections, references and location accuracy; the Wikidata id is kept as a property (l. 308-309). Tables for the
richer record exist: `place_descriptions`, `place_types`, `place_relations`, `place_links`.

**Recommended design.** Read Pleiades' JSON dump (`pleiades-places-latest.json.gz`, CC BY 3.0): `description`,
`placeTypes`, `connections` (with `connectionType`) → `place_relations`, `references` → a new `place_references`
table (place, citation text, URI, kind), `locations[].accuracy` → `location_precision`, names' `attestations`/time
periods → `place_names.period`, Wikipedia/Wikidata links → `place_links`. The place card's operation adds these as
sections; connections link to the connected places' cards. Attribution kept on the card (exists).

**Size** 4–6 days. **Order:** after #92 if Pleiades has moved to a plugin by then (it should: the parser is written
once, in the plugin). One migration slot (the references table) — or fold it into #91's.

---

## 19. #88 — period presets beyond Europe and the Near East

**What next does.** `periods.periodo-collections = "p0ds9qj,p0m64td,p0qk76z"` (`reference.conf:1401-1404`), the BSA
(Greece), EAMENA (Near East and North Africa), UCLA Egyptology. Presets are grouped by region heading (`db/periods/README.md`).

**Recommended design.** A selection script over the PeriodO dump (`db/periods/build.py` gains `candidates`): for each of
Asia, Africa (sub-Saharan), the Americas and Oceania, list authorities whose periods' `spatialCoverage` falls in the
region, ranked by number of periods with both start and end, English labels present, and a published source. A person
picks one or two per region from that list; ids go into the default and into the seed with region headings. The menu
stays grouped by region, folded except the map's region, so its size grows without slowing the first paint (measured
against the 100 ms rule in the existing browser test).

**Size** 3–4 days. **Order:** lane D research after week 6; the code change is small. **Owner question:** *which
authorities* — recommended: decide from the script's ranked list, preferring authorities that cover a whole region
with a single chronology.

---

## 20. #83 — Rijksmuseum media collection

**Checked 2026-12-23.** `https://data.rijksmuseum.nl/search/collection?description=…` answers keyless with a Linked
Art `OrderedCollectionPage` (`@context https://linked.art/ns/v1/search.json`, `totalItems`, `first`/`last`/`next`).

**Recommended design.** `media-rijksmuseum` in `plugins/media`, on the `MuseumCollection` pattern
(`plugins/media/.../MuseumCollection.scala`, as Smithsonian and Europeana): search by keyword per place name, resolve
each object (`https://id.rijksmuseum.nl/{id}`, `Accept: application/ld+json`), follow `shows` → VisualItem →
`subject_to` (licence URL) and `digitally_shown_by` → `access_point` (IIIF). Refuses objects after `max-year`, natural
history specimens, licences outside the configured list; self rate-limit (3 requests per candidate). Recorded-traffic
oracle; credit on Credits from the plugin. Reserved id per the plugin-ids design.

**Size** 3–4 days. **Order:** any free week; no dependency.

---

## 21. Implementation order

Migration slots in order: V118 (#124, lane A) → **V119** plugin ids §3.2 → #91's observation table (later). #164 takes
no slot.

| step | item | lane | days | needs |
|---:|---|---|---:|---|
| 1 | #163 split `Collection.Export` | C (sbt) | 0.5 | — |
| 2 | #655 rest, `Bar`/`Astronomical` | C | 0.5 | — |
| 3 | #85 GVP wording (person's browser check) + citation template | D, then C | 0.5–1 | owner reads the page |
| 4 | #84 Semantic Scholar row | D | 0.5 | owner opens the form |
| 5 | Plugin ids §3.2, V119 | C | 2–3 | V118 landed |
| 6 | #164 host image links: one link model, write-time normal form, check + fix | C | 2 | decision Q2 |
| 7 | #94 comparison record | D | 1–1.5 | — |
| 8 | #93 running heads | D | 2–3 | #94 |
| 9 | #98 authors and citekeys | A | 3–4 | step 5 |
| 10 | #97 Calibre auto-push | A | 3–4 | #98 (authors) |
| 11 | #176 refusal taxonomy, retries, keyless fetchers, report | A | 6–10 | steps 5, 10 |
| 12 | #83 Rijksmuseum | any | 3–4 | — |
| 13 | #88 period authorities | D, then C | 3–4 | — |
| 14 | #101 spike | D (native build when memory allows) | 10–15 | — |
| 15 | #107 OCR SPI | A | 6–8 | #101 decision |
| 16 | #91 observation merge | C | 10–15 | slot after V119; restored copy |
| 17 | #92 gazetteer plugins | C | 10–15 | #91 |
| 18 | #89 Pleiades record | C | 4–6 | #92 |
| 19 | #90 coverage | C | 10–20 | #91, #92; register licences |
| 20 | #135 rest: Zotero, subprocess, panels | B | 8–12 | — |

Steps 1–8 fit the roadmap's weeks 1–3; 9–11 its weeks 7–12 for lane A; 16–19 start after week 12.

## 22. Decisions needed (with recommendations)

1. **Plugin ids split** — pages and total reads before the cut-over, V119 recording after. *Yes.*
2. **#164** — the live problem is 636 dead host-path links in 24 sources (no `figures/` links remain). Replace the
   planned data migration with a check-and-fix run once after a backup, and no version slot. *Yes.* The 24 keep their
   captions as text; re-OCR from Calibre only on request.
3. **#176** — API fetchers for DOAJ, Handle and Semantic Scholar now; Wiley TDM and Elsevier only if you register their
   free keys; a plain 403 on the only OA location goes to the hand-off list labelled "refused".
4. **#98** — BGN/PCGN-style ASCII for Cyrillic and ELOT 743 for Greek from a hand table, the upstream's Latin form first,
   no ICU; rename the 15 `anon` keys one by one through a proposed fix (aliases kept).
5. **#97** — Calibre auto-push on by default when the Calibre plugin is enabled.
6. **#135** — Zotero as a first-party plugin, disabled by default.
7. **#93** — no bulk re-OCR; re-OCR only sources whose quotes fail to match.
8. **#101** — go/no-go criterion agreed before the spike: scan-text similarity within 2 points of docling, no slower
   per page, helper under 150 MB.
9. **#91** — precedence: manual > Pleiades > Wikidata > TGN > GeoNames > Natural Earth for labels and geometry ties;
   geometry by precision first; dates as the hull of attested spans with their sources kept. Question 12: no, authored
   content keeps the person-decided merge planner.
10. **#92** — #91 first.
11. **#90** — only openly licensed registers; otherwise their ids through Wikidata.
12. **#88** — pick authorities from the script's ranked list.
13. **#85** — note that GVP's non-commercial term travels with bundles that carry GVP events.
