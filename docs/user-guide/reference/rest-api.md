# REST API

!!! note "Reference generation pending"
    M11 S8 will regenerate this inventory from next's operation registry. Inherited sections below
    may still describe master. Use the running server's OpenAPI description for its actual routes.

S9 declares `POST /api/merge/apply` with `bundle`, `planHash` and the same resolution selections
as planning, plus `GET /api/merge/apply/{job}`. The response carries `job`, `state`, `bundle`,
`planHash`, `elapsedMs`, optional `result` and `problems`. Admission requires `settings.write`
and `settings.read`; status requires `settings.read`. This draft is blocked in server composition
by capture checking and is not runnable yet; see [the S9 evidence](https://github.com/histmersion/histmersion/blob/next/rewrite/m8/acceptance.md#60-s9-empty-capture-repair-and-apply-validation-2026-12-16).

On `next`, `POST /api/bundle/import?dryRun=true` previews streamed `.hmx` bytes with `settings.write`.
Omit `dryRun` to import. `POST /api/merge/import` accepts exactly one of `bundle` (a kept SHA-256)
and `archive` (base64 bytes), plus optional `dryRun`, `resolutions`, `resolutionFile`, `resolve` and
`editions`. That operation requires `settings.read` and `settings.write`. Dry runs leave owner rows,
originals and history unchanged; prepared writes recheck the snapshot before their coordinated transaction.

On `next`, `POST /api/sources/import` accepts an optional `figures` array of `{name, base64}` beside
`text`, `citekey`, `body`, `mtime` and `force`. Figure-bearing imports require both `library.write` and
`media.write`. The server measures the images, applies its filename/MIME/size policy and publishes through
the owning source and asset services in one shared transaction. Invalid input publishes nothing; a stale
note skips both source and figures. Imports remain additive and preserve earlier figures. Body image links
are normalized to `assets/<safe-name>`, whose original bytes are served at `/source/{citekey}/assets/{name}`.
The source Markdown view makes these image addresses absolute under `histmersion.server.public-url` for
body excerpts and whole views. The stored body and JSON source retain their canonical relative addresses.

After a successful ingest or re-OCR publishes its body and figures, the worker selects an illustration and
then attempts a missing Open Library cover. Re-OCR reselects the illustration from the replacement figures;
an existing cover is reused. Selection checks `media.write` for the job's original caller. Its notes join
the completed job's page count. A picture refusal or failure leaves the completed conversion available and
adds a `pictures unavailable` note; a failed conversion never starts picture selection.

On `next`, `POST /api/media/covers` previews source covers and illustrations by default. An apply
sets `dryRun: false` and names one nonblank `citekey`; bulk applies use `POST /api/media/covers/job`,
which answers **202 Accepted** with a queued `JobInfo`. Both require `media.write`, accept `limit`,
`refresh`, `covers`, `illustrations`, `isbn`, `calibre` and `openLibrary`, and reject unknown request fields. Calibre and Open Library
acquisition use the server's owning services. The job shares admission with media imports and supports
pause, resume and cancel between complete source operations through the jobs endpoints.
Reports distinguish a Calibre book missing from the collection from a book without a cover or usable
identifier. Source ISBN/OCLC fallback remains available; unsuccessful local selection alone writes no checkpoint.
An Open Library response exceeding `media.max-bytes` is skipped with a zero-result checkpoint;
the existing cover is retained. A bounded refusal reports `cover is larger than media.max-bytes`
without claiming the length of unread bytes. An oversized thumbnail retains the downloaded original.

`PUT /api/media/sources/{citekey}/cover?key=...` requires `media.write` and accepts binary image bytes.
Its optional `provider` defaults to `calibre`; other providers are refused. The source must already exist.
JPEG, PNG, GIF and WebP signatures are accepted up to `histmersion.media.max-bytes`. The picture and its
cover selection commit together, preserving any illustration and the previous cover's original bytes.
The converter prepares thumbnails before the write transaction; a thumbnail refusal retains the original
image as the local fallback. `media.max-bytes`, `media.thumb-px` and `media.thumbnail-timeout-seconds`
(60 seconds by default, `HISTMERSION_MEDIA_THUMBNAIL_TIMEOUT_SECONDS`) are rebuilt on reload.
The response is a `Picture`. The binary upload remains an HTTP operation; collection-based acquisition
also runs through the source pictures operations described above.

On `next`, the server serves the media import operations over the collections its plugins register. Each
collection is judged by the host's licence allowlist (`histmersion.media.<collection>.licences`; for a plugin
collection, `histmersion.media.collections.per-collection.<id>`, else `histmersion.media.collections.licences`),
which reloads in place. `GET /api/media/providers` requires
`media.read`; `POST /api/media/import` and `/api/media/import/job` require `media.write`. Their JSON input
accepts `provider`, `dryRun`, `limit`, `place`, `event` and `refresh`, refusing unknown keys and simultaneous
place/event targets. Missing provider means Wikidata, missing `dryRun` means preview and missing `refresh`
means reuse. Preview answers synchronously without writes. Synchronous applies require one target;
bulk applies use the job route, which returns **202 Accepted** with the queued job. Dry-run jobs are refused.
A competing import or active covers job refuses admission. Reports retain licence refusals, revoked rights,
failures, role counts and matching samples. Production enablement and the legacy import/follow CLI flow
remain part of unfinished M7 assembly; these declarations do not establish their availability.
Own collections retain filenames derived from statement keys and use their supplied thumbnails.
Their report samples show statement notes separately from the basis stored on display links.
The `linked` count reports newly inserted links; refreshing an existing link does not increase it.
Retained collections apply the host's request timeout and retry budget to metadata and bounded renditions.
Every attempt respects both the collection's interval and the host's minimum interval. Retry-After beyond
the configured cap retains the final refusal; redirects continue to check host grants and strip cross-host
credentials. These components do not remove the production policy-reader prerequisite described above.

On `next`, `POST /api/media/fill-licences` requires `media.write`. Without `apply=true`, it previews eligible
source figures. Applying copies each nonblank source licence into its figures' blank licences in one atomic
write. Explicit figure rights and provider pictures are retained. The response is
`FigureLicenceFill{candidates, updated, applied, bySource[{key, n, allowed}]}`, ordered by count descending,
then source key in code-point order. The source records are retained.

IIIF source-figure reads require `media.read`. `GET /iiif/{citekey}/{name}/info.json` reports Image API 3
dimensions and an id based on `server.public-url`. Image requests use
`/iiif/{citekey}/{name}/{region}/{size}/{rotation}/{filename}`: regions are `full`, the legacy `square` alias,
or `x,y,width,height`; sizes are `max`, `^max`, `width,`, `,height`, `width,height`, and `!width,height`.
Percentage regions, the legacy size `full` and nonzero rotations return 400. Filenames are `default.jpg`, `default.jpeg` or
`default.png`; JPEG composites transparency onto white. Both routes emit `Access-Control-Allow-Origin: *`;
image responses retain `Cache-Control: public, max-age=31536000, immutable`.
The strictly positive `media.image.*` budgets bound input bytes, decoded pixels, resized pixels and
encoded bytes; a corrupt image or an exceeded budget returns 400. These budgets and the public URL are
rebuilt on reload.

On `next`, `GET /api/asset-links` requires `media.read`. Its optional filters are `citekey`, `asset`
(the figure filename), `target_type` and `target_id`. Blank filename and target filters are ignored; a blank or
padded `citekey` returns an empty page. Results are ordered by numeric
link id, with `offset: 0` and `next: null`. `POST /api/asset-links` requires `media.write` and takes
`citekey`, `assetName`, `relation`, `targetType`, `targetId`, optional `xywh`/`notes`, and optional attribution.
Relations are `depicts`, `taken_at`, `illustrates` and `page_of`; targets are places, events, findings, sources
or articles. A figure must exist; a target can be recorded before its entity exists. Source and target aliases
resolve to their current keys. An identical create returns the existing id and creator.
`DELETE /api/asset-links/{id}` requires `media.write`; deleting a missing id returns 404. Unknown relation or
target vocabulary returns 400. Figure renames retain their links, removed figures remove their links, and source
rename/delete follows source and finding references atomically. Picture bookmarks retain the picture UUID
through a figure rename and report a deleted picture after its removal.

On `next`, picture reads require `media.read`: `GET /api/media` (provider, license, place, event, q,
limit, offset), `GET /api/media/facets`, `GET /api/media/{uid}` and `GET /api/media-geo`
(kind, provider, license, from, to, limit). Lists include revisions and the next offset; metadata reads
do not load image blobs. `GET /media/{uid}/file` returns original bytes and their MIME type.
`GET /media/{uid}/thumb` returns a stored thumbnail, with original-byte fallback for source figures
and Calibre/Open Library covers. Other provider pictures without thumbnails return 404.

Source figure uploads use `POST /api/sources/{citekey}/assets` with a JSON array of base64 inputs and require
`media.write`. Admission checks the source before decoding; any invalid payload refuses the whole batch.
The legacy `stored` count counts accepted inputs after batch deduplication; an existing filename retains its
bytes and still counts as accepted.
`GET /api/sources/{citekey}/assets/{name}/detail` requires `media.read` and includes `uid`, `revision`, hash,
dimensions and creation metadata. `PATCH /api/sources/{citekey}/assets/{name}` requires `media.write` and the
current `revision`; stale writes return 409. Omitted metadata stays, JSON null clears it, and an inverted
period refuses the whole patch. Clearing either coordinate clears the point; replacing a point takes both
coordinates. The binary `/source/{citekey}/assets/{name}` read requires `media.read` and retains its immutable
cache header.

`GET /api/sources/{citekey}/assets` lists file metadata with `media.read`; an unknown source returns `200 []`.
Picture facets retain the `allowed` flag, and retrieval timestamps are emitted at whole-second precision.
Unknown `/api/…` routes return a JSON 404 problem, including the legacy incorrect picture binary prefix.

On `next`, `POST /api/site-types/refine`, `POST /api/events/import`,
`POST /api/events/rederive` and `POST /api/events/candidates` answer **202 Accepted**
with `JobInfo`, as on master. Read `/api/jobs/{id}` for progress and completion.
Refinement accepts `dryRun`, `refresh` and `limit`; its job subject identifies a
dry run. These operations require `catalogue.write`.

On `next`, `POST /api/restore` accepts `{file, force?}` and returns file, schema version, source counts,
duration and warnings. `POST /api/maintenance/vacuum` accepts `{analyze?, tables?}` and returns a job;
its stored detail records the normalized table plan. `POST /api/reindex?after=…&limit=…` returns
`{sources, chunks, lastCitekey, remaining}`. These writes require `settings.write`.
`GET /api/maintenance/status` requires `settings.read` and returns `{active}`, with `null` when idle.
During restore, admitted work drains and new database operations refuse until admission reopens.

On `next`, the acquire list uses `GET`/`POST /api/queue/acquire` and
`POST /api/queue/acquire/recheck`; its items are changed and removed with the work lists'
`PATCH`/`DELETE /api/queue/items/{id}` (library-write permission for an acquisition item); its meta file is
`GET /api/queue/acquire/export`, the work lists' shared export. Candidates use `GET /api/acquire/candidates`,
`POST /api/acquire/candidates/mark`, `POST /api/acquire/candidates/sweep` and
`GET /api/acquire/candidates/watches?goal=…`. Reads require `library.read`; writes
require `library.write`. Recheck bodies accept `dryRun`, `all`, `id`, `limit` and
`by`; sweep bodies require `goal` and accept `dryRun`.
`GET /api/research/state` combines open approvals, acquisitions, tasks and paused
runs. Filter by `kind`, `goal` or `who`; totals count both actors before `who` is
applied. `GET /api/research/state/acquisitions/{id}` reads stored acquisition evidence.
Rechecks are legal-only. Enabled manager passes respect the interval, persistent
drain and shared autopilot allowance. Queued and running recheck jobs resume after
a restart, skipping items checked since the job began.

On `next`, library reads require `library.read`. `GET /api/sources` accepts the search
filter (`q`, repeated `tag`, `author`, `place`, `topic`, `status`, publication years,
deep-time years and a bounding box), paging and sorting. `GET /api/search` serves the
search box. `GET /api/findings` returns map points; `/api/findings/page` includes paging
and a total. `/api/facets` counts field values and `/api/aggregate` returns histogram
bars or a tree grouped by time, region, or both.

`POST /api/query` takes `{"sql":"SELECT …"}` and runs one read-only statement with
the configured timeout, row cap and cell cap. `GET /api/schema/tables` lists the
relations that its dedicated role may read. Personal tables and the write log are
excluded. If the dedicated role cannot be provisioned or reached, both operations
answer 503 with group `query`, case `RoleUnavailable`.

On `next`, `GET /api/lint` runs the corpus lint through every owner's registered rules
(library, research, catalogue, media) in the registered report order. It requires
`settings.read` plus the four areas' read permissions (`library.read`, `research.read`,
`catalogue.read`, `media.read`). Each repeated `rule` names one rule; names ignore case and
surrounding blanks, come back in the order asked and once each, and none means every rule
served. An unknown name answers 400 (group `lint`, case `Unknown`) listing every unknown
and every known name. A registered rule whose owner does not serve it yet answers 503
(case `Unserved`); today these are `finding-geocode`, `finding-unplaced`,
`finding-placeholder`, `place-kind`, `place-grid-point` and `place-imported-point-area`,
and the default report leaves them out. `count` is always the true total and `items` lists
at most `lint.max-items`. `POST /api/lint/fix` requires `settings.write`, `library.write`,
`research.write` and `catalogue.write`; it runs the every-call repairs
(`unresolved-short-citekeys`, then `stale-chunks`) and, by rank, those of the rules named;
an unknown name selects nothing. The answer carries every counter, zero when untouched.
`POST /api/lint/tool` (query `rules`, `fix`, `article`, `source`) is the MCP `lint` tool's
route: it answers `{markdown}` with the tool's text. `POST /api/lint/markdown` is not served
on `next` yet.

On `next`, `GET /api/sources/{citekey}/lint` requires `library.read` and reports
formatting issues in the source's summary and notes. `POST /api/sources/{citekey}/lint/fix`
requires `library.write`, applies safe repairs, and returns the remaining issues and
the repairs made. Both accept former citekeys. The report contains `subject`,
`issues`, `fixed` and `text`; each issue names its rule, severity, field, line,
column, excerpt, message and optional fix.

Source PUT and PATCH accept `strict=true` (default `false`). A strict write refuses
formatting errors in supplied summary and notes before writing any field; warnings
are accepted, and the stored scan is excluded. Successful PUT and PATCH answers
include `formatting` issues. Source GET answers carry an empty `formatting` vector;
use the lint endpoint for a fresh report.

On `next`, `GET /api/articles/{slug}/lint` requires `research.read` and reports the
formatting issues of the article's body and summary, its wikilinks resolved as its page
resolves them (a source by citekey, former citekey or unique short form; an article by slug
or old slug). `POST /api/articles/{slug}/lint/fix` requires `research.write`: it applies the
safe repairs, writes the body and summary only if the article is unchanged since it was read
(the replaced text becomes a version and the article's links are derived again), and returns
the remaining issues and the repairs made. A concurrent edit wins: the repair is refused with
409 (`article`, `Stale`) and writes nothing. Both accept old slugs; the CLI commands are
`article lint <slug>` and `article lint fix <slug>`.

On `next`, `PUT /api/articles/{slug}` (MCP `put_article`, CLI `article put <slug>`) requires
`research.write`. It creates the article or replaces all of it: the title and kind are required,
a missing summary is the body's first paragraph, generated sections are dropped, tags and regions
are trimmed, `periodStart`/`periodEnd` come together, the filter is tidied (an empty one records
none) and each reason is stored under its source's current citekey, at most
`limits.coverage-reason-chars` characters. A replacement keeps the article's uid, creator and
creation time, saves the replaced body and summary as a version and derives its links again, all
in one transaction; an old slug writes the article it was renamed to. `strict=true` refuses a
formatting error and writes nothing. The answer is the article's full view. An unknown key is
refused; `createdBy` and `via` are not accepted yet, and the MCP tool takes the article as its
`body` argument.

On `next`, `PATCH /api/articles/{slug}` (MCP `patch_article`, CLI `article patch <slug>`)
requires `research.write` and changes only the parts it names: `title` and `summary` (a blank
one keeps the stored one, a stand-in summary is refused), `body`, `append` (at the end, or under
the heading `section` names; a section the body lacks is refused with 404), `tags`
`{add, remove, replace}`, `regions`, `period{start, end}`, `kind`, `filter` (`{}` clears it),
`reasons` (merged into the stored ones under each source's current citekey; an empty one removes
it) and `critiqueReasons` `[{src, dst, reason, by}]` (both sources must exist; the reason is kept
under the direction of the challenges/refutes/updates/superseded_by edge joining them, refused
without one; an empty reason removes the pair's; `by` defaults to `person`). The article as
patched is written only if it is unchanged since it was read: with `ifUpdatedAt` a changed
article is refused with 409 (`article`, `Stale`) and nothing is written; without it the patch
is applied again to the newer article. A changed article keeps its replaced body and summary as
a version, its links are derived again and its `updatedAt` moves on; a patch of critique reasons
alone leaves the article, its versions and its `updatedAt` as they are. `strict=true` refuses a
formatting error in the article as patched. The answer is the article's full view; an old slug
patches the article it was renamed to. An unknown key is refused; the MCP tool takes the patch
as its `body` argument.

On `next`, `GET /api/articles/{slug}/export` (MCP `export_article`, CLI `article export <slug>`)
requires `research.read` and returns the Markdown note: frontmatter in stable order, the trimmed body,
and the marked generated Not used and Method sections when a filter is recorded. The frontmatter
preserves the filter, including `extra_queries`, and reasons sorted by citekey. Old slugs export the
current article under its current slug; an unknown article is 404 (`article`, `Missing`). Reading an
export changes no article or version.

`POST /api/articles/import` requires `research.write`. Send `text` (a Markdown note), optional
`slug` and `kind` fallbacks, optional `mtime` in epoch milliseconds, and optional `force` and
`strict` booleans. Frontmatter wins over fallbacks; `type` wins over `kind`, `question` supplies
an absent summary, and legacy `topics` and `cultures` join the tags. Missing frontmatter is
400. Old slugs are refused with 400. Unless forced, an article newer than the note's mtime is
skipped before the formatting gate. A write uses the same atomic replacement as PUT, with
generated blocks removed. Inverted note period bounds are swapped; an invalid filter is
dropped. Complete note periods containing a year outside the historical-year type are refused.
The result contains `imported`, `failed`, `edgesResolved` and `skipped`. Unknown keys are refused.
The operation has no MCP projection.

`POST /api/articles/note-placement` accepts the same note input and requires `research.write`.
It returns `{slug, kind}` from the shared note reader without writing. The CLI uses this
read-only projection after an explicit put to ask for formatting under the frontmatter slug.
It has no MCP projection and does not change ordinary import answers.

On `next`, `GET /api/articles/{slug}/versions` (MCP `article_versions`, CLI `article versions
<slug>`) requires `research.read` and lists the text an article's writes replaced, newest first
(the time it was archived, then the later id), at most `limits.article-versions` (20): each
version's `id`, `slug`, the first 200 characters of its `summary`, `updatedAt` (when the replaced
text was saved), `createdAt` (when it was archived) and `wordCount`. Creating an article saves no
version; a patch of critique reasons alone saves none. `GET /api/articles/{slug}/versions/{versionId}`
(MCP `article_version`, CLI `article version <slug> <versionId>`) answers one version whole, its
body included. An old slug reads the article it was renamed to; an unknown article is 404
(`article`, `Missing`), an unknown version of a known article 404 (`article`, `Unversioned`).

On `next`, `GET /api/articles/{slug}/review` (MCP `article_review`, CLI `article review <slug>`)
requires `research.read` and answers where the article stands with the review panel: its `badge`
(`state` unreviewed, queued, in-review, passed, majors-open or stopped, a `label`, a `detail`
sentence, the open MAJOR and minor findings, all findings, the runs that raised or closed one, and
the `round` of a run in progress), the review manager's last `outcome` and the time it was written
(`updatedAt`, to the second), the `rounds` of its review history by run and pass (each finding with
its reviewer, severity, kind, place, problem and what became of it), the research `goals` linking it
and the `approvals` about it waiting for a person. It only reads: no review is started. An old slug
reads the article it was renamed to; an unknown article is 404 (`article`, `Missing`); a stored
review ledger that no longer reads is a fault (`review`, `Unreadable`), never an empty history.

On `next`, `POST /api/articles/{slug}/check` (MCP `check_edits`, CLI `article check <slug> --body
'{…}'`) requires `research.read` and checks a draft as the review checks a fixer's answer, writing
nothing. The body is `{edits, body, kind}` with exactly one of `edits` and `body` (else 400, `draft`,
`Undrafted` or `Overdrafted`; a blank `body` counts as none). `edits` (`{op: replace | insertAfter |
insertBefore | delete, anchor, text}`) apply in order to the stored body, an old slug naming the
article it was renamed to; an anchor must occur once, matched exactly or else with its whitespace
normalised; an edit whose anchor is missing or ambiguous, a replace without text, an insert without
text or a text linking to nothing is reported and skipped. Edits to an article not stored are 404
(`article`, `Missing`); a whole `body` may be a new article's. The answer's `kind` is the one asked,
else the stored kind, else `concept`; no check depends on it. The answer is `{slug, kind, body, edits[{index, op,
anchor, text, problem}], problems, fatal, wordsBefore, wordsAfter}`: each problem is `{group: draft,
case, text}` — links to nothing and escaped links, a hand-written Sources cited heading, a
hand-written Not used section or Method note when the article records a filter (or is new), up to
three uncited paragraphs, banned filler, and the formatting errors the draft brings — and `fatal`
says the draft would never be written (an empty body, or a link problem the stored body did not
have). The MCP tool takes the request as its argument `body`, beside `slug`.

On `next`, `GET /api/articles` (MCP `list_articles`, CLI `article list`) requires `research.read`
and lists the compiled articles: `kind` (any case), `title` (a substring of the article's own
title, `%` and `_` taken literally), `text` (full text over the article's title, summary and body
in websearch syntax, or a substring of its title, so an unfinished word still finds a title) and
search's source filter (`q`, `tag`, `author`, `place`, `topic`, `status`, `yearFrom`/`yearTo`,
`from`/`to`, the box), which keeps the articles citing at least one source it selects. With `text`
the rows are ranked by relevance, else ordered by kind; then by title in code point order and by
slug. The answer is `{articles[], kinds[{kind, count}], next, offset, total}`: `total` and `kinds`
count every match, `limit`/`offset` page the rows (the page size is search's), and each row carries
its review `badge` as `review`. The MCP tool's full-text argument is `text`.
`GET /api/articles/{slug}` (MCP `get_article`, CLI `article get <slug>`) requires `research.read`
and answers the article's full view, the slug read in any case and an old slug read as the article
it was renamed to: its `backlinks` are the other articles linking to it, by slug, then the sources
whose notes hold `[[slug]]` or `[[slug|…]]` (`kind` `source`), by citekey; `brief=true` leaves the formatting check and the coverage out; an unknown article
is 404 (`article`, `Missing`). `parts` (`body`, `summary`, `coverage`, `cited`, `backlinks`,
comma-separated) selects the sections of the Markdown answer, in the article's order; a part it does
not know is left out.

On `next`, `POST /api/articles/{slug}/rename` with `{"to": "<new slug>"}` (CLI `article rename
<slug> --body '{"to":"…"}'`, no MCP tool) requires `research.write` and gives an article a new
slug: its versions, links, critique reasons, review ledger and old slugs move with it, every
`[[old]]` in an article's body or summary (and a reason keyed by it) is rewritten, each rewritten
article keeping its replaced text as a version, and the old slug stays an alias. The answer is
`{entity, from, to, rewritten}`. The new slug is trimmed but not lower-cased; a malformed one is
400 (`research`, `Malformed`), a slug another article has (the same slug included) 409
(`article`, `Taken`), an old slug that still names another article 409 (`article`, `Aliased`), an
unknown article 404 (`article`, `Missing`); an old slug renames the article it names.
`DELETE /api/articles/{slug}` (CLI `article delete <slug>`, no MCP tool) requires
`research.write` and deletes the article with its versions, links, old slugs and critique
reasons, answering `{slug, deleted: true}`; an old slug deletes the article it names, other
articles' text and links are left as written, and a second delete is 404 (`article`, `Missing`).
Bookmarks, notes and read marks of a deleted article show it as deleted.

The server's HTTP API, under `<public-url>/api`. The web page, the CLI and the MCP tools all use it.
A request from a trusted network (this computer, by default) needs nothing; one from an authenticated
network needs `Authorization: Bearer <auth.api-key>` for every method, reads included (401 otherwise), except
`GET /api/health`, `GET /api/version` and the web page and its files. A request from a refused network
(`auth.refused-networks`), or from one no list names, is refused (403) whatever it carries, and so is one that carries
`Forwarded`, `X-Forwarded-For`, `X-Forwarded-Host`, `X-Forwarded-Proto`, `X-Real-IP` or `Via` from a peer in no
network of `auth.proxy-networks` (`UndeclaredProxy`; from a peer in one, the client address the proxy reports is
judged as a direct connection from it would be, and a request it reports no usable address for needs the key). Every
request must name
the server by one of its own host names (421 otherwise), and a change sent by another site's page is refused (403).
No `GET` or `HEAD` endpoint is meant to change anything (a check over the compiled routes holds them to it; the ones
that still do are listed in `architecture/get-writes.tsv`). See [Who can reach your server](../how-to/access.md).

From [`modules/api/src/main/scala/com/histmersion/api/Api.scala`](https://github.com/histmersion/histmersion/blob/master/modules/api/src/main/scala/com/histmersion/api/Api.scala) —
the single definition the server interprets and the CLI derives its client from.

On the `next` server, `GET /api/data/credits` requires instance-read permission and returns
`{values: [{name, usedFor, licence, licenceUrl, credit, url, onMap}]}` in configured order.
`licenceUrl` may be null. The matching MCP tool is `data_credits` and the CLI command is
`histmersion data credits`.

On the `next` server, `GET /api/data/storage` requires settings-read permission and returns
`{entries, volumes, problems}` for configured storage locations. The basemap entry includes
bytes, file count, existence, partial-measurement status, archive and cache details, shrink
advice and its volume. Volumes report total and free bytes. Measurements are bounded by
`histmersion.storage.max-entries` and `histmersion.storage.max-millis`; partial counts are
lower bounds. The matching MCP tool is `data_storage` and the CLI command is
`histmersion data storage`. This report currently measures the configured basemap directory.

On the `next` server, `GET /api/mirror` requires settings-read permission and returns
`{files: [{name, record, path}], prune: [path]}`: every file of the Markdown mirror in the
owners' registration order (sources under `sources/`, articles under their kind's directory, the work
lists under `meta/` as `ACQUIRE.md`, `TASKS.md` and `LOG.md`) and
the files of known old citekeys a full export removes. Repeated `only` parameters restrict the
files to those records and empty `prune`. `GET /api/mirror/{name}/{record}` returns one file's
Markdown note, rendered by its owner; an unregistered name answers 404. There is no MCP tool; the
CLI commands are `histmersion export <dir>` and `histmersion mirror note`.

On the `next` server, `GET /api/queue/{list}/export` (`acquire`, `tasks` or `log`) requires
research-read permission and returns the work list as its meta file, `ACQUIRE.md`, `TASKS.md` or
`LOG.md`: headings for the topics, `- [ ]`/`- [x]` items (plain bullets in the log, newest entry
first) and the notes as the file's prose. `POST /api/queue/{list}/import` with `{text, replace?}`
requires research-write permission and reads such a file back: its items and prose blocks replace the
list, or are added to it when `replace` is false; the answer is `{list, items, notes, replaced}`. An
unknown list answers 400 `queue`/`UnknownList`. There is no MCP tool; the CLI reaches the files
through `histmersion export`.

On the `next` server, `GET /api/export/goals` requires research-read permission and returns every
goal as `GOALS.md`: the summary, the tree (sub-goals nested by heading), status, period, regions,
tags, run cap, the parent of a goal in a parent cycle, the notes, the links (articles and sources as
`[[…]]` with their titles or `(not found)`, searches, queue items with their open or done state) and
the approved plan. The same file is the mirror's `meta/GOALS.md` (`GET /api/mirror/meta/GOALS`),
which `histmersion export` writes beside the queue files. It is an export only; nothing reads it
back. A goal's schedules are not rendered yet. There is no MCP tool.

On the `next` server, the goals' own operations read with research-read and write with
research-write permission. `GET /api/goals?status&limit&offset` (`goals`) pages the goals by slug,
`{total, goals, offset, next?}`; an unknown status answers 400 `goal`/`UnknownStatus`.
`GET /api/goals/{slug}` (`goal`) answers `Goal{slug, title, status, notes?, tags, regions,
periodStart?, periodEnd?, parentSlug?, updatedAt, creator, createdAt}` and
`GET /api/goals/{slug}/view` (`goal_view`) adds the sub-goals, the links with the title of what each
names (and a queue item's list), the run cap and the approved plan; a goal's schedules are not
answered yet. `PUT /api/goals/{slug}` (`put_goal`, `{title, status?, notes?, tags?, regions?,
periodStart?, periodEnd?, parentSlug?, createdBy?, via?}`) creates a goal attributed to the request
or replaces one's fields, keeping its creator; `PATCH` (`patch_goal`) changes only the fields it names
(a period bound alone replaces that bound, `budgetUsd` 0 or less clears the run cap).
`DELETE /api/goals/{slug}` (`goal_delete`) answers `{slug, deleted}`;
`POST /api/goals/{slug}/rename` (`goal_rename`, `{to}`) answers `{entity: "goal", from, to,
rewritten}`. `POST /api/goals/{slug}/links` (`goal_links`, `{kind, ref, note?, createdBy?, via?}`)
answers the link; `DELETE /api/goals/{slug}/links?kind&ref` (`goal_unlink`) answers `{removed}`. An
old slug answers and is written as the goal it was renamed to. Refusals: 404 `goal`/`Missing`, 400
`goal`/`Unnamed` (a new slug outside lower-case letters, digits, `_`, `.`, `-`), `goal`/`Orphaned` (an
unknown parent), `period`/`EndsBeforeStart`, 409 `goal`/`Taken`. `goal_delete` and `goal_rename` are
REST and CLI only.

On the `next` server, the work lists' operations read with research-read and write with
research-write permission. `GET /api/queue/{list}?all&goal&job` (`queue_list`, tasks or log) answers
`{list, items, checks, goals}`: the open items by id (`all=true` every item and prose block), with
`goal` the items serving that goal (its own or linked from it, done ones with `all`), with `job` those
a run or job wrote or ticked off, and for each item the goals it belongs to: its own goal first, then
the linked goals by title in byte order, with slug breaking ties. Goal labels and links are read only
for the listed items; goal filtering follows a goal's old slug for its links. `POST /api/queue/{list}`
(`queue_add`, `{text, topic?, status?, reason?, createdAt?, goal?, job?, createdBy?, via?}`) answers the
item; an addition that names no creator is `manual` on its surface, and a log item given no topic
joins today's entry (the UTC date). `PATCH /api/queue/items/{id}` (`queue_patch`, `{status?, text?,
topic?, reason?, goal?, closedBy?, actor?}`) changes an item of any list (done keeps the first
completion time, any other status clears it; an empty topic, reason or goal clears it) and
`DELETE /api/queue/items/{id}` (`queue_delete`) answers the item removed; an acquisition item is
changed by the library under library-write permission. The acquisition list itself is
`GET`/`POST /api/queue/acquire`. Refusals: 404 `queue`/`Missing`, 400 `queue`/`UnknownList`,
`queue`/`AcquisitionList`, `queue`/`UnknownStatus`, `queue`/`UnknownActor`, `queue`/`BlankText`.

The agents' scratch state: `GET /api/agent-state` (`agent_state_list`) lists `[{key, value,
updatedAt}]` by key in byte order; `GET /api/agent-state/{key}` (`agent_state`) answers one entry;
`PUT /api/agent-state/{key}` (`put_agent_state`, `{value}`) stores `value`, a JSON document as text, as
the database normalises it (`{"count": 1}`), and answers the entry; `DELETE /api/agent-state/{key}`
(`delete_agent_state`) answers `{key, deleted}`. Refusals: 404 `agentState`/`Missing`, 400
`agentState`/`NotJson`. Reads need research-read and writes research-write permission.

On the `next` server, `POST /api/seed` with `{dir?, force?}` imports every source note (`*.md`) of a
folder inside the server's corpus folder (`histmersion.corpus.dir`), each with its body (`md_path`) and
the figures beside it, then unifies the unresolved edges; it requires library-write and media-write
permission. `dir` is relative to the corpus folder or an absolute path inside it; absent, the corpus
folder itself. A folder outside it answers 400 `seed`/`Outside`, a missing one 404, an unconfigured
corpus folder 503 `seed`/`Unconfigured`. A note older than its stored source is listed under
`skipped` unless `force` is true; the answer is the note import's `{imported, failed, edgesResolved,
skipped}`. There is no MCP tool; the CLI command is `histmersion seed`.

**Errors.** Every endpoint fails the same way: the body is `{"problems": [{group, case, data, text}, …], "code"?}` —
one or more problems, each with its group and case, its fields (`data`) and its English sentence (`text`) — and the
status is the first problem's group's: 400 invalid input (a request body that is not a document of its format
included), 401 the API key (or an agent's run token) missing or wrong, 403 refused (a policy, another site's change,
a network not accepted or refused, a path outside the directory it is confined to, a feature switched off), 404 not found,
421 a host name the server does not answer to, 409 a conflict (taken, renamed, an old key of another, the wrong
state, referred to), 412 changed since `ifUpdatedAt`, 422 content or a plugin's item refused, 429 an allowance spent
(with `Retry-After` when its end is known), 500 a failure of the server or of a file, 502/504 an upstream failed or did
not answer, 503 busy (a backup, a restore) or a setting missing. A `code` some answers still carry (`not_found`,
`precondition_failed`, `conflict`, `maintenance`, `settings_changed`, `settings_unavailable`, `basemap_busy`) answers
with its own status until it is retired; a refused settings change (`settings_refused`) is a 400.

| method | path | query / body | returns |
|---|---|---|---|
| `GET` | `/api/version` · `/api/health` · `/api/config` | — | build info · db + schema version · the `ui` config block the page reads, plus `keyRequired` (whether this page must send the API key: it was not let in as a trusted network's — never the key) and `baseMapSource` resolved (`local` or `online`, never `auto`: [Working offline](../how-to/offline.md)) |
| `POST` | `/api/config/reload` | — | `ReloadReport{published, generation, applied[], restartOnly[], rebuilt[], plugins[], draining[], errors[], warnings[], file}` — the config file read again and applied in place (see [Reloading the config](configuration.md#reloading-the-config-no-restart)); a failed reload is a 200 whose `errors` say why nothing changed |
| `GET` | `/api/settings?prefix=` | — | `ConfigEdit.Page{file, exists, version, sections[{id, doc, fields[{key, kind, doc, default, value, effective, source, envVar, restart, credential{rule, form, shown}, locked}]}], problems[], restartable, setupDue}` — every setting (or those under `prefix`) as the settings file and the environment have them now; a credential only as set or not and how it is referred to (see [Changing settings](configuration.md#changing-settings-from-settings-or-the-command-line)) |
| `POST` | `/api/settings` | `{changes: [{key, value?}], version?, literalConsent?, reload?}` | `ConfigEdit.Written{file, changed[], unchanged[], backup, version, created, restart[{key, why}], warnings[], reload, restartable}` — the changes written into the settings file in place (a change without `value` takes the setting out), then reloaded; 400 refused (with why), 409 the file changed since `version`, 503 no settings file |
| `POST` | `/api/server/restart` | — | `Restart{accepted, notice}` — the server exits with `server.restart-exit-code` for its LaunchAgent or systemd unit to start it again; 503 where nothing would |
| `GET` | `/api/about` | — | `About{name, build{version, gitCommit, commitDate, dirty}, health, jobs{queued, running, done, failed}, counts{sources, findings, articles, events, places, periods, presets}, lastBackup, lastBackupAgeSeconds, problems[], configFile{path, loaded, unknownKeys}, plugins{spiVersion, plugins[], warnings[], set{digest, jars[], mode, kit, linkedAt}}, storage{measuring, measuredAt, tookMillis, ageSeconds, entries[{key, label, group, path, bytes, files, exists, partial, within, detail, shrink, volume, host}], tables[{name, bytes}], volumes[{id, totalBytes, freeBytes}], backups{count, bytes, newest, keep}, lowFreeBytes, hints[], problems[]}}` — the web UI's About panel and `histmersion about`; a part that cannot be read is a `problems` line, never an error. `storage` is the last background measurement (`storage.*` settings; `measuring` while one runs): an entry `within` another is counted there, not again |
| `GET` | `/api/sources` | the **filter params** (below) | `SearchResult{total, hits[{source, matched[], why[]}], offset, next?}` — the source is the unit; `next` is the offset of the next page (absent on the last) |
| `GET` | `/api/facets` | `field`, `prefix` + filter params | `[{value, count}]` (distinct sources, case-folded) |
| `GET` | `/api/findings` | filter params (+ legacy `region`), `limit`, `offset` | `[GeoHit]` — the map layer; antimeridian bbox split server-side |
| `GET` | `/api/findings/page` | as `/api/findings` | `GeoHitPage{total, hits[GeoHit], offset, next?}` — one page of the same findings with the paging fields: what MCP `geo_when` and `histmersion geo-when` print |
| `GET` | `/api/aggregate` | `by=time\|region\|time,region\|region,time`, `unit=sources\|findings\|starts`, `depth`, `asOf`, `samples` + filter params | `TimeHistogram{from, to, bucket, buckets[], by, unit, total, depth, asOf, tree[]}` — `buckets` is the flat strip (`by=time`), `tree` the §1.6 nested `Bucket{label, key, kind, start, end, placeId, count, overlap, contested, children[], samples[]}` forest |
| `GET` | `/api/sources/{citekey}` | `body` (default `true`; `false` omits `ocrMarkdown`) | `SourceWithFindings` (404 if unknown) |
| `GET` | `/api/sources/{citekey}/articles` | — | `[Backlink{kind, id, title}]` — the compiled articles that CITE this source, by title (404 if the citekey is unknown, 400 if it is not citekey-shaped; a former citekey names its source); needs `research.read` |
| `GET` | `/api/resolve/{id}` | — | `Resolution{id, source?, article?}` — a source (its citekey, or a former one) first, else an article (its slug, or a former one), else neither; needs `research.read` |
| `PUT` | `/api/sources/{citekey}` | `SourcePut` body; `strict` | full create/replace; `SourceWithFindings{…, formatting[]}` |
| `PATCH` | `/api/sources/{citekey}` | `SourcePatch` body (`ifUpdatedAt`); `strict` | selective merge; 404 / 412 / 400; the answer's `formatting[]` lists the summary's and notes' formatting problems, and `strict=true` refuses (400) a patch whose summary/notes have an error |
| `GET` | `/api/sources/{citekey}/lint` | — | `FormatReport{subject, issues[FormatIssue{rule, severity, field, line, column, excerpt, message, fix}], fixed[]}` — the summary's and notes' formatting problems |
| `POST` | `/api/sources/{citekey}/lint/fix` | — | apply the wording-safe repairs (one patch, guarded by the `updatedAt` just read) and report what is left |
| `GET` | `/api/sources/{citekey}/export` | — | the note as text (frontmatter + notes); outgoing edges that `superseded_by`, a `refutes_`/`challenges_`/`updates_`/`supersedes_<citekey>` topic or a `[[citekey]]` link do not already give are listed under `relations:` (`- kind: refutes` / `to: <citekey>`), which an import reads back, so export then `seed --force` keeps every edge |
| `POST` | `/api/sources/{citekey}/rename` | `{"newCitekey": …}` | `SourceRenamed{oldCitekey, newCitekey, source, counts{findings, articles[], sources[], links, columns[], edgesPromoted}, calibreId}` — one transaction; the old citekey becomes an alias (reads and writes naming it go to the new one); 409 when the new key is taken (or an old key of another source), 400 when it is not link-shaped, 404 when the old one is unknown |
| `POST` | `/api/sources/{citekey}/delete` | `{"apply": false}` | `SourceDeletion{citekey, title, applied, blockers[{kind, id, title}], counts[{part, rows}], aliases[], edgesIn[], coverage[], files[], filesFailed[], mentions[], calibreId, logEntry}` — a **dry run** unless `apply`; applied, one transaction: other sources' edges to it are parked (not lost), its old citekeys go, a tombstone keeps a bundle merge from bringing it back, the log queue records it, and the stored original is removed after the commit. 400 while an article cites it (`[[ck]]`, an old citekey or a short form), an event is sourced to it or a job is still writing it — there is no override. Calibre is never touched; `calibreId` is the record's stored link — `histmersion delete` looks it up in the host's library (read-only) and says whether the entry is still there. Not an MCP tool (a person's decision, like deleting an article) |
| `GET` | `/api/source-aliases` | — | `[{alias, citekey}]` — every old citekey and the source it names now |
| `GET` · `PUT` | `/api/instance` | `PUT`: `{"label": …}` | `InstanceInfo{id, label, createdAt}` — this collection's identity (see [Portable bundles](../how-to/backup-and-bundles.md#portable-bundles)) |
| `GET` | `/api/bundle` | `since` (an ISO-8601 moment) | the `.hmx` bundle, streamed (`Content-Disposition` names it) |
| `POST` | `/api/bundle/verify` | the `.hmx` file as the body | `BundleVerifyResult{ok, manifest, blobsChecked, problems[]}` |
| `POST` | `/api/bundle/import` | `dryRun`; the `.hmx` file as the body | `BundleImportResult{bundleId, from, dryRun, applied, counts[], blobs, problems[], conflicts[], notes[], mergeId, issues[], planHash}` — planned with no resolutions |
| `POST` | `/api/bundle/upload` | the `.hmx` file as the body | `BundleUpload{sha256, bytes, manifest, problems[]}` — kept server-side under its sha256 |
| `POST` | `/api/merge/plan` | `MergePlanRequest{bundle: <sha256>, resolutions{resolve[{issue, decision}], policy{editions}}}` | `MergePlan{matches, sources[], issues[], info[], problems[], resolutionErrors[], planHash}` — read-only; also MCP `merge_plan` |
| `POST` | `/api/merge/import` | `MergeImportRequest{bundle, resolutions, dryRun}` | `BundleImportResult` — refused while an issue is open or a decision needs `merge apply` |
| `POST` | `/api/merge/apply` | `MergeApplyRequest{bundle, planHash, resolutions}` (a `file:` decision carries its `text`) | `MergeApplyJob{job, state (running · done · failed), bundle, planHash, elapsedMs, result: MergeApplyResult{applied, mergeId, backup, counts[], tally, reviews[], logEntry, replanChanges, problems[], issues[]}, error}` — a background job (its backup first): the request waits `merge.apply-wait-seconds`; refused (nothing written, no backup) while an issue is open or when the plan is not `planHash`; not an MCP tool |
| `GET` | `/api/merge/apply/{job}` | — | `MergeApplyJob` — where an apply is: `running`, `done` (its report), `failed`, or `interrupted` by a restart (a `jobs` row, so it answers across restarts; 404 for an unknown job) |
| `GET` · `PUT` | `/api/merge/sessions/{bundle}` | `PUT`: `MergeResolutions` | `MergeSession{bundle, resolutions, updatedAt}` — the `/merge` screen's decisions so far for an uploaded bundle, kept server-side (dropped by a successful apply) |
| `POST` | `/api/merge/resolutions` | a resolution file (YAML) as the body | `MergeResolutions` — the file read (every bad line reported at once); writes nothing |
| `GET` | `/api/merges` | `limit` | `[MergeInfo{id, bundleId, bundleSha256, from, appliedAt, planHash, backup, ledgerRows, redirects}]` — newest first; also MCP `merges` |
| `GET` | `/api/merges/ledger` | `uid` (a uid or a citekey), `merge`, `limit` | `MergeLedger{query, entries[LedgerRow{foreignUid, kind, mergeId, foreignRev, localUid, label, localRevAfter, decision, recordedAt}], redirects[]}` |
| `GET` | `/api/merges/{id}` | an id or its first characters | `MergeDetail{merge, applied, imported, resolutions, remembered[]}` (404 if unknown) |
| `POST` | `/api/articles/{slug}/rename` · `/api/events/{id}/rename` · `/api/goals/{slug}/rename` · `/api/places/{id}/rename` | `{"to": …}` | `LabelRenamed{entity, from, to, rewritten[]}` — the old label stays an alias: reads AND writes follow it (a put, patch, delete or rename naming it goes to the record under its new label, and the answer names that label; an attestation or asset link targeting it is stored against the new one), and a `place=<old id>` filter matches the place it names now |
| `POST` | `/api/sources/import` | `{citekey?, text, mtime?, force?}` | seed ONE note from raw text (host-side `seed`) |
| `GET` | `/api/citekeys` | — | every citekey, sorted |
| `GET` | `/api/neighbors/{citekey}` | — | `[NeighborRow]` |
| `POST` | `/api/seed` | `{dir, force}` | imports a **server-side** directory; rows newer than the file are skipped unless `force` |
| `POST` | `/api/edges/resolve` | — | promote unresolved edges whose target now resolves (exactly or by unique short form) to a stored source |
| `POST` | `/api/reindex` | `after`, `limit` | one resumable slice of the FTS chunk rebuild |
| `POST` | `/api/ingest` | `citekey`, `filename?`, `quality?`, `force?`, `title?`, `author*`, `year?`, `doi?`, `acquireItem?` + the document as the **raw body** | **202** `IngestAccepted{jobId, citekey, status, sha256}`; **409** when the same bytes are already stored under another citekey (unless `force`); **409** when `acquireItem` is not an open acquisition item (**404** when there is no such item). With `acquireItem`, the OCR job ticks that item off (`ingested as [[citekey]]`) when it succeeds and leaves it open when it fails. Without it, the job (of every import: an upload, `ingest <doi>`, `archive import`, `calibre import`) closes the open acquisition items that name the source's DOI — any case, resolver prefix or trailing punctuation — the same way, and lists items whose text resembles the title and first author (`acquire.defaults.title-match-at`) in its `progress` as possible matches, never closing them; a re-OCR matches nothing |
| `POST` | `/api/sources/{citekey}/reocr` | `quality` | 202 + a job; converts the spooled original again |
| `GET` · `POST` | `/api/bookmarks` | `kind`, `q`, `limit` · `BookmarkNew{target, label?, title?}` | `[Bookmark]` · `Bookmark{id, target{kind, id?, lat?, lon?, zoom?, from?, to?, view?}, title, label?, createdAt, updatedAt}` — the person's bookmarks, newest first: an item (`kind` `source`\|`article`\|`event`\|`place`\|`picture`\|`goal` with its `id`), a place on the map (`point`: `lat`, `lon`, optionally `from`..`to`), a saved view of Explore (`view`: the address's state after `#`, with the map's `lat`, `lon`, `zoom`) or a `period` (`from`..`to`). `title` = what the item is called now (renames followed), else the name it had when it was bookmarked. An item is bookmarked once: posting it again answers its bookmark (renamed when `label` is given). `q` = words the label or title holds; `limit` 200 (at most 1000) |
| `PATCH` · `DELETE` | `/api/bookmarks/{id}` | `BookmarkEdit{label?}` · — | `Bookmark` — renamed · removed (answered as it was; kept in the database as a tombstone); 404 for none |
| `GET` · `POST` | `/api/notes` | `kind`, `id` (the item's key), `q`, `limit` · `NoteNew{target, text, title?}` | `[Note]` · `Note{id, target, text, title, createdAt, updatedAt}` — the person's notes (Markdown), last changed first, each with the item or the place on the map it was left on (a view or a period holds none) |
| `GET` · `PATCH` · `DELETE` | `/api/notes/{id}` | — · `NoteEdit{text, ifUpdatedAt?}` · — | `Note` — one note · its text changed (412 when it changed since `ifUpdatedAt`, the `updatedAt` the writer saw) · removed (a tombstone); 404 for none |
| `GET` · `PUT` | `/api/reading` | `kind`, `show` (`read` default \| `opened` \| `all`), `limit` · `ReadMarkSet{kind, id, read, title?}` | `[ReadMark]` · `ReadMark{kind, id, title, read, readAt?, openedAt?}` — sources and articles the person marked read (only by saying so: opening one marks nothing), or opened; `PUT` marks one read or not read yet |
| `POST` | `/api/reading/opened` | `ReadOpened{kind, id, title?}` | `ReadMark` — the person opened a source or an article now (Library's "Recently opened") |
| `GET` | `/api/reading/unread` | `kind` (`source` default \| `article`), `limit`, `offset` | `UnreadPage{rows[{kind, id, title, authors[], year?, status?, periodStart?, periodEnd?}], total, offset}` — what is not marked read, by title, a page at a time |
| `POST` | `/api/ui/seen/{board}` | `{at?}` (an ISO instant; none = now) | `Counters{boards[{key, seen?}]}` — the web page marks a board's window (`goals`, `tasks`, `approvals`, `acquire`, `log`) read; a mark only moves forward, an earlier `at` changes nothing; an unknown board is a 400. Web only: no MCP tool, no command |
| `GET` | `/api/jobs/{id}` · `/api/jobs` | `status`, `kind`, `since`, `until`, `subject`, `limit`, `before`, `upTo` | `JobInfo` / `[JobInfo]` — `queued\|running\|done\|failed` (an agent run's `paused\|waiting\|cancelled` too) — newest first (`created_at`, then id); **filtered on the server** ([list filters](#list-filters)): `status` and `kind` match any of their values (repeat the parameter or comma-separate: `kind=ingest,reocr`), `since` / `until` bound the start (`2026-10-01`, an ISO instant, or `7d` / `12h` / `30m` ago; `until` a date includes that day), `subject` = text in what the job is about (its citekey, an agent run's target or pipeline, its stored detail) or the start of its id; an unknown state, or a date that cannot be read, is a 400. **Paged by keyset**: `before=<id>` = the next older page after that row, `upTo=<id>` = every row down to and including it; the body stays an array and the headers carry `X-Total-Count` (rows matching the filters), `X-Next-Before` (the cursor of the next older page, absent on the last), `X-State-Counts` (`done=12,failed=3`: every state's count, over the other filters but not the state filter) and `X-Facet-Counts` (`kind=ingest=507,kind=reocr=8`: each kind's count, over the other filters but not the kind filter) |
| `GET` | `/api/sources/{citekey}/assets` | — | `[AssetInfo{name, mime, bytes, sha256, width, height}]` |
| `POST` | `/api/sources/{citekey}/assets` | `[AssetInput{name, mime, base64, …}]` | add figures to an existing source (host-side `seed`) |
| `GET` | `/source/{citekey}/assets/{name}` | — | the figure's bytes, with its `Content-Type` and `Cache-Control: public, max-age=31536000, immutable` |
| `GET` | `/api/media-geo` | `kind`, `from`, `to`, `limit`, `provider` (`source` = a source's figures, `wikimedia-commons`, `met-museum`, `cleveland-museum`, `art-institute-chicago`, `library-of-congress`), `license` (an SPDX id, `public-domain`, `none`) | `[MediaGeoHit{citekey?, assetName, kind, lat, lon, periodStart, periodEnd, caption, uid, provider?, license?, credit?, thumbUrl?}]` — the map's media layer |
| `GET` | `/api/media` | `provider`, `license`, `place`, `event`, `q`, `limit`, `offset` | `MediaList{total, items[MediaItem], offset, next?}` — stored pictures, source figures and providers' alike, newest first, each with its licence, credit, author, page, original URL, retrieval time and the places/events it shows |
| `GET` | `/api/media/facets` | — | `MediaFacets{providers[], licences[]}` — pictures per provider and per licence (`none` = no licence): the media layer's filter menus |
| `GET` | `/api/media/providers` | — | `[MediaProviderInfo{name, title, over, description, plugin, builtin, licences}]` — what `media import` can run on this server: the media collections its plugins registered, the built-in ones first (a plugin's with the `media.collections` allowlist the server judges it by). REST only, like the import (no MCP tool: an import is an operator's decision) |
| `GET` | `/api/media/{uid}` | — | `MediaItem` (404 if unknown) |
| `POST` | `/api/media/import` | `MediaImportRequest{provider: "wikidata", dryRun = true, limit?, place?, event?, refresh}` — `provider` one of `wikidata`, `depicts` (Commons files depicting events: P180, P1299), `met`, `cleveland`, `aic` (museum objects, CC0 only, tied to a place by find-spot and dates), `loc` (public-domain historical maps), `pleiades`, `opencontext`, or a plugin's collection (`/api/media/providers`; an unknown name or one whose plugin is switched off is a `400` saying so); see [docs/media-providers.md](https://github.com/histmersion/histmersion/blob/master/docs/media-providers.md) | `MediaImportReport{targets, items, statements, files, byLicence[], byRole[], rejected[], stored, updated, linked, categories, revoked[], failed[], samples[{targetType, targetId, targetLabel, key, title, license, basis, url}]}` — `samples`: a collection's (or the depictions') matches with the reason each is tied to its place, for a person to judge. For `wikidata`: asks Wikidata about the places that hold findings (most first) and the events with a Wikidata item, not asked yet unless `refresh`, and reads each file's licence and author from Commons; a dry run (the default) stores nothing. A real run here is ONE `place` or `event` (over many: `400`, use the job below). One import at a time |
| `POST` | `/api/media/import/job` | `MediaImportRequest{dryRun: false, limit?, place?, event?, refresh}` | `202 JobInfo` — the import as a job (`histmersion jobs`): the places on the map (those holding findings) ONE per Wikidata item, sites first, then by sources citing and findings, `media.import-batch` items at a time, each batch recorded before the next so a stopped job resumes; `limit` caps the whole job (none = every one not asked yet). Its progress is `n/total asked · batch k · stored · linked · failed`; a picture that cannot be fetched or stored is counted in the summary, not fatal; the summary ends with how many are still not asked |
| `POST` | `/api/media/covers` | `MediaCoversRequest{dryRun = true, limit?, citekey?, refresh, covers = true, illustrations = true, isbn?}` | `MediaCoversReport{dryRun, sources, covers, illustrations, lines[{citekey, role, provider, detail}], skipped[], failed[]}` — a dry run (from the database alone), or one `citekey` done at once: an Open Library cover by the record's ISBN/OCLC (or `isbn`), and an illustration chosen among the source's own figures (the largest on its early pages; never a logo, a masthead strip, a running header or a page scan) |
| `POST` | `/api/media/covers/job` | `MediaCoversRequest` | `202 JobInfo` — the same over every source, as a job |
| `PUT` | `/api/media/sources/{citekey}/cover` | `provider=calibre`, `key` (the Calibre id), `mime`; the image as the body | `MediaItem` — a cover the CLI read from the local Calibre library, stored as the source's cover (provider `calibre`, no reuse licence: shown locally, never in a bundle) |
| `POST` | `/api/media/fill-licences` | `apply` | `FigureLicenceFill{candidates, updated, applied, bySource[]}` — source figures with no licence take their source's (`sources.license`); without `apply` the count only |
| `GET` | `/media/{uid}/thumb` · `/media/{uid}/file` | — | a picture's stored thumbnail / rendition from the database, with its `Content-Type` and `Cache-Control: public, max-age=86400` — the cards never reach the provider (a source's figure or cover without a thumbnail is served as itself) |
| `GET` | `/api/articles` | filter params + `kind`, `text` | `ArticleList{total, articles[], kinds[{kind, count}], next, offset}` — the compiled wiki: the articles CITING at least one source the filter selects (every article when it selects nothing); `title` is the article's own title, `text` FTS over the article's title/summary/body; `limit`/`offset` page the articles; `kinds` counts every match by kind; each row carries its `review` badge (see `/api/articles/{slug}/review`) |
| `GET` | `/api/events` | filter params + `text`, `kind` (a kind or `natural` · `human`), `historicity`, `placeId`, `tier` (`attested` · `catalogue`), `context` (also the catalogue events of the period, whatever the sources), `area` (`minLon,minLat,maxLon,maxLat`, the event's anchor) | `EventList{total, events[], offset, next?}` — the events whose source (its own, or one attesting it) the filter selects (its period aside), whose OWN span overlaps `from`/`to`; `title` is the label, `text` a label/description substring, `placeId` the event's own place; each `EventSummary` carries `scale` (`local` · `regional`) and `scaleStated` (false: derived from the kind, the event's own geometry, the place's kind, a parent), and `precision` (`precise` · `approximate` · `imprecise` · `undated`, `core.EventPrecision`) with the catalogue's stated `central` year, `plusMinus` and `datingMethod` — an imprecise event is listed here, never drawn on the map |
| `GET` | `/api/events/geo` | the same params | `EventGeoList{events[{id, label, kind, scale, historicity, timeSpan, lat, lon, anchor, placeId, placeLabel, parentId, outline, tier, size, precision, dating}], unplaced, imprecise}` — the map's events layer (#1449: `tier` attested · catalogue, `size` the catalogue's VEI or magnitude) and playback feed (#1440): those events with a position — the event's own point or area, else its place's (an area by its point-on-surface; `anchor`: `event` · `place`) — a REGIONAL one with an area carrying its outline as GeoJSON simplified to `ui.events.outline-tolerance-deg`, at most `ui.events.map-limit`; `unplaced` counts the rest. Only DATED events precise enough to stand at a year: one dated ± more than 500 years (V088's `events.uncertainty`: the stated ±, or half the widest uncertain window) is left out and counted in `imprecise`; an `approximate` one (± 50–500) is drawn faded. A web feed like `/api/places/geo`: no MCP tool |
| `POST` | `/api/events/import` | `EventImportRequest{provider: gvp·noaa·wikidata·a plugin's catalogue, dryRun = true, limit?, bbox?, from?, to?, minVei?, minMagnitude?, refresh}` | `202 JobInfo` — read a catalogue as a job (#1449): a dry run stores nothing and leaves `EventImportReport{records, kept, created, merged, matched, byKind[], skipped[], parts, pending, licence, citation}` on the job (`detail.eventImport`); a real run merges each part with the events there (one event per thing: same catalogue key, Wikidata item, or kind + overlapping time + `events.merge-km` — never two records of one catalogue; a compiled event is matched, never overwritten; an import's own event is refreshed from its own record, the corrections by hand kept — `corrections{kept, retired, conflicts}` in the report) and records the part, so a stopped import resumes. Each record keeps the catalogue's stated year, ± and dating method and its own record as read (`raw`); its span is held before the present and, for the GVP, after `events.gvp.floor-year` (a plugin's catalogue: after its own `floorYear`, and a record stating only a year ± is dated `year ± n`, as the GVP's are) |
| `POST` | `/api/events/rederive` | `EventRederiveRequest{provider?, dryRun}` | `202 JobInfo` — compute the stored records' dating again from what `event_catalogue.record` keeps, with NO network (a record stored before V088 is read back from its span, its method from its description), and refresh the events the catalogues created, corrections kept (a plugin catalogue's records are dated exactly as its import dated them, so an import followed by a rederive changes nothing); leaves `EventRederiveReport{records, changed, fromRaw, updated, before[], after[], offMap, examples[], corrections}` on the job (`detail.eventRederive`). REST and CLI only: a bulk rewrite is an operator's step, as the import |
| `GET` | `/api/events/corrections` | `status` (`active` · `agreed` · `conflict`; default all but `agreed`), `event`, `limit`, `offset` | `CorrectionList{total, corrections[{id, targetKind, targetId, field, value, upstreamValue, status, upstream, upstreamNow, label}]}` — the fields of catalogue events corrected by hand (V088), conflicts first; also MCP `event_corrections`, `histmersion events corrections` |
| `GET` | `/api/events/catalogues` | — | `[CatalogueProvider{id, title, licence, citation, home}]` — the registered catalogues, including GVP, NOAA and Wikidata; requires `catalogue.read`. The same listing is available as `events catalogues` and the `event_catalogues` MCP tool. |
| `GET` | `/api/events/leads` | as `/api/events` (`tier` defaults to `catalogue`, `context` to true) | `EventLeadList{total, leads[{eventId, label, kind, tier, years, text, actions[{kind, label, command, query?}], findingsNear, candidates}]}` — catalogue events no source discusses, largest first |
| `POST` | `/api/events/candidates` | `EventCandidatesRequest{all, event?, limit?}` | `202 JobInfo` — compute the proposed links of the events not checked yet (or all) |
| `GET` · `POST` | `/api/events/{id}/links` | POST: `EventLinksRequest{recompute, confirm[], reject[]}` | `EventLinkList{eventId, label, candidates[{citekey, score, status, findings[], passages[{start, end, quote, name}], reasons[]}]}` / `EventLinksResult{links, attested[], refused[], rejected[]}` — a confirmation writes an attestation only from a passage of the source's body that names the event |
| `POST` | `/api/site-types/refine` | `RefineBody{dryRun?, refresh?, limit?}` | `{pending, job, applied}` — queue refinement of Wikidata sites with a finding or picture through the guarded Wikidata plugin. Omitted flags mean false. Dry runs count pending sites without HTTP or writes; refresh includes previously checked sites; a positive limit bounds applied records. Read completion through `/api/jobs/{id}`. |
| `GET` | `/api/events/{id}` | — | `EventDetail{event, geometry, parent, children[], datings[], edges[], participants[], wikidata?, media[], tier, names[], catalogue[], sources[], findings[], articles[], candidates[], leads[], corrections[]}` — the card's context (#1449): the catalogues listing it with licence and citation, the sources attesting it, the findings near it, the articles citing its sources, the sources possibly discussing it (unconfirmed) and its leads; (404 if unknown; an old id answers as the event it was renamed to) — `media` is the event's pictures (`MediaThumb{uid, role, url, credit, license, licenseUrl, sourceUrl, width, height}`) |
| `PUT` | `/api/events/{id}` | `EventPut` body (`scale`: `local` · `regional`, absent = derived; `geometry`: a GeoJSON geometry as text, e.g. `{"type":"Point","coordinates":[lon,lat]}`) | full create/replace; a `scale` that is none, or a `geometry` that is not a GeoJSON geometry PostGIS reads (WKT, a Feature, bad coordinates), is a 400 naming the problem |
| `PATCH` | `/api/events/{id}` | `EventPatch` body (`scale`: `local` · `regional` · `auto` = clear; `wikidata`: `Q…`, `""` = clear; `geometry`: GeoJSON as for `PUT`, `""` = clear) | selective; also MCP `patch_event` and `histmersion events patch`. On an event a catalogue import created, each changed field (label, kind, timeSpan, historicity, description, geometry) is recorded as a correction (V088) and kept across re-imports: retired once the catalogue says the same, flagged `conflict` when it changes to something else. A `timeSpan` set by hand drops the catalogue's stated year and ± |
| `GET` | `/api/articles/{slug}` | `brief`, `parts` | `ArticleView{article, backlinks[], sourcesCited[], formatting[], coverage?}` (404 if unknown) — `formatting` lists what in the body and summary will not display as written; `coverage` is present when the article records a filter; `brief=true` leaves both out (the link preview's read) |
| `GET` | `/api/articles/{slug}/coverage` | — | `Coverage{slug, filter, filterLine, total, checked, cited[], notUsed[{source, reason?}], citedOutside[], statuses[], edges[], searches[], reasons[], drift[], eventLeads[], critiques[{src, kinds, dst, state, reason?, reasonBy?}]}` — the recorded filter against the live corpus (at most `limits.coverage-sources` of its sources read, in citekey order; the counts are exact), from which every surface renders the generated Not used list and `_Method_` note; `critiques` is the critique checklist; an old slug names the renamed article; 404 when the article is unknown or records no filter; needs `research.read` |
| `GET` | `/api/articles/{slug}/review` | — | `ArticleReviewView{slug, badge, outcome?, updatedAt?, rounds[{run, runNumber, round, startedAt?, findings[{id, reviewer, severity, kind, where, problem, fix, quote, outcome, note, closedBy?, closedRound?, closedRunNumber?, reopened, deferred}]}], goals[{slug, title, status}], approvals[{id, kind}]}` — where the article stands with the review panel (`badge.state`: `unreviewed` · `queued` · `in-review` · `passed` · `majors-open` · `stopped`, with `label` and the `detail` its tooltip shows), every finding of its review ledger in run order, the goals linking it and the approvals about it waiting for a person; 404 if unknown. Each `GET /api/articles` row carries the same `review` badge |
| `PUT` | `/api/articles/{slug}` | `ArticlePut` body; `strict` | full create/replace; answers the `ArticleView` (formatting included); `strict=true` refuses (400) a body/summary with a formatting error |
| `PATCH` | `/api/articles/{slug}` | `ArticlePatch` body (`append`, `ifUpdatedAt`, `filter`, `reasons`); `strict` | selective merge; 404 / 412 / 400; `strict=true` judges the article as patched |
| `GET` | `/api/articles/{slug}/lint` | — | `FormatReport` of the body and summary (see [Formatting lint](formatting-lint.md)) |
| `POST` | `/api/articles/{slug}/lint/fix` | — | apply the wording-safe repairs as one guarded patch (the old body stays a version) and report what is left |
| `DELETE` | `/api/articles/{slug}` | — | drops the article and its links |
| `GET` | `/api/articles/{slug}/export` | — | the note as text (`wiki/<kind>/<slug>.md`): the filter and reasons in the frontmatter, the generated sections after the body between markers an import drops |
| `POST` | `/api/articles/import` | `{text, slug?, kind?, mtime?, force?}` | import ONE article note from raw text (host-side `seed`) |
| `POST` | `/api/articles/note-placement` | `{text, slug?, kind?, mtime?, force?, strict?}` | read a note's slug and kind without writing |
| `GET` | `/api/article-slugs` | — | every slug, sorted |
| `GET` | `/api/lint` | `rule`* (repeatable) | `LintReport{rules[{rule, description, count, items[{citekey, detail}]}]}`; unknown rule → 400 |
| `POST` | `/api/lint/fix` | `rule`* (repeatable) | the safe repairs (resolve short edge targets, reindex stale chunks), bounded per call — loop while `remaining > 0`; a named gazetteer rule applies its repair too (`place-imported-point-area` bounded per call as well — loop while `pointAreasRemaining > 0`) |
| `POST` | `/api/lint/markdown` | `FormatCheck{text, field = body\|summary\|notes, fix}` | `FormatReport` for Markdown not stored yet; with `fix`, `text` is the repaired text |
| `GET` | `/api/queue/{list}` | `all` | `QueueListing{list, items, checks}` — open items of `acquire`\|`tasks`\|`log` (`all=true` adds done items and the file's prose blocks); on `acquire`, `checks[{item, checkedAt, outcome, reason, checks}]` = each item's last legal re-check (`closed`\|`fetched`\|`no-copy`\|`failed`) |
| `POST` | `/api/queue/{list}` | `{text, topic?, status?, createdAt?, createdBy?{plugin, workflow, agentDefinition?, provider?, model?}, via?}` | append one item. Its `creator` is `createdBy` when given (plugin and workflow both; the agent's three names all or none — else a 400), otherwise the person through `via` (`cli` · `web` · `rest`, the default); its `actor` follows (`person` for a person's item, `agents` for a workflow's). Every item answers with `creator{kind, surface?, plugin?, workflow?, agent?, agentDefinition?, provider?, model?, job?, unreadable?}` and `actor` |
| `PATCH` | `/api/queue/items/{id}` | `{status?, text?, topic?, reason?, actor?}` | selective edit; `status=done` stamps `done_at`; a blank `topic`/`reason` clears it, a blank `text` is a 400; `actor` (`person` · `agents`) hands a task to the agents or takes it back; 404 if unknown |
| `DELETE` | `/api/queue/items/{id}` | — | remove one item, returning it |
| `GET` | `/api/research/state` | `who` (`owner` · `agents`), `goal`, `kind` (`decision` · `acquisition` · `task` · `run`) | `State{totals{owner, agents}, items}`: every open decision, acquisition, task and paused run with who acts next. An acquisition carries its verdict (`Unchecked` · `Converting` · `Retrying` for the agents; `Stuck` · `ManualDownload` · `Borrow` · `NoFreeCopy` · `NoIdentifier` for the owner), last check and tries; a decision its approval and whether the autopilot decides it; a task its actor and creator; a paused run its cause and resume time. The totals count both sides of the kind asked for; an unknown `who` or `kind` is a 400 |
| `GET` | `/api/research/state/acquisitions/{id}` | — | `History{item, text, verdict, attempts[{at, trigger, generation, outcome, answers[{fetcher, said, why}], oa?}]}`: one open acquisition item's kept attempts, newest first, with what each provider answered; 404 if it is not an open acquisition item |
| `GET` | `/api/queue/{list}/export` | — | the list rendered as its `meta/<FILE>.md` |
| `POST` | `/api/queue/{list}/import` | `{text, replace=true}` | parse a `meta/*.md` back into rows (idempotent) |
| `POST` | `/api/queue/acquire/recheck` | `RecheckRequest{dryRun?, limit?, id?, by?, all?}` | `RecheckResult{dryRun, open, withDoi, due, allowance, closed, fetched, noCopy, failed, rows[{item, doi, action, detail, citekey}], note, job?}` — the acquisition list's legal re-check now: the open items the corpus holds with their text are closed; a few due ones (never checked, checked `acquire.recheck.every-days` ago, or under another fetcher generation) are tried through the legal chain only, into the metadata-only source when there is one; `limit` = at most this many tried (the day's cap and the shared allowance still hold), `id` = that item alone, due or not. `dryRun` lists what it would close and try and asks no fetcher. `all` = every open item that names a DOI, due or not, past `per-pass`, `per-day` and the shared allowance (not with `id` or `limit`). A pass of more than one item (not `id`, not a dry run) answers at once with `job` = a `JobInfo` of kind `acquire_recheck` (`detail.recheck{all, upTo, since, by, resumes?}`) and runs on: each check recorded as it goes, progress `120/453 items · 3 closed · 9 fetched · 98 no legal copy · 10 failed (…)` in `progress` (`GET /api/jobs/{id}`). One at a time: another while it runs → 409 naming it. A job stopped by a restart (`interrupted`) or the drain is resumed by the managers' tick (or by `all` again), skipping the items checked since it first started. Refused (a `note`) while the autopilot drains |
| `GET` | `/api/export/goals` | — | every research goal as `meta/GOALS.md`: the tree (sub-goals nested), status, period/regions/tags, notes, links (articles and sources as `[[…]]`, searches, queue items with their done/open state), schedules and approved plan. Written by `queue export` / `export` beside the queue files; export only, `queue import` ignores it |
| `GET` | `/acquire` · `/tasks` · `/log` | — | the web UI, which moves on to that list's page (`/research/acquire`, `/research/backlog`, `/research/activity/worklog`); the web UI's own pages (`/explore`, `/library…`, `/research…`, `/settings…`, `/place/<id>`, `/event/<id>`, `/run/<id>`, `/manager/<id>`, `/job/<id>`) are served the same page. Acquire and tasks items can be added, edited, deleted and ticked off there; an acquisition item can be fulfilled by **Upload…** (the upload form, filled in from the item; the upload form can also pick an item itself) or **Link existing source…**. Either ticks it off as `ingested as [[citekey]]`: a link at once, an upload when its OCR job succeeds. The worklog, newest date first, is added to only. Every change needs the API key when one is set |
| `POST` | `/api/query` | `{sql}` | `QueryResult{columns, rows, rowCount, truncated, elapsedMs}`; a write is a 400 carrying Postgres's refusal, more than one statement a 403 |
| `GET` | `/api/schema/tables` | — | the live `information_schema` shape (tables, views, columns) |
| `GET` | `/api/agents/models` | — | `ModelsInfo` — each step role's chain, the model its next call would use, every allowance's use per window and when it frees (no call is made, no plan pool read: each pool as last recorded) |
| `PUT` · `DELETE` | `/api/agents/models/{role}` | `{models: ["provider:model", …]}` (PUT) | `RoleChain` — the role's chain saved over `agents.roles.<role>` (works with agents off); DELETE goes back to config |
| `PUT` | `/api/agents/allowances` | `{target, limits: ["500k tokens/5h", "5 usd/day", …], reservePct?}` | `AllowanceStatus{target, source, limits, reservePct, readable}` — one model's (`provider:model`) or provider's (`provider:*`) allowance, saved over `agents.allowances`; a limit that does not read is a 400 and nothing is saved |
| `DELETE` | `/api/agents/allowances` | `target` | `{target, reset: Removed\|Unchanged}` — config's allowance (if any) applies again |
| `POST` | `/api/agents/generate` | `{runtimes?: [claude-code\|codex\|opencode], out?}` | `GenerateResult{dir, runtimes, files, written, removed, definitions}` — writes the per-runtime agent trees ([design](https://github.com/histmersion/histmersion/blob/master/docs/research-agent-runtimes.md#22-the-generator)) on the SERVER's disk: under the runtimes directory, or `out`. Works with agents off |
| `GET` | `/api/agents/quota` | — | `QuotaInfo{plans[], fallthrough[]}` — each subscription pool's windows (used, left, floor, reset, reading age and source), hold, verdict; the metered allowances; the roles whose chain may fall from a plan to a paid key. Every pool as last recorded: no reading is taken, the ChatGPT plan's app-server read included (a run, the scheduler's pass and schedule, and `POST /api/agents/quota/refresh` take them) |
| `PUT` | `/api/agents/quota/{pool}` | `{hold?, floors?}` | `PoolStatus` — hold or release `claude-plan` / `chatgpt-plan`; save its floors (`""` = config's) |
| `POST` | `/api/agents/quota/refresh` | `{pool?}` | `[{pool, outcome}]` — a fresh reading of one pool (or every pool) now, whatever its age, asked of the pool's runtime plugin (SPI generation 22's `AiRuntime.plan`): the ChatGPT plan through `codex app-server` (spends nothing), the Claude plan through one minimal `claude -p` turn on `probe-model` (spends a little of the plan; not with `refresh = off`); a pool whose runtime plugin is not registered is not read, nor one whose login is missing (asked first through SPI generation 23's `AiRuntime.login`: `claude auth status`, or a login in the runs' Codex home), and a failed read is recorded and counted in `refreshesToday` |
| `PUT` | `/api/agents/quota/fallthrough/{role}` | `{fallthrough}` | `QuotaInfo` — may that role's chain fall from a plan below its floor to a paid key |
| `POST` | `/api/agents/quota/claude` | `{source, rateLimits: [{kind, percentUsed, resetsAt}]}` | `GuardAnswer{allow, reason, resetsAt}` — not served yet in this build (M9 S7, with the run-token route) — the Claude quota-guard mod's report; a headless run's mod sends its RUN TOKEN, which this route (and only this route) accepts where writes otherwise need the API key |
| `GET` | `/api/agents/doctor` | `offline` | `DoctorInfo{reach, providers[], checks[]}` — every AI provider plugin checked without spending anything: its own checks (`AiProvider.doctor`), each chained model's price and client, the free model listing and whether each chained model is in it (skipped with `offline=true`); a switched-off plugin is a warning, or a failure when a chain uses it; then each role with no model and the spending settings |
| `POST` | `/api/agents/probe` | `{citekey, model?}` | `ProbeInfo{model, answer?, rawAnswer, matchesRecord, toolCalls, iterations, finish, usage, costUsd?, millis, problems, attempts}` — one live call on the probe role's chain (or `model`) offered one read tool (`get_source`) with a typed answer, asked again up to `agents.step.max-retries` times while the answer leaves its title or year empty, and checked against the record. Also the MCP tool `agent_probe` |
| `POST` | `/api/agents/runs` | `{pipeline, target, model?, budgetUsd?, budgetTokens?, dryRun?, modelFor?[{role, model}]}` | `RunInfo` — the queued run; refused (400) when agents are off, a metered model is unpriced, a provider has no key, or a `modelFor` role is unknown, given twice or not used by the pipeline. `dryRun`: every read and model step runs, nothing is written to the corpus (`RunInfo.dryRun`; a resumed dry run stays one) |
| `GET` | `/api/agents/runs` · `/api/agents/runs/{id}` | `status`, `pipeline`, `manager`, `goal`, `model`, `provider`, `origin`, `since`, `until`, `subject`, `limit`, `before`, `upTo` | `[RunInfo]` (filtered, paged and counted like `/api/jobs`): any of these states, pipelines, process managers (`review`, `seed:<goal>`), origins (`person\|scheduler\|run\|ingest\|manager`; a run that predates origins counts as `person`), models (`provider:model`, as a step reported it) or providers (`codex`, `claude-code`, …); one goal's; `subject` = text in its target. `X-Facet-Counts` carries the `pipeline`, `origin`, `manager`, `model` and `provider` counts (at most 40 values each, largest first) — a run counts once per model and provider it used · `RunDetail{run, steps, messages}` — steps are the checkpoints, with tokens and cost per attempt, the configured `model` and the `actualModel` the provider reported, and a dry run's skipped writes (`wouldWrite[{what, payload}]`) |
| `GET` | `/api/agents/compare` | `id` (repeated, ≥ 2; one pipeline, one target) | `Comparison{pipeline, target, runs[], steps[{name, runs[{models, actual, billing, usage, costUsd, seconds, attempts, failures}]}], enrich[], review[], overlaps[], notes[]}` — enrich-source: findings, quote check, places, dated findings, period, summary/notes length, claims only one run made; review-article: verdict, rounds, round 1 per reviewer and kind, shared major findings |
| `GET` | `/api/agents/approvals` | `state` (`open` by default, `approved\|rejected\|failed\|all`), `kind`, `subject`, `goal`, `decidedBy`, `limit`, `before`, `upTo` | `[ApprovalInfo]` (filtered, paged and counted like `/api/jobs`; cursors are approval ids): `kind` = any of `status-change\|edge\|goal-plan\|article-publish\|article-filter\|article-plan\|hint-effect`; `subject` = text in what it is about (a goal or article slug, a manager, either citekey of an edge, the goal or manager of the run that proposed it); `goal` = one goal's (its plan, or proposed by a run for it); `decidedBy` = `person\|autopilot\|auto` (`autopilot`: the checked auto approvals, whose note starts `autopilot:`; `auto`: applied when proposed by an `agents.approvals.*` mode of `auto`). `X-Facet-Counts` carries the `kind` and `decidedBy` counts |
| `POST` | `/api/agents/runs/{id}/{pause\|resume\|cancel}` | `budgetUsd`, `budgetTokens` (resume) | `RunInfo`; 409 when the run is in the wrong state |
| `GET` · `POST` | `/api/agents/managers` | — · `ManagerCreate{kind, goal?, config?, paused?, cron?}` | `[ManagerInfo{id, kind, goal, state, pauseRuns, config, effective, statusNote, cron, nextTickAt, counts, inFlight, lastEvent, spentTodayUsd, tokensToday, backlog, backlogDays}]` · the new manager: `review` (id `review`) and `enrich` (id `enrich`) library-wide, `seed` with its `goal` (id `seed:<goal>`, starting with a propose-articles item), `watch` with its `goal` (id `watch:<goal>`, cron `agents.managers.watch.cron` unless given, one item per sweep); created **paused**. `spentTodayUsd` = its runs' metered spend this UTC day (a plan-billed call costs 0 USD), `tokensToday` every call's tokens; a watcher's `backlog` = the legal open-access works waiting in its ingest backlog (`oa-ingest` items) and `backlogDays` the days they take to drain at the current allowance (0 = today, absent = they do not drain) |
| `GET` · `PUT` · `DELETE` | `/api/agents/managers/{id}` | — · `ManagerUpdate{config?, cron?}` · — | `ManagerDetail{manager, current[ManagerItem], hints, events}` · `ManagerInfo` (the config is replaced as given; an absent key is the server's `agents.managers.<kind>.*`; `cron` five fields in UTC or `@daily`…, `""` clears it, never more often than `agents.scheduler.min-interval-minutes`; the enrich manager has none) · `Removed` (its runs in flight are cancelled) |
| `POST` | `/api/agents/managers/{id}/{pause\|resume\|stop}` | `runs` (pause: its runs in flight too) | `ManagerInfo` — pause starts no new run; resume also resumes the runs it paused; stop cancels its runs in flight and its open items |
| `GET` · `POST` | `/api/agents/managers/{id}/items` | `status`, `offset`, `limit` · `EnqueueRequest{kind, target, priority?}` | `ItemPage{items[ManagerItem], total, offset, limit}` (the most urgent first, each with its run) · `ManagerItem` (a settled one is re-opened) |
| `PATCH` | `/api/agents/managers/{id}/items/{item}` | `ItemPatch{action: hold\|release\|priority\|skip\|reopen, priority?, until?, untilSource?, reason?}` (`item` = id or target) | `ManagerItem`; 409 in the wrong state |
| `GET` · `POST` · `DELETE` | `/api/agents/managers/{id}/hints` · `…/hints/{hint}` | `all` · `HintAdd{text, item?, once?, effect?{action: prioritise\|hold\|skip\|config, targets, tag, topic, goal, until, untilSource, priority, config}, propose?, suggest?}` | `[ManagerHint{…, proposal, proposed}]` · `ManagerHint` (a person's effect applied at once; with `propose` — a model's — it becomes a `hint-effect` approval, applied only when a person approves it, and `config` is allowed only so; `suggest` starts a `hint-effect` run whose model proposes the action the same way; its text reaches the next runs' fixer and skeptic) · `Removed` (retired) |
| `GET` | `/api/agents/managers/{id}/events` | `before`, `limit` | `EventPage{events[ManagerEvent], before}` — newest first |
| `POST` | `/api/agents/enqueue` | `EnqueueRequest{kind: review\|extend\|enrich\|seed, target, priority?}` | `EnqueueResult{managerId, items[ManagerItem], skipped}` — a page button: `review`/`extend` an article (the review manager; extend = compile its filter's new sources, then review), `enrich` a source or the unenriched sources an article cites or a goal links (the enrich manager), `seed` a goal (its seeding manager proposes its next articles); a missing manager is created paused; priority 10 by default |
| `GET` · `POST` | `/api/agents/autopilot` | — · `AutopilotSet{on, by?}` | `AutopilotStatus{on, since, by, agentsEnabled, managersEnabled, approvals[{kind, mode, cap}], ingestedToday, ingestCap, maxConcurrentRuns, lastBackup, lastLint, library[ManagerBrief], goals[GoalProgress{slug, title, status, parent, managers, sources, articles, openApprovals, lastActivity, doneLast7, open, etaDays}], changes, backlog, backlogDays, acquireRecheck}` — the autopilot (docs/research-process-managers.md "As built: the autopilot"): on, every unfinished goal gets an active seeding manager (a plan-goal item first when it has no plan) and a watcher with legal open-access auto-ingest, the goal statuses move from the facts, and a backup and the safe lint repairs run on their cadence; off pauses the seeding managers and watchers it runs (on again resumes exactly those). Idempotent; `changes` = what the switch just did; `backlog` / `backlogDays` = the watchers' ingest backlog and the days to drain it at the current allowance; `ingestedToday` counts the acquisition list's re-check's finds too, and `acquireRecheck{enabled, withDoi, due, triedToday, perDay, fetchedToday, closedWeek, fetchedWeek, everyDays, nextPass, note}` is the re-check's status line |
| `GET` · `POST` | `/api/agents/autopilot/focus` | — · `FocusSet{action: pin\|unpin\|priority\|max, goal?, value?, by?}` | `FocusInfo{on, max, maxFrom: config\|person, active[FocusGoal{slug, title, status, stage, why, pinned, priority, since, doing, open, doneLast7, etaDays}], queue[FocusGoal], queued, waiting[{slug, code: children\|person\|held\|stuck\|idle\|plans, why, pinned}], held, note, changes}` — the autopilot's focus (docs/research-process-managers.md "As built: the focus"): at most `max` goals are active for model work, the others' model-using items held with the reason `focus`. GET answers what the next managers' tick decides (readable with the autopilot off: what it would focus on); POST pins or unpins a goal, sets its priority, or the cap (`max`; no `value`: back to `agents.autopilot.max-active-goals`); `stage` = reviewing · compiling · ready · gathering. `AutopilotStatus` carries the same as `focus` |
| `GET` · `POST` | `/api/agents/scheduler` | `limit` · `SchedulerSet{strategy: type-balanced\|goal-first\|default, by?}` | `SchedulerStatus{strategy, strategyFrom: config\|person, strategies[{name, describe}], at, dry, maxRuns, occupied, pools[{pool, used, cap}], types[{jobType, label, weight, priority, recent, waiting}], started[{item, manager, kind, jobType, target, goal, why}], waiting[{item, manager, kind, jobType, target, goal, priority, waitedMinutes, code, why, behind[], position}], waitingTotal, forPerson, stop, settings[], changes}` — the central scheduler (docs/research-goal-advancement.md "As built"): the last pass (or a `dry` one: what a pass would start now, from the plan pools as last recorded — a dry pass reads none), the first `limit` waiting items (default 50) with why each waits (`code` capacity · pool · manager-cap · blocked · busy · drain) and what it waits behind; `forPerson` = items waiting for a person, which hold no place. POST switches the strategy live (kept in the database) |
| `GET` | `/api/agents/scheduler/why/{item}` | — | `WhyInfo{item, manager, kind, target, status, code, why, behind[], position, run, approval}` — one manager item by id, or the newest open item on a target: waiting (behind what, its place), running, waiting for a person (`code` person, the approval), held, paused, not due, settled. 404 for none |
| `GET` | `/api/agents/stalls` | `days` | `StallReport{days, at, goals, stalled[{slug, title, status, lastProgress, idleDays, code, why, action}], byReason[{code, count}]}` — every unfinished goal with no progress in `days` days (default `agents.autopilot.stall-days`), the one reason it stands still (drain · person · held · paused · budget · quota · queue · blocked · running · failed · no-candidates · idle) and the command that unblocks it |
| `POST` | `/api/agents/autopilot/drain` | `DrainSet{on, by?}` | `AutopilotStatus` (with `drain{since, by, drained, drainedAt, inFlight}`) — drain: the scheduler admits nothing new, the tick decides no approval by code and drains no ingest backlog, while the runs in flight finish; `drained` once none is queued or running (safe to stop the server). `on: false` (or turning the autopilot on) lifts it |
| `GET` | `/api/agents/approvals/digest` | — | `Digest{at, total, kinds[{kind, count, oldest, decidedBy: person\|checked, subjects[{subject, count}], ids[]}], heldForPerson, lastWritten}` — everything waiting for a person, by kind (also one worklog line a UTC day after `agents.autopilot.digest-hour`) |
| `POST` | `/api/agents/approvals/decide` | `BulkDecide{decision: approve\|reject, kind?, subject?, ids?, note?, dryRun?, limit?, by?}` | `BulkResult{decision, dryRun, matched, decided[], failed[{id, error}], left}` — every OPEN approval that matches (they narrow together; one is required), oldest first, each through the single decision; a refused one does not stop the rest |
| `POST` | `/api/agents/autopilot/repair-acquire` | `RepairRequest{dryRun?, by?}` | `RepairResult{dryRun, moved, removed, kept, untouched, rows[{item, doi, goals, watcher, action, detail, backlogItem}], backlog, backlogDays}` — the one-shot repair of the acquisition list: every OPEN acquisition item a watcher's sweep created (found by structure — the sweep run that ranked the DOI, the time its `queue` step ran, the goal link it made) for a work the ranking marked open access moves into that watcher's ingest backlog and leaves the list (`move`; its goal links go with it), one the corpus has meanwhile leaves it (`remove`), the others stay (`keep`, with why). A person's items, a plan's and a currency check's are never touched (`untouched`). `dryRun` changes nothing |
| `GET` | `/api/places` | `q`, `asOf`, `limit` | `[PlaceHit]` — gazetteer search by name/label, valid at `asOf` (the **time rule**, below); each row says how much of its period the source states (`dating`: `stated`, `end-only` — start unknown, matched only in `places.sources.open-start-window-years` before the end — or `unknown`) and who brought it in (`importSource`) |
| `GET` | `/api/places/{id}` | `asOf`, `counts` | `PlaceDetail` — geometry as **GeoJSON text**, parents/children as of `asOf` (404 if unknown; an old id of a renamed place answers with the place under its id now); `counts=true` adds `counts{sources, findings, articles, events}` — what `place=<id>` selects (the map's hover card) — and `media[MediaThumb]`, the place's pictures from outside providers, best first, with their credit and licence — its own and its equivalents' (the same Wikidata item, an old id merged into it, another gazetteer's point of the same name within `media.same-site-km`); `hasBoundary` (a polygon — a region or polity without one is drawn as a label, "point only — boundary not yet available"), `descriptions[{text, lang, source}]` (Wikidata's description, English first) |
| `GET` | `/api/places/geo` | `kind`, `asOf`, `limit`, `from`, `to`, `pick` | a GeoJSON `FeatureCollection` for the map: places of `kind` with a shape, valid at `asOf` (the time rule) — or, with `from`/`to`, read as `pick` says: `mid` (default), `start`, `end` (a snapshot at that year) or `earliest`/`latest` (every state alive at any time in the range, one shape each: its earliest or latest version there; versions grouped by normalised label; docs/map-layers.md); an area's geometry is its stored web outline (simplified to a hundredth of its size, at most 0.02°, V090); `limit` is capped by `places.geo-max-limit`; each feature's `properties` carry `id, label, kind, periodStart, periodEnd, dating, hasBoundary` and `basis` — why a view at a time shows it (`dated`, `timeless`, `modern`, `findings`; `findings` is drawn dashed, "dated by its findings") |
| `GET` | `/api/tiles/{layer}/{z}/{x}/{y}` | the shared filter (its `from`/`to` the span), `kind`, `tier`, `historicity`, `context`, `text`, `placeId` (events), `siteType` (sites), `kind`, `provider`, `license` (pictures); `If-None-Match` | a Mapbox vector tile (`application/vnd.mapbox-vector-tile`) of `sites`, `events` or `media` — one layer of that name, Web Mercator tiles of 512 px: EVERY item whose dates overlap the span (sites by the time rule, events as `/api/events/geo` selects them, pictures as `/api/media-geo`), never a limit. A tile shallower than `ui.map-tiles.max-zoom` holding more than `ui.map-tiles.max-points` items counts them by cells of `ui.map-tiles.cell-px`: a cell of several is one feature with `k` (its key), `n` (the count), `lo`/`hi` (the least and greatest middle of their dated spans) and `w`, `s`, `e`, `nn` (their box); every other feature is one item with `k` and its record's fields (`SiteTile`, `EventGeo` without `outline`, `MediaGeoHit`); every feature carries `z`, its tile's zoom. `ETag` is the version of what the layer reads (V105's `map_changes`): `Cache-Control: no-cache`, 304 while it is unchanged. 400 for an unknown layer or a tile outside the grid. A web map feed: no MCP tool, no CLI command |
| `GET` | `/api/places/{id}/children` | `asOf` | `[PlaceSummary]` — with `asOf`, only the children the time rule shows |
| `GET` | `/api/places/{id}/tree` | `asOf`, `depth` | `[PlaceTreeRow]` — the subtree, depth-tagged (the indented list MCP prints); with `asOf`, the time rule decides each node |

Tile requests accept `undated=true` to include sites or events whose dates are unknown.
The ETag identifies the canonical request and the versions of the layer's inputs; two
requests can return the same bytes with different tags. `If-None-Match` accepts weak
tags, comma-separated tags and `*`; a matching tag returns 304 with an empty body.

**The time rule** (`asOf` on the place endpoints above; `PlaceTimeBasis`): a view at a time shows what
was there then. A place whose own period overlaps the year is shown (`dated`; an unknown start uses its
stored window); a physical feature — a seed place of kind `feature` or a Natural Earth physical region —
at any time (`timeless`); a present-day place (`properties.modern`: the Natural Earth cities, undated
GeoNames/Wikidata places) only from `places.modern-from` on (`modern`); an undated place with no shape
(a continent, a Natural Earth subregion) as a tree node (`grouping`); any other undated place — a
curated region, an undated Pleiades site, a Natural Earth country — only when a finding or an event
dated within the window is attached to it (`findings`; its card says "dated by its findings"). Without
`asOf` nothing is filtered. The map across all time draws no present-day place, and an undated
GeoNames/Wikidata place is on no time-sliced map.
| `GET` | `/api/places/names` | `place` | `[ManualPlaceName{placeId, label, name, lang}]` — the names added by hand (every place's, or one's) |
| `POST` | `/api/places/{id}/names` | `{"name": …, "lang": …}` | `PlaceNameChanged` — a further name, stored as **manual**: an import replaces a place's other names but never these, so a re-seed keeps them |
| `POST` | `/api/places/{id}/names/remove` | `{"name": …, "lang": …}` | `PlaceNameChanged` — only a name added by hand (a seed name is refused) |
| `GET` | `/api/places/overrides` | `place` | `[PlaceOverride{placeId, label, kind, periodStart, periodEnd, periodSet, reason, sourceKind, sourcePeriodStart, sourcePeriodEnd, updatedAt}]` — the kinds and periods set by hand, with what each source says |
| `POST` | `/api/places/{id}/override` | `PlaceOverrideSet{kind?, periodStart?, periodEnd?, reason?, reset}` | `PlaceOverrideChanged` — a kind and/or period set by hand over the source's (one side of the period alone changes that side); the database applies it over every later import (V080), and the place's findings are matched again at once; `reset` restores the source's |
| `POST` | `/api/places/{id}/merge` | `{"into": …, "reason": …}` | `PlaceGone` — the place is `into`: findings, links, children, events, attestations and asset links move, it is deleted, its id resolves to `into`; no seed import re-creates it |
| `POST` | `/api/places/{id}/remove` | `{"reason": …}` | `PlaceGone` — delete a place nothing refers to (refused while an event, attestation, asset link, child, hand-added name or a finding with no other place does); no seed import re-creates it |
| `POST` | `/api/places` | `PlaceAdd{label, kind, lon, lat, source, id?, names[], lang?, periodStart?, periodEnd?}` | `PlaceSummary` — a point place of this collection's own (`dataset = local`, id `local_<label>` by default); `source` is required; refused when the id is taken |
| `POST` | `/api/places/import` | `kind`, `dataset` (`local` — the default: this collection's own, carried in a bundle — or `seed`) + an **LPF or GeoJSON FeatureCollection** body | upsert; `{places, names, relations, failed}`; 400 when the body is not one |
| `POST` | `/api/places/rebuild` | — | re-materialise `finding_places`; `{links, byGeometry, byName, located, unlocated, places}` |
| `GET` | `/api/acquire/discover` | `q`, `since`, `sort`, `limit`, `notInDb` | `DiscoverResult` — OpenAlex search, hits marked `inDb` |
| `GET` | `/api/acquire/meta` | `id` (DOI) | `WorkRef` — normalised metadata (OpenAlex, Crossref fallback) |
| `GET` | `/api/acquire/wikirefs` | `url` | `WikirefsResult` — the DOIs a Wikipedia article cites |
| `POST` | `/api/acquire/refs` | `{id, apply}` | `RefsResult`; `apply` writes `references` edges |
| `POST` | `/api/acquire/assess` | `{id, apply, forceStatus}` | `Assessment`; `apply` patches `status` |
| `GET` | `/api/acquire/retractions` | — | `RetractionsUpdate` — the Retraction Watch mirror's rows and refresh |
| `POST` | `/api/acquire/retractions` | — | `RetractionsUpdate` — start refreshing the Retraction Watch mirror |
| `POST` | `/api/acquire/followups` | `{id, since, limit, apply}` | `FollowupsResult` with a proposed edge kind per citing paper |
| `POST` | `/api/acquire/ingest` | `{id, citekey?, arxiv?, refetch?, legalOnly?}` | `IngestReport` — metadata → OA PDF → job → edges → assessment; `legalOnly` (default `true`) asks the legal chain alone (never a fetcher the config marks unauthorised, whatever `acquire.allow-unauthorised` says); `false` is a person's explicit choice to ask them too, and is otherwise the same |
| `GET` | `/api/acquire/archive/search` · `/info` | `q`/`id` | archive.org items and their downloadable files |
| `POST` | `/api/acquire/archive/import` | `{id, citekey?, format?}` | `IngestReport`; lending-only items are refused |
| `GET` | `/api/acquire/calibre/gaps` | `limit` | `CalibreGaps` — sources not in Calibre yet, each with `storedOriginal`; `histmersion calibre gaps` counts only those with an original to push |
| `POST` | `/api/acquire/calibre/pushed` | `{citekey, calibreId}` | record a host-side Calibre push |
| `GET` | `/source/{citekey}` | `full`, `fragment`, `q` | the article page (HTML); `q` highlights matches, figures render as lazy `<img>` with a click-to-zoom lightbox. An old (renamed) citekey answers **301** to the current one |
| `GET` | `/article/{slug}` | `fragment`, `q` | the compiled article page (HTML): `[[citekey]]` → `/source/…`, `[[slug]]` → `/article/…`, plus backlinks and a "Sources cited" footer |
| `POST` | `/mcp` | JSON-RPC | the MCP tool surface |

**Who creates a record** (ADR 0029): every write body whose endpoint creates a record — a source's put and patch, an
article's, an ingest, a goal, a place, an event, an attestation, an asset link, a run, a manager, an approval's
decision, an import — takes `createdBy?{plugin, workflow, agentDefinition?, provider?, model?}` and
`via?` (`rest` · `cli` · `web`). With `createdBy` (plugin and workflow both; the agent's three names all or none — else a
400) the records it creates are that workflow's, through `via`; with `via` alone they are the person's, through it;
with neither they are recorded as made by an unnamed caller of the REST API. An upload (`POST /api/ingest`) takes them
as query parameters: `via`, `byPlugin`, `byWorkflow`, `byAgentDefinition`, `byProvider`, `byModel`. The CLI sends
`via=cli` and its caller's identity, the web page `via=web`. An endpoint with no body names no creator. A record's
view answers `creator{kind, surface?, plugin?, workflow?, agent?, job?}` and `createdAt` ([Who created a
record](../exploring/who-created-what.md)).

**Filter params** (shared by `/api/sources`, `/api/facets`, `/api/findings`, `/api/aggregate`, `/api/articles`, `/api/events`, and mirrored one-to-one by the CLI flags and the web UI URL hash): `q`, `tag`*, `author`*, `place`*, `topic`*, `status`*, `yearFrom`, `yearTo`, `from`, `to`, `minLon`, `minLat`, `maxLon`, `maxLat`, `sort` (`relevance|cited|period|year|oldest|title`; `year` is the newest first), `limit`, `offset`, `title` (`*` = repeatable). `title` is a case-insensitive substring of the LISTED item's own title — a source's, an article's, an event's label. On `/api/articles` and `/api/events` the other params select SOURCES, and the list is what relates to them (one rule, the `/api/sources` predicate as a sub-select), so the web UI's Articles and Events tabs follow the same filter as its Sources tab.

**Offset paging** (`core.OffsetPage`): every offset-paged list — `/api/sources`, `/api/events`, `/api/goals`, `/api/attestations`, `/api/asset-links`, `/api/media`, `/api/findings/page` — answers `{total, …, offset, next?}`: `total` ignores `limit`/`offset`, `next` is the offset of the next page and is absent on the last. The Markdown every MCP tool and CLI command prints heads a cut list `### 50 of 412 event(s)` and ends it `_showing 51–100 of 412 — next: offset=100_`. The newest-first lists (jobs, agent runs, approvals) page by keyset instead (`before=<id>`, the `X-Next-Before` header).

**Grouping** (plan §1.6, `/api/aggregate` only, on top of the filter params): `by` (`time` — the default — or `region` / `time,region` / `region,time`), `unit` (`sources` — the default — `findings`, or `starts`: sources counted ONCE, in the bucket their period *begins* in, which is what the web UI's timeline strip draws — counting every overlapped bucket makes a corpus of long-range syntheses look flat), `depth` (1–3; `0` = `ui.tree-depth`), `asOf` (signed year the gazetteer hierarchy is read at; `time,region` ignores it and reads each time bucket at its own midpoint), `samples` (0–5 sample sources per leaf, default `ui.tree-samples`).

`by=time` **with no `depth`/`samples` at all** is the flat §1.7 strip and nothing else — that is what the timeline asks for on every span change, and it must not pay for a tree it does not draw. Any other combination fills `tree`. Deeper levels are fetched lazily by re-asking the same query with `from`/`to` narrowed to a time bucket, or `place=<gazetteer id>` set to a region node — a single resolved `place` **roots the region tree at that node**, so the answer is its subtree rather than the whole forest.

A `place=` value that is a **gazetteer id** (`GET /api/places?q=…`) matches through the materialised
`finding_places` *and the hierarchy as of the window* — so `place=continent_asia&from=-1500&to=-1200`
finds a Hattusa dig through Turkey. Anything else is matched as a name against
`sources.regions ∪ findings.region_name`, exactly as before the gazetteer existed, and the two are
OR'ed so seeding places can only ever add hits. `/api/facets?field=places` reports the `id` behind a
label so a chip can filter by it, and `contested: true` for a hand-traced shape whose extent is
disputed. See [`db/places/README.md`](https://github.com/histmersion/histmersion/blob/master/db/places/README.md) for the seed data and its licences.

`POST /api/ingest` takes the document as the **raw request body** rather than a multipart part:
tapir's netty backend does not implement multipart request bodies (`RawBodyType.MultipartBody` throws),
so the file is the body and everything else is a query parameter. The CLI derives its uploader from
that same endpoint definition.

`from`/`to` are signed years. `POST /api/seed` resolves `dir` **on the server**; an empty `dir` means
`corpus.dir`, which `just install` sets from `HISTMERSION_CORPUS_DIR`. A `dir` must lie inside `corpus.dir`, and
while `corpus.dir` is empty every seed is refused (503, "histmersion.corpus.dir is empty").

## List filters

`/api/jobs`, `/api/agents/runs` and `/api/agents/approvals` are filtered **on the server**
(`core/ListFilters.scala`), so a client never pages thousands of rows to narrow them:

- a list parameter (`status`, `kind`, `pipeline`, `manager`, `model`, `provider`, `origin`, `decidedBy`)
  matches **any** of its values, given repeated (`kind=edge&kind=goal-plan`) or comma-separated
  (`kind=edge,goal-plan`); different parameters must **all** match;
- a closed vocabulary (a state, an approval kind, a pipeline, an origin, a decider) refuses an unknown
  value with a 400 that names the allowed words; job kinds, managers and models are open;
- `since` / `until` bound when a row was created: `2026-10-01` (UTC; `until` a date includes that day),
  an ISO instant (`2026-10-01T12:00:00Z`), or a time ago (`7d`, `12h`, `30m`);
- `subject` is text found anywhere in what a row is about (`%` and `_` are literal);
- the body stays the plain JSON array; the counts cross in headers. `X-State-Counts` counts each state
  over every other filter; `X-Facet-Counts` counts each value of the other facets the same way — under
  every filter but its own, so a person who picked one kind still sees what each other kind would add.
  It is `facet=value=count` triples, comma-separated, the value percent-escaped (`%`, `,`, `=` and
  anything outside printable ASCII), at most 40 values per facet, largest first:
  `kind=goal-plan=64,kind=article-publish=30,kind=edge=3,decidedBy=autopilot=148`.

## Every endpoint

The index of [`Api.all`](https://github.com/histmersion/histmersion/blob/master/modules/api/src/main/scala/com/histmersion/api/Api.scala) — generated,
so it lists every endpoint the server defines even where the table above has no row of its own yet.

<!-- BEGIN API INDEX (generated by `just api-docs` — do not edit by hand) -->
283 endpoints on 237 paths:

| methods | path |
|---|---|
| `GET` | `/api/about` |
| `POST` | `/api/acquire/archive/import` |
| `GET` | `/api/acquire/archive/info` |
| `GET` | `/api/acquire/archive/search` |
| `POST` | `/api/acquire/assess` |
| `GET` | `/api/acquire/calibre/gaps` |
| `GET` | `/api/acquire/calibre/meta` |
| `POST` | `/api/acquire/calibre/pushed` |
| `GET` | `/api/acquire/candidates` |
| `POST` | `/api/acquire/candidates/mark` |
| `POST` | `/api/acquire/candidates/sweep` |
| `GET` | `/api/acquire/discover` |
| `POST` | `/api/acquire/followups` |
| `POST` | `/api/acquire/ingest` |
| `GET` | `/api/acquire/meta` |
| `POST` | `/api/acquire/refs` |
| `GET` · `POST` | `/api/acquire/retractions` |
| `GET` | `/api/acquire/wikirefs` |
| `GET` | `/api/activity` |
| `GET` | `/api/agent-state` |
| `GET` · `PUT` · `DELETE` | `/api/agent-state/{key}` |
| `PUT` · `DELETE` | `/api/agents/allowances` |
| `GET` | `/api/agents/approvals` |
| `POST` | `/api/agents/approvals/decide` |
| `GET` | `/api/agents/approvals/digest` |
| `POST` | `/api/agents/approvals/{id}/{decision}` |
| `GET` · `POST` | `/api/agents/autopilot` |
| `POST` | `/api/agents/autopilot/drain` |
| `GET` · `POST` | `/api/agents/autopilot/focus` |
| `POST` | `/api/agents/autopilot/mode` |
| `POST` | `/api/agents/autopilot/repair-acquire` |
| `GET` | `/api/agents/compare` |
| `GET` | `/api/agents/doctor` |
| `POST` | `/api/agents/enqueue` |
| `POST` | `/api/agents/generate` |
| `GET` · `POST` | `/api/agents/managers` |
| `GET` · `PUT` · `DELETE` | `/api/agents/managers/{id}` |
| `GET` | `/api/agents/managers/{id}/events` |
| `GET` · `POST` | `/api/agents/managers/{id}/hints` |
| `DELETE` | `/api/agents/managers/{id}/hints/{hint}` |
| `GET` · `POST` | `/api/agents/managers/{id}/items` |
| `PATCH` | `/api/agents/managers/{id}/items/{item}` |
| `POST` | `/api/agents/managers/{id}/{action}` |
| `GET` | `/api/agents/models` |
| `PUT` · `DELETE` | `/api/agents/models/{role}` |
| `POST` | `/api/agents/probe` |
| `GET` | `/api/agents/quota` |
| `POST` | `/api/agents/quota/claude` |
| `PUT` | `/api/agents/quota/fallthrough/{role}` |
| `POST` | `/api/agents/quota/refresh` |
| `PUT` | `/api/agents/quota/{pool}` |
| `GET` · `POST` | `/api/agents/runs` |
| `GET` | `/api/agents/runs/{id}` |
| `POST` | `/api/agents/runs/{id}/{action}` |
| `GET` · `POST` | `/api/agents/scheduler` |
| `GET` | `/api/agents/scheduler/why/{item}` |
| `GET` | `/api/agents/schedules` |
| `GET` | `/api/agents/stalls` |
| `GET` | `/api/aggregate` |
| `GET` | `/api/article-slugs` |
| `GET` | `/api/articles` |
| `POST` | `/api/articles/import` |
| `GET` · `PUT` · `PATCH` · `DELETE` | `/api/articles/{slug}` |
| `POST` | `/api/articles/{slug}/check` |
| `GET` | `/api/articles/{slug}/coverage` |
| `GET` | `/api/articles/{slug}/export` |
| `GET` | `/api/articles/{slug}/lint` |
| `POST` | `/api/articles/{slug}/lint/fix` |
| `POST` | `/api/articles/{slug}/rename` |
| `GET` | `/api/articles/{slug}/review` |
| `GET` | `/api/articles/{slug}/versions` |
| `GET` | `/api/articles/{slug}/versions/{versionId}` |
| `GET` · `POST` | `/api/asset-links` |
| `DELETE` | `/api/asset-links/{id}` |
| `GET` · `POST` | `/api/attestations` |
| `GET` · `PATCH` · `DELETE` | `/api/attestations/{id}` |
| `POST` | `/api/backup` |
| `GET` | `/api/backup/status` |
| `GET` | `/api/backups` |
| `GET` | `/api/backups/{file}` |
| `GET` · `DELETE` | `/api/basemap` |
| `POST` | `/api/basemap/fetch` |
| `GET` | `/api/basemap/{layer}/{z}/{x}/{y}` |
| `GET` · `POST` | `/api/bookmarks` |
| `PATCH` · `DELETE` | `/api/bookmarks/{id}` |
| `GET` | `/api/bundle` |
| `POST` | `/api/bundle/import` |
| `POST` | `/api/bundle/upload` |
| `POST` | `/api/bundle/verify` |
| `GET` | `/api/citekeys` |
| `GET` | `/api/collections` |
| `GET` | `/api/collections/{name}` |
| `GET` | `/api/collections/{name}/audit` |
| `GET` | `/api/collections/{name}/gaps` |
| `POST` | `/api/collections/{name}/import` |
| `POST` | `/api/collections/{name}/link` |
| `POST` | `/api/collections/{name}/push` |
| `GET` | `/api/collections/{name}/search` |
| `POST` | `/api/collections/{name}/set` |
| `POST` | `/api/collections/{name}/sync` |
| `POST` | `/api/collections/{name}/update` |
| `POST` | `/api/collections/{name}/update-all` |
| `GET` | `/api/config` |
| `POST` | `/api/config/reload` |
| `GET` | `/api/contradictions` |
| `POST` | `/api/edges/resolve` |
| `GET` | `/api/events` |
| `POST` | `/api/events/candidates` |
| `GET` | `/api/events/catalogues` |
| `GET` | `/api/events/corrections` |
| `GET` | `/api/events/geo` |
| `POST` | `/api/events/import` |
| `GET` | `/api/events/leads` |
| `POST` | `/api/events/rederive` |
| `GET` · `PUT` · `PATCH` · `DELETE` | `/api/events/{id}` |
| `GET` · `POST` | `/api/events/{id}/links` |
| `POST` | `/api/events/{id}/rename` |
| `GET` | `/api/export/goals` |
| `GET` | `/api/facets` |
| `GET` | `/api/findings` |
| `GET` | `/api/findings/page` |
| `GET` | `/api/goals` |
| `POST` | `/api/goals/areas` |
| `GET` · `PUT` · `PATCH` · `DELETE` | `/api/goals/{slug}` |
| `POST` · `DELETE` | `/api/goals/{slug}/links` |
| `POST` | `/api/goals/{slug}/rename` |
| `PUT` · `DELETE` | `/api/goals/{slug}/schedules/{kind}` |
| `GET` | `/api/goals/{slug}/view` |
| `GET` | `/api/graph/{citekey}` |
| `GET` | `/api/health` |
| `POST` | `/api/ingest` |
| `POST` | `/api/init` |
| `GET` · `PUT` | `/api/instance` |
| `GET` | `/api/jobs` |
| `GET` | `/api/jobs/{id}` |
| `POST` | `/api/jobs/{id}/{action}` |
| `GET` | `/api/lint` |
| `POST` | `/api/lint/fix` |
| `POST` | `/api/lint/markdown` |
| `GET` | `/api/log` |
| `POST` | `/api/maintenance/vacuum` |
| `GET` | `/api/media` |
| `GET` | `/api/media-geo` |
| `POST` | `/api/media/covers` |
| `POST` | `/api/media/covers/job` |
| `GET` | `/api/media/facets` |
| `POST` | `/api/media/fill-licences` |
| `POST` | `/api/media/import` |
| `POST` | `/api/media/import/job` |
| `GET` | `/api/media/providers` |
| `PUT` | `/api/media/sources/{citekey}/cover` |
| `GET` | `/api/media/{uid}` |
| `POST` | `/api/merge/apply` |
| `GET` | `/api/merge/apply/{job}` |
| `POST` | `/api/merge/import` |
| `POST` | `/api/merge/plan` |
| `POST` | `/api/merge/resolutions` |
| `GET` · `PUT` | `/api/merge/sessions/{bundle}` |
| `GET` | `/api/merges` |
| `GET` | `/api/merges/ledger` |
| `GET` | `/api/merges/{id}` |
| `GET` | `/api/neighbors/{citekey}` |
| `GET` · `POST` | `/api/notes` |
| `GET` · `PATCH` · `DELETE` | `/api/notes/{id}` |
| `GET` | `/api/periods` |
| `POST` | `/api/periods/fetch` |
| `POST` | `/api/periods/import` |
| `POST` | `/api/periods/seed` |
| `GET` | `/api/periods/{id}` |
| `GET` · `POST` | `/api/places` |
| `POST` | `/api/places/build-hierarchy` |
| `POST` | `/api/places/fetch` |
| `GET` | `/api/places/geo` |
| `POST` | `/api/places/import` |
| `POST` | `/api/places/load` |
| `GET` | `/api/places/names` |
| `GET` | `/api/places/overrides` |
| `POST` | `/api/places/rebuild` |
| `GET` | `/api/places/sources` |
| `GET` | `/api/places/{id}` |
| `GET` | `/api/places/{id}/children` |
| `GET` | `/api/places/{id}/footprints` |
| `GET` | `/api/places/{id}/links` |
| `POST` | `/api/places/{id}/merge` |
| `POST` | `/api/places/{id}/names` |
| `POST` | `/api/places/{id}/names/remove` |
| `POST` | `/api/places/{id}/override` |
| `POST` | `/api/places/{id}/remove` |
| `POST` | `/api/places/{id}/rename` |
| `GET` | `/api/places/{id}/tree` |
| `GET` | `/api/problems/{id}` |
| `POST` | `/api/query` |
| `POST` | `/api/queue/acquire/recheck` |
| `PATCH` · `DELETE` | `/api/queue/items/{id}` |
| `GET` · `POST` | `/api/queue/{list}` |
| `GET` | `/api/queue/{list}/export` |
| `POST` | `/api/queue/{list}/import` |
| `GET` · `PUT` | `/api/reading` |
| `POST` | `/api/reading/opened` |
| `GET` | `/api/reading/unread` |
| `POST` | `/api/reindex` |
| `GET` | `/api/research/state` |
| `GET` | `/api/research/state/acquisitions/{id}` |
| `GET` | `/api/resolve/{id}` |
| `POST` | `/api/restore` |
| `GET` | `/api/schema/tables` |
| `GET` | `/api/search` |
| `POST` | `/api/seed` |
| `POST` | `/api/server/restart` |
| `GET` · `POST` | `/api/settings` |
| `POST` | `/api/site-types/refine` |
| `GET` | `/api/source-aliases` |
| `GET` | `/api/sources` |
| `POST` | `/api/sources/import` |
| `GET` · `PUT` · `PATCH` | `/api/sources/{citekey}` |
| `GET` | `/api/sources/{citekey}/articles` |
| `GET` · `POST` | `/api/sources/{citekey}/assets` |
| `PATCH` | `/api/sources/{citekey}/assets/{name}` |
| `GET` | `/api/sources/{citekey}/assets/{name}/detail` |
| `POST` | `/api/sources/{citekey}/delete` |
| `GET` | `/api/sources/{citekey}/export` |
| `GET` | `/api/sources/{citekey}/lint` |
| `POST` | `/api/sources/{citekey}/lint/fix` |
| `GET` | `/api/sources/{citekey}/original` |
| `GET` | `/api/sources/{citekey}/passages` |
| `POST` | `/api/sources/{citekey}/rename` |
| `POST` | `/api/sources/{citekey}/reocr` |
| `GET` | `/api/sources/{citekey}/view` |
| `GET` | `/api/tiles/{layer}/{z}/{x}/{y}` |
| `GET` | `/api/ui/counters` |
| `POST` | `/api/ui/seen/{board}` |
| `GET` | `/api/version` |
| `GET` | `/iiif/{citekey}/{name}/info.json` |
| `GET` | `/iiif/{citekey}/{name}/{region}/{size}/{rotation}/{filename}` |
| `GET` | `/media/{uid}/file` |
| `GET` | `/media/{uid}/thumb` |
| `GET` | `/source/{citekey}/assets/{name}` |
<!-- END API INDEX -->
