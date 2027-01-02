# Backups, exports and moving a collection

Your collection lives in one database on your computer. Keep copies:

| you want | use | what you get |
|---|---|---|
| to recover from a disaster | `histmersion backup` | a full database dump: everything, restorable byte for byte |
| a readable copy, for git or a notes app | `histmersion export <dir>` | one Markdown file per source and per article |
| to carry a collection to another machine, and merge it there | `histmersion bundle export` | a `.hmx` bundle, merged with `histmersion merge …` |

Originals of books stay in Calibre, which Histmersion never owns ([Books and Calibre](books-and-calibre.md)).

## The readable export

```bash
histmersion export wiki                 # sources → wiki/sources/<citekey>.md, articles → wiki/<kind>/<slug>.md,
                                        # bookkeeping and goals → wiki/meta/
histmersion export wiki --no-meta       # without the bookkeeping
histmersion queue export meta           # only the bookkeeping: ACQUIRE.md, TASKS.md, LOG.md, GOALS.md
```

Pass the parent folder (`wiki`), not `wiki/sources` — the export makes the subfolders itself. The
export is a copy: edits to these files do not go back into the database. `histmersion seed <dir>`
can import such a tree into an empty collection (metadata, summaries, findings, notes, articles —
not the full texts, which `ingest` re-creates from the originals).

The export never overwrites or deletes a file you changed. It keeps the SHA-256 of every file it
writes in `.histmersion-mirror.tsv` in each folder it writes to, and on the next export it replaces
only a file that is still exactly as it left it (or already equal to the new text). A file you edited
since, or one no export of this version wrote, is left unchanged and listed after `kept N note(s)`;
the same holds for a file of an old name the server asks it to remove. The command then exits with
the refused code, so a script notices. To take the server's version, seed your edits first
(`histmersion seed`) or move the files away, then export again. The first export into a folder an
older version filled keeps every file that differs from the server's text, for the same reason.

Each finding in a source's file carries its `id` (`citekey#n`), in number order. Seeding a file
keeps those ids, so the links, attestations and pictures that name a finding still name the same
claim. A finding you add to a file without an `id` gets a new number above every one the source has
had; one you delete from the file is deleted. A file without any `id` (written by an older version)
is numbered in its order, as before.

## Backups

The dump is the backup; the export is the archive you can read. Keep both.

### Taking a backup

`pg_dump` runs **on the server**, not in the CLI: the CLI is a pure HTTP client and holds no
database credentials (the bundled Postgres listens on loopback only). The archive is `pg_dump -Fc`
(custom format, compressed) and lands in the server's `backups.dir` — `<data>/backups` in the
bundle (`~/Library/Application Support/Histmersion/backups` on macOS,
`~/.local/share/histmersion/backups` on Linux). After each dump only the newest `backups.keep`
archives stay.

```bash
histmersion backup                      # dump on the server; prints file, size, sha256, duration
histmersion backup --download .         # …and stream a copy into the current directory
histmersion backup status               # inspect the most recent backup
histmersion backups                     # what is on the server, newest first
histmersion backups download histmersion-20260825T145112Z.dump --output saved.dump
```

Names are `histmersion-<UTC timestamp>.dump` (e.g. `histmersion-20260825T145112Z.dump`), so they sort
chronologically. Only names of that form are ever deleted to honour `backups.keep`. To **pin** a backup,
so that no later backup deletes it, rename it with a `pinned-` prefix in the backups directory
(`pinned-histmersion-20260825T145112Z.dump`); it is still listed, downloaded and restored by its new name.
The backups a merge apply or a bundle import takes before writing delete nothing. The dump is written to a `.part` file and moved into place only on success, so a
listing never shows a half-written archive. `backup` is also an **MCP tool** — an agent can save the
state before a bulk reseed. There is deliberately no `restore` MCP tool: it destroys data.

The CLI follows a running backup until it completes or `cli.follow-timeout-seconds` expires. A timeout
leaves the server working and exits with outcome unknown; `backup status` shows how it ends. Local
downloads preserve existing files and publish their `.part` file only after the stream completes.

### Restoring

```bash
histmersion restore histmersion-20260825T145112Z.dump --force     # asks for confirmation unless --yes
```

- Choose a file from `GET /api/backups`. Paths and `..` are refused. The server checks the archive
  header, directory and digest before replacing any rows, and checks its digest again before running it.
- Restoring **replaces what is there**, so it refuses to run while the database still holds sources
  unless you pass `--force`. An empty database needs no flag.
- The server drains admitted requests, workers and database connections before it starts.
  New database operations answer **503** during the drain and restore. `histmersion maintenance status`
  remains available with `settings.read`. A drain deadline leaves the original database in use.
- The archive is loaded into a **scratch database** beside yours (`<name>_restoring`), with
  `backups.restore-jobs` parallel `pg_restore` jobs. Your database is not touched while it loads.
- The scratch copy is then checked: every table, index and constraint the archive lists must exist, and
  its schema must be one this app reads (the adopted 116 or newer, and not newer than this app knows).
  An archive from an older or newer app is refused here, with your database unchanged.
- Only a complete, checked copy is swapped in: the server renames your database to `<name>_replaced`
  and the scratch copy to `<name>`, in one step. **The replaced database is kept**, so nothing written
  since the backup is lost; the response names it. It stays until the next restore, so it takes as much
  disk space as your database. To free that space sooner, once the restored corpus looks right, connect
  `psql` to another database of the same server (for example `postgres`) and run
  `DROP DATABASE "<name>_replaced";`. The next restore drops the previous `<name>_replaced` before it swaps;
  a database of that name that a restore did not make is never dropped, and the restore refuses.
- Any `pg_restore` error fails the restore, except the version-skew noise of a newer `pg_restore`
  (a `SET` of a setting the server does not know, a comment on an extension, the `public` schema
  existing); those come back as `warnings`.
- A restore that outlives `backups.restore-timeout-seconds` (4 hours by default; a live-size archive
  takes about 10 minutes) is stopped, and the scratch copy is dropped.
- Afterwards the server validates the adopted migration chain, reapplies database settings and read-only
  grants, evicts pooled connections, checks the instance lock and reconciles interrupted jobs.
  Queued work from the previous database cannot write into the restored one.

A failed restore leaves your database as it was: the scratch copy is dropped and the response says why.
A successful response reports the resulting source count and schema, the name of the kept database and
any tool and reconciliation warnings. The restore needs room for a second copy of the database, and the
database user must be allowed to create databases (the bundled one is).

### Vacuum and reindex

```bash
histmersion maintenance vacuum --analyze --table sources --table findings
histmersion maintenance vacuum --no-wait
histmersion maintenance status
histmersion reindex --limit 100
histmersion reindex --after zzalpha2001_storm --limit 100
```

Vacuum accepts registered tables that exist in the database, uses the configured table list when omitted,
and runs one table at a time outside a transaction. The CLI follows its job by default. `--no-wait` returns
the queued job immediately. Progress records dead rows, physical bytes and elapsed time for each table.
Backup, restore, vacuum and reindex share one exclusive permit.

Reindex rebuilds a bounded slice in citekey order. Continue from `lastCitekey` while `remaining` is positive.
The character budget is `limits.reindex-chars`; a source larger than the budget still makes progress.

To restore into a completely fresh database, set the old data directory aside and let the server
create a new one. On macOS (`<data>` = `~/Library/Application Support/Histmersion`; Linux:
`~/.local/share/histmersion`):

```bash
just stop                                             # the server stops Postgres and the converter with it
mv "$HOME/Library/Application Support/Histmersion" "$HOME/Library/Application Support/Histmersion.old"
mkdir -p "$HOME/Library/Application Support/Histmersion/logs"    # the service writes its log here
just start                                            # first start: initdb, then Flyway builds an empty schema
cp "$HOME/Library/Application Support/Histmersion.old/backups/histmersion-20260825T145112Z.dump" \
   "$HOME/Library/Application Support/Histmersion/backups/"
histmersion restore histmersion-20260825T145112Z.dump  # an empty database needs no --force
```

Delete `Histmersion.old` once the restored corpus looks right.

### The endpoints and the config

| method | path | body | returns |
|---|---|---|---|
| `POST` | `/api/backup` | — | backup status: running, done or failed, with file and completion details |
| `GET` | `/api/backup/status` | — | most recent backup status |
| `GET` | `/api/backups` | — | `[BackupInfo{file, bytes, createdAt}]`, newest first |
| `GET` | `/api/backups/{file}` | — | the archive itself, streamed |
| `POST` | `/api/maintenance/vacuum` | `VacuumRequest{analyze, tables[]}` | `JobInfo` of a `vacuum` job (follow it with `GET /api/jobs/{id}`); `tables` empty = `maintenance.vacuum-tables` |
| `POST` | `/api/restore` | `RestoreRequest{file, force}` | `RestoreResult{file, schemaVersion, sourcesBefore, sourcesAfter, durationMs, warnings[]}` |

### Merge sessions and history on next

`histmersion merge plan <file-or-sha256>` uploads a local bundle by streaming it, or plans a bundle already
kept by the server. `--resolutions choices.yaml` reads a local YAML file; repeated `--resolve issue=decision`
flags override it, and `--editions merge|separate` overrides its policy. `--write-template choices.yaml`
writes the editable template returned by the plan. `--json` returns the complete typed response. Planning
does not save a session or change collection records. The Markdown response includes every issue, match
and information line; `--all` is also accepted.

| operation | REST | CLI / MCP |
|---|---|---|
| plan a kept bundle | `POST /api/merge/plan` | `merge plan`; `merge_plan` with the request in `body` |
| read saved choices | `GET /api/merge/sessions/{bundle}` | `merge session <sha256>`; `merge_session` |
| save choices | `PUT /api/merge/sessions/{bundle}` with `{expected, resolutions}` | `merge session put <sha256> --body …`; no MCP mutation |
| parse YAML | `POST /api/merge/resolutions` with a text body | `merge resolutions --body 'resolve: {}'`; `merge_resolutions` with the YAML string in `body` |
| list histories | `GET /api/merges?limit=…` | `merge list`; `merges` with `action: list` |
| show a history | `GET /api/merges/{id-or-prefix}` | `merge show <id-or-prefix>`; `merges` with `action: show, id: …` |
| read ledger | `GET /api/merges/ledger?uid=…&merge=…&limit=…` | `merge ledger`; `merges` with `action: ledger, uid: …, id: …` |

A session read returns its `updatedAt` revision. Send that revision as `expected` when saving; send null
for a session that has never been saved. A stale revision is refused with 409. History reads require
settings-read authority, and saving requires settings-write authority. Limits must be positive. List
responses contain a `merges` array; show responses distinguish imported and applied reports. Ledger
reads accept a UID, a current or former source key, or a unique merge-id prefix. A supplied merge id is
checked even when a UID selects the rows. Unknown or ambiguous references and unreadable stored reports
are explicit refusals.

| key | env | default | meaning |
|---|---|---|---|
| `backups.dir` | `HISTMERSION_BACKUPS_DIR` | `backups` (bundle: `<data>/backups`) | server-side directory for the archives |
| `backups.pg-bin-dir` | `HISTMERSION_PG_BIN_DIR` | `` (use `PATH`; bundle: `<home>/pg/bin`) | directory holding `pg_dump`/`pg_restore` when they are off `PATH` |
| `backups.keep` | `HISTMERSION_BACKUPS_KEEP` | `5` | archives kept after a dump, newest first; `0` keeps every one |
| `backups.timeout-seconds` | — | `1800` | a dump that outlives this is killed rather than hanging the request |
| `backups.restore-timeout-seconds` | `HISTMERSION_RESTORE_TIMEOUT_SECONDS` | `14400` | a restore still loading its scratch copy after this is stopped; your database stays as it was |
| `backups.restore-jobs` | `HISTMERSION_RESTORE_JOBS` | `4` | parallel `pg_restore` jobs loading the scratch copy |
| `maintenance.vacuum-tables` | `HISTMERSION_MAINTENANCE_VACUUM_TABLES` | `places,place_names,place_links,place_descriptions,place_footprints,place_relations,finding_places,findings` | what `histmersion maintenance vacuum` covers when no `--table` is named |


### `pg_dump` has to be there, and its version matters

The bundle carries **`pg_dump`/`pg_restore` 18** in `<home>/pg/bin`, beside the Postgres 18 they
dump, and the server uses them without configuration. `sbt server/run` without the bundle runtime
needs the client tools locally:

```bash
brew install libpq                                   # macOS: keg-only, so not on PATH
export HISTMERSION_PG_BIN_DIR=/opt/homebrew/opt/libpq/bin  # …which is what this points at
```

If they are missing, `histmersion backup` says so and does nothing else. Mind the **major version**:
homebrew's libpq is newer than the server, and a `pg_restore` newer than the target Postgres emits
`SET transaction_timeout`, which Postgres < 17 rejects — the data restores fine, and the skipped
statement is reported as a warning. Matching versions (as in the bundle) produce none.

The DB-gated integration test (`com.histmersion.server.BackupRestoreSuite`) exercises exactly this path —
backup, download, drop a source, `restore --force`, find it again — and skips with a reason when
`HISTMERSION_TEST_DB_URL` or the client tools are absent.

Manual escape hatch, if the server itself will not start: stop the service, start the cluster by
hand with the bundle's own tools, dump it, stop it again (macOS paths; on Linux the bundle is
`~/.local/opt/histmersion` and the data `~/.local/share/histmersion`):

```bash
just stop
pg="$HOME/Applications/Histmersion/pg/bin"; data="$HOME/Library/Application Support/Histmersion"
"$pg/pg_ctl" -D "$data/pg" -l "$data/logs/postgres.log" -w \
  -o "-p 5433 -c listen_addresses=127.0.0.1 -c unix_socket_directories=''" start
PGPASSWORD=histmersion "$pg/pg_dump" -h 127.0.0.1 -p 5433 -U histmersion -d histmersion -Fc -f histmersion.dump
"$pg/pg_ctl" -D "$data/pg" -m fast -w stop
```

The password is `db.password` (`HISTMERSION_DB_PASS`, default `histmersion`), which the cluster was
initialised with.

## Portable bundles

A third way to carry a collection, built to be **merged** rather than restored: a `.hmx` bundle is a lossless,
logical export of the database content — sources with their OCR bodies and stored originals,
findings, edges, assessments, aliases, articles with their versions, old slugs and review ledgers, assets
(a figure with its page and file addresses, author, credit, licence link and retrieval time), asset
links, attestations, events (with what the catalogues say about them, the sources proposed or decided as
discussing them, and the corrections made by hand), goals (with their approved plan, run cap, links and
schedules), the queues, the places and named periods this collection added itself, the site types
refined for any place, the corrections of gazetteer places (overrides of a kind, span or point, places
removed, old ids that point at a gazetteer place), personal notes, bookmarks and read marks, and the
tombstones of what was deleted — that keeps every row's **identity**. A correction applies only to a
gazetteer place the receiving collection holds (a removal is recorded only when it holds none), and an
override that arrives places that place's findings again, as setting it here does; the later of two
versions of a note, bookmark, read mark or override wins; a bookmark or read mark of an item already marked
here is that same mark, kept under its id here, and one of a source or article the merge folds into one
here follows it. Calibre is not in it: `calibre_id` is a per-machine pointer, and a merged
instance rebuilds its Calibre library from the stored originals with `calibre sync --apply`.

```bash
histmersion bundle instance                        # read the collection's identity and current label
histmersion bundle instance set --label work        # name an unlabelled collection
histmersion bundle instance set --expected work --label home  # refuse if the label changed meanwhile
histmersion bundle export --output work.hmx         # stream the bundle into a new local file as the server writes it
histmersion bundle export --output delta.hmx --since 2026-10-03T09:12:00.123456Z   # changes after a previous asOf
histmersion bundle stage --output work.hmx          # keep a copy on the server by its digest, then download it
histmersion bundle verify work.hmx                 # format, schema, checksums, revs, blobs — every problem listed
histmersion bundle upload work.hmx                 # verify before keeping a content-addressed server copy
histmersion merge plan work.hmx                    # every match and every issue, in one run (writes nothing)
histmersion merge plan work.hmx --write-template r.yaml   # a resolution file listing every issue
histmersion merge plan work.hmx --resolutions r.yaml --resolve S-3c1e7a2b=keep-left   # what remains
histmersion bundle import work.hmx --dry-run       # what an import would do
histmersion bundle import work.hmx --resolutions r.yaml   # a backup first, then one transaction; refused (nothing written) on any problem or open issue
histmersion merge apply work.hmx --resolutions r.yaml --plan 7c41e9a2   # the reviewed plan, folds included: a backup, then one transaction
histmersion merge list                             # what was merged, from where, with which plan and backup
histmersion merge show 0193f1c4                    # one merge's report, resolutions and remembered decisions
histmersion merge ledger --uid guterbock1997_hittite   # where a record came from; the merged-away uids that redirect to it
```

Export is an explicit action: `POST /api/bundle?since=…` answers with the compressed archive itself,
streamed as the server writes it and kept nowhere on the server. The first bytes leave at once, and
more follow after every page of records the server reads, so neither the server's request timeout,
a proxy's idle cut nor the CLI's read timeout empties the reply of a long cold export. The archive
lists every entry in its manifest, which comes first, so the entries themselves follow only once
every entry has been read (ADR 0128). A failure part-way ends the stream without its last chunk:
the CLI reports the download failed, and `bundle verify` refuses the partial file. `POST
/api/bundle/stage?since=…` instead keeps the archive on the server and returns its `sha256`,
`bytes`, manifest and cleanup problems; `GET /api/bundles/{sha256}` downloads a staged or uploaded
archive without creating or pruning files. `POST /api/bundle/verify` and `/api/bundle/upload` take
the file as a streamed binary body; verify returns `ok`, the manifest, `blobsChecked` and problems.
A failed verification exits unsuccessfully in the CLI, including with `--json`. Upload publishes
nothing unless verification succeeds, and uploading identical bytes again reuses the kept file.
These operations have no MCP tools. Reading identity, downloading and verifying require
`settings.read`; exporting, staging, uploading and changing labels require `settings.write`.

`GET /api/instance` reads identity. `PUT /api/instance` takes `{"expected":"work","label":"home"}`;
a stale expected label returns a conflict. Use JSON `null` for an absent expected label or to clear
the label, for example `bundle instance set --body '{"expected":"home","label":null}'`.
Unknown request fields are refused. The instance id and creation time remain unchanged.

The rewrite's owner contributions are scheduled in M8 S5. Until they are bound, production export
refuses with `bundle/MissingBinding` before creating an export directory; a bundle carrying records
also cannot pass verification. The container and transport tests do not establish nonempty collection parity.

Bundle settings reload between operations. `histmersion.bundles.dir` selects the server directory;
`stale-minutes` (default `60`) expires export caches and leased staging files on the next successful
export, while uploaded bundles remain kept. Unrecognised staging directories are retained and reported.
The limits are `page-size` (`256`), `chunk-bytes` (`65536`), `max-bytes` (`17179869184`),
`record-bytes` (`16777216`) and `manifest-bytes` (`1048576`). Their environment variables are
`HISTMERSION_BUNDLES_DIR`, `HISTMERSION_BUNDLES_STALE_MINUTES`, `HISTMERSION_BUNDLES_PAGE_SIZE`,
`HISTMERSION_BUNDLES_CHUNK_BYTES`, `HISTMERSION_BUNDLES_MAX_BYTES`,
`HISTMERSION_BUNDLES_RECORD_BYTES` and `HISTMERSION_BUNDLES_MANIFEST_BYTES`.

The same review on a screen: **Library › Add sources › Merge another collection** in the web UI (`/library/merge`) uploads a bundle,
shows its plan — the issues grouped, open ones first, with a counter — and decides each in place: a
source pair as a field table (here | result | bundle) with the score's evidence, an article as a
three-way view (here | common version | bundle) with an editor for the merged text, a place or an
event as both geometries on a map and both spans on one axis. Each decision is kept on the server
(`merge_sessions`, so a reload or another browser carries on) and the plan is made again at once;
the decisions download as the resolution file the CLI reads (a merged text goes along in its
`texts:`), and one written by the CLI uploads. *Apply* sits behind the write key and a
confirmation, posts the plan hash just reviewed and follows the apply job — its backup first — to the
report.

- **Identity.** Every row a bundle carries has a `uid` (UUIDv7) and an `origin` (the instance that
  created it); a citekey or slug is only a label — `rename` keeps the uid. A delete, cascades
  included, leaves a tombstone, so a deletion travels too.
- **Creators.** A record carries its `creator` ([Who created a record](../exploring/who-created-what.md)),
  and an import writes it on the rows it adds; a row already here keeps its own. The creator is not
  part of the `rev`. Bundles that carry creators are format 2. A format 1 bundle still imports, its
  rows as `unknown`, and a build that reads only format 1 refuses a format 2 bundle rather than drop
  the creators.
- **The file.** A gzip'd tar: `manifest.json` (format and schema version, the exporting instance,
  `since`/`asOf`, a checksum per file, a fingerprint of the gazetteer and periods), one NDJSON file
  per kind (one canonical JSON line per row, with a `rev` = the sha256 of its content), and
  content-addressed `blobs/sha256/…` for OCR bodies, version bodies, asset bytes and originals,
  streamed so the size of a bundle never matters to memory. The gazetteer and the named periods every
  instance seeds from the same files (`histmersion init`, `places seed|fetch`, `periods seed|fetch`:
  `dataset = seed`) are not carried; what a person added (`places import`, `periods import`: `dataset =
  local`, the default) is, and merges like any record — one id with the same geometry and span is one
  place, a different one is a `place-differs` question (keep-left | keep-right) shown on a map; a place
  under another id with the same label and kind, and points within `merge.place-within-km` or shapes
  overlapping by `merge.place-overlap-at-least`, is one too, and the bundle's events follow it. Places
  and periods that existed before V052 count as seeds: re-import a file of your own with `--dataset
  local` to have it travel.
- **Import.** A bundle row is the local row with the same uid (or the one a redirect or the merge
  ledger maps it to), or a new one. Into an empty instance that is a copy (export → import → export
  gives the same bytes but for the manifest's instance); into the instance a bundle came from it
  changes nothing. Between two instances that share rows, the merge ledger remembers what was
  imported, so a row changed only over there is taken and a row changed only here is kept. A row
  deleted here is not brought back.
- **Years the old app wrote.** A bundle exported by the old app before `--correct-spans` ran may
  carry spans this one does not read: a year 0, or a start before −10,000,000. Reading the bundle
  corrects them with the same rule as `--correct-spans` (a start at 0 becomes 1, an end at 0 becomes
  −1, a start before −10,000,000 becomes −10,000,000), and every correction is listed in the plan's
  and the import's `notes` by file, line and field. A span no correction makes readable (only year
  0, an end after 1,000,000, an end before its start) refuses the bundle with `bundle/UncorrectableSpan`
  naming the line. Places, periods, assets and goals keep an open start or end as it is; a source, a
  finding or an article keeps only a closed period, so one with an open bound refuses the bundle with
  `bundle/OpenSpan` naming the line. Seeding a note whose period has only a start or only an end is
  refused the same way (`note/OpenPeriod`), rather than read as no period.
- **What an import cannot keep is said.** A link to a record that is neither here nor in the bundle
  (an edge from a source, an event's parent or its edges, a goal's parent; usually from a `--since`
  bundle) is left out, and each one is a line of the plan's and the import's `notes`. An edge of a
  kind this version does not know refuses the bundle (`bundle/InvalidRecord`). A goal or queue item
  carrying fields this version has no place for (in its plan or its creator, say) is imported without
  them, and the `notes` name every such field by file, line and path.
- **The merge plan.** `merge plan` matches the bundle's other sources against this collection's —
  a strong key (the same DOI, original file or ISBN) decides; else a weighted score over title,
  authors (name forms, order and diacritics folded), year, venue, OCR body (MinHash) and old
  citekeys — and lists **every** issue in one run, each with a stable id: possibly the same work
  (`map:<citekey>` or `both`), one citekey for two works, fields that differ in a pair to be merged
  (DOI, year, status, title, authors, summary, notes, period, OCR body), rows changed on both sides
  or deleted there and changed here, articles that diverged, labels a different record has, old
  citekeys that name a different source. An issue that exists only under one answer to another is
  listed as conditional (`if S-… = map`). Decisions go in a resolution file (`--write-template`
  starts one); an id whose records changed is reported as stale, never re-applied. `bundle import`
  refuses while an issue is open, and carries out what it can (`keep-left`/`keep-right` on a
  conflict, `keep-left` on a taken label, `both`). Left is always this collection, right the bundle.
  The matcher's weights and thresholds are `merge.*`.
- **What a merged pair owns.** Inside a pair of sources that are one, the findings are matched (the
  same claim, time and place fold into one, tags unioned and the more cautious confidence kept; a
  near duplicate is kept beside it unless decided `merge`; the rest are numbered after the
  survivor's last), figures with the same bytes are one (a taken name gets the other collection's
  label), and attestations are re-anchored by their quote, prefix and suffix into the OCR body the
  merge keeps — one that cannot be is a blocking `drop | keep-unanchored` question, under each
  alternative of the body question. Edges are re-pointed through the merge (a self-loop dropped).
  An article both sides changed merges three-way against the newest version both histories hold
  (clean: automatic and queued for review; conflicting: `keep-left | keep-right | both | file:`), or
  fast-forwards when one text is a version of the other; `[[citekey]]` links in the bundle's articles
  follow the merge. A goal, a queue item (`acquire`/`tasks`, same text) or an event dated alike on both
  sides is one — and so are two events under different ids with the same label, dates sharing a year
  and the same place. A goal that is one keeps the links of both and this collection's schedules (a
  difference is reported; a schedule brought in by a merge joins the goal's watcher, created paused,
  which keeps its own cron),
  and takes the plan approved later — two plans and neither known to be newer is a
  `goal-plan-differs` question. A rename made over there (an article slug, an event id, a goal slug, as
  a citekey) is followed; an old slug, event id, goal slug or place id keeps resolving (`article
  rename`, `events rename`, `goals rename`, `places rename` keep the alias too), and the old labels
  travel — one that names another record here is left out and said.
- **Apply.** `merge apply` plans again and refuses unless nothing is open and the plan is the one
  reviewed (`--plan <hash>`); then takes a backup (`histmersion backup`'s `pg_dump`), and in one
  transaction writes the merge — the bundle's uid of every folded record a redirect to the survivor,
  its citekey an old citekey of it, the ledger, a `/review-article` task per merged article, a `log`
  entry — and plans once more: the report says the merge left 0 changes. Applying the same bundle
  again changes nothing; every decision carried out is remembered, so the next plan of an unchanged
  record does not ask again. The apply runs as a background job (`GET /api/merge/apply/{job}`; the CLI
  follows it), so a large collection's backup does not time the request out. Not an MCP tool:
  applying a merge is a person's call, like a restore.

| key | env | default | meaning |
|---|---|---|---|
| `bundles.dir` | `HISTMERSION_BUNDLES_DIR` | `bundles` (bundle: `<data>/bundles`) | server-side scratch where an export is built before its download |
| `bundles.stale-minutes` | `HISTMERSION_BUNDLES_STALE_MINUTES` | `60` | a finished export — or an uploaded bundle not planned or imported since — older than this is deleted by the next export or upload |
| `merge-history.list-limit` | `HISTMERSION_MERGE_HISTORY_LIST_LIMIT` | `50` | default number of merge histories listed when no limit is supplied |
| `merge-history.ledger-limit` | `HISTMERSION_MERGE_HISTORY_LEDGER_LIMIT` | `200` | default number of ledger entries returned when no limit is supplied |
| `merge-history.queue-label-chars` | `HISTMERSION_MERGE_HISTORY_QUEUE_LABEL_CHARS` | `60` | Unicode characters retained from a queue item's text in ledger labels |
| `merge.auto-merge` | `HISTMERSION_MERGE_AUTO` | `14` | a score at or above this, with no hard flag (two DOIs, years more than one apart), merges without asking |
| `merge.new-at-most` | `HISTMERSION_MERGE_NEW_AT_MOST` | `4` | a score at or below this is a different work; in between, the user decides |
| `merge.minhash-size` | `HISTMERSION_MERGE_MINHASH_SIZE` | `64` | hash functions per OCR-body sketch |
| `merge.finding-near-at-least` | `HISTMERSION_MERGE_FINDING_NEAR_AT_LEAST` | `0.6` | two findings of a merged pair whose claim words overlap this much (Jaccard, periods overlapping) are near-duplicates: kept apart unless the user says `merge` |
| `merge.finding-within-km` | `HISTMERSION_MERGE_FINDING_WITHIN_KM` | `50` | two findings of a merged pair this close are at the same place |
| `merge.place-within-km` | `HISTMERSION_MERGE_PLACE_WITHIN_KM` | `5` | a bundle's place with no id here is the same as a place here with its label and kind when the two points are this close |
| `merge.place-overlap-at-least` | `HISTMERSION_MERGE_PLACE_OVERLAP_AT_LEAST` | `0.8` | …or when the two shapes overlap this much (intersection over union) |
| `merge.apply-wait-seconds` | `HISTMERSION_MERGE_APPLY_WAIT_SECONDS` | `20` | how long `POST /api/merge/apply` waits before it answers `running` with the job to follow |
| `merge.weights.*` | `HISTMERSION_MERGE_W_*` | see `reference.conf` | the score's weight per field comparison (title, authors, year, venue, body, old citekey) |
