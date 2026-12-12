# M2 acceptance (started 2026-12-05, lane 1; audited against `next` on 2026-12-12)

The M2 row of `../roadmap.md` (`personal`, the template slice: bookmarks, notes, reading, seen and `Referable`, end
to end through REST, MCP, CLI and web), item by item: the evidence that it holds on `next`, what is in flight, and what
is missing and why. "CI" is the `next` workflow.

Status on 2026-12-12: bookmarks, notes and reading are served on REST, MCP and the CLI; the sources' `Readable` (M3
S4) and the articles' (`server.views.ArticleReadable`, M5 R1, #450, #474) are registered. The side-by-side reads,
the unread pages of sources and articles included, were re-run on the newest backup (§4): equal but for one page of
articles that holds a stored period ending in year 0, which D5 (a) refuses (the owner's decision; the live row needs
the correction M3 made to the sources). `POST /api/ui/seen/{board}` is served over the personal seen marks (§3).
Left: the web pages (none on `next`; M10).

## 1. The acceptance criteria

| criterion | evidence | state |
|---|---|---|
| the personal lines of every inventory | §3 | not met: every line is served on the surfaces master offered it on, `/api/ui/seen/{board}` included (2026-12-12); the web lines wait for M10 |
| contract suites on both twins | `BookmarkServiceContract`, `NoteServiceContract`, `ReadingServiceContract`, `SeenServiceContract` (personal-infra), each run on the `InMemory` service and on Postgres (`Postgres…ServiceSuite`, test cluster) | met for the services (#254, #264) and the instance's origin (`OriginServiceContract`, util-identity-infra); the bookmarks' handlers over `InMemory` (`MarksHandlersSuite`, personal-surface) and over HTTP (`ListenerSuite`, server) |
| read equivalence for the personal operations | the live copy of `../m1/acceptance.md` §2 holds `bookmarks`, `notes`, `read_marks`, `ui_seen`; the comparison runs once the operations are served | met, but for the one year-0 row (D5): the bookmarks and notes are served; their `openapi.json` paths are compared with master's (`OpenApiContractSuite.bookmarks`, `.notes`). On the live backup of 2026-12-04 (personal tables restored by `scripts/dev/data-check.sh`): 0 bookmarks, 0 notes, 3 read marks; the server on it answers `[]` for both lists, Flyway applying nothing. Side by side (§2): met for every personal read on today's data except the unread page, which waits for the sources' and articles' `Readable` (M3, M5). Re-run on 2026-12-12 (§4) with both `Readable`s registered and with marks of every shape written through master: 662 reads, every one equal or differing only as `../migration.md` §6 records, except the one page of articles holding a period that ends in year 0 (D5 (a), a data correction) |

## 2. Read equivalence, side by side (2026-12-05)

The copy: the live backup `histmersion-20261204T204939Z.dump` restored by `scripts/dev/data-check.sh <dump> 55473
bookmarks notes read_marks ui_seen instance sources articles` (`HISTMERSION_PG_BIN` = the install's `pg/bin`) into
`histmersion_datacheck_test`: history 109–116, 0 bookmarks, 0 notes, 3 read marks (all opened, none read: one source,
two articles), 1,344 sources, 1,371 articles. Master's server: the installed native binary, run with `HOME`, the data,
cache, init-data and backup directories in a scratch folder, an empty `HISTMERSION_CONFIG`, `HISTMERSION_RUNTIME=false`,
agents off, port 18474 (Flyway "up to date"); stopped, then next's (`sbt server/run` at c0313aec4 + the note tidying,
an empty `HISTMERSION_CONFIG_DIR`, port 18475; Flyway "up to date"). The same GETs to both, bodies compared byte for byte:

| request | status | body |
|---|---|---|
| `/api/bookmarks`, `/api/notes` | 200, 200 | equal (`[]`) |
| `/api/reading`, `?show=opened`, `?show=all`, `?kind=article&show=opened` | 200 each | equal, titles and times included (`[]` for read; the three opened marks, latest first) |
| `/api/reading/unread?limit=3`, `?kind=article&limit=3` | 200, 200 | differ: master lists the unread sources (total 1,344) and articles (1,371); next answers an empty page until the sources' `Readable` (M3) and the articles' (M5) are registered |
| `/api/reading?show=bogus` | 400, 400 | differ as §6 records for every `Error` (`outcome` for `code`, no `data`); next's problem is the registry's generic `request.Mismatched` where master named the field `show` and its words: open for lane 2's decode answers |
| `/api/reading?kind=view` | 400, 400 | differ: master `Invalid.Unknown` (an item kind), next `target.NotAnItem` (§6, the reading line) |

Both copies were dropped afterwards, with the scratch data folder master's server wrote.

## 3. The inventory lines

| line | model and store | wire and surface | composition (REST) | MCP, CLI | web |
|---|---|---|---|---|---|
| `/api/bookmarks` GET POST, `/api/bookmarks/{id}` PATCH DELETE; MCP `bookmarks`; CLI `bookmarks list add rm` | met (#254, #264; the owner from the principal) | built: `PersonalOperations` Bookmarks, AddBookmark, EditBookmark, RemoveBookmark; `MarksControllers`, `MarksHandlers` | met: `Composition` serves `PersonalOperations` (the main over Postgres, the instance's origin read through `OriginService`; `TestComposition` over `InMemory`) | met (#301, #303): the list is an MCP tool, the writes REST and CLI only (`Surfaces.Only`, "an agent reads them and never changes them"); the CLI's words are master's (#291), and the native CLI ran `bookmarks list` (`../m1/acceptance.md` §4) | not built: no personal page in `web` on 2026-12-12 (M10) |
| `/api/notes` GET POST, `/api/notes/{id}` GET PATCH DELETE; MCP `notes`; CLI `notes list show add edit rm` | met (#254, #264; `NoteService.find`, a removal answers the note, an edit without `ifUpdatedAt` replaces the note as it is) | built: `PersonalOperations` Notes, ShowNote, AddNote, EditNote, RemoveNote in `MarksControllers`/`MarksHandlers`; master's tidying of the text (CRLF to LF, trailing blanks dropped, a blank text refused, at most `histmersion.personal.note-length` characters, 50,000) is `Note.Written.tidied` into a `Note.Body` that cannot be blank or end in a blank (`NoteSuite`, `MarksHandlersSuite`; a stored untidy body is counted by the data check, `PersonalTablesSuite`) | met (`ListenerSuite`, `OpenApiContractSuite.notes`) | met (#301, #303): the list and one note are MCP tools, the writes REST and CLI only | not built (M10) |
| `/api/reading` GET PUT, `/api/reading/opened` POST, `/api/reading/unread` GET | met (#254, #264; `Readable` implementations come with M3 and M5) | built: `PersonalOperations` Reading, MarkRead, MarkOpened, Unread (`MarksHandlersSuite`) | met: served (`Readables.none` until M3/M5, so the unread page was empty; since then `server/PersonalOwners` registers `Source.Readable` and `ArticleReadable`), over HTTP (`ListenerSuite`: a source marked read and listed, a place unreadable, a period no item), the three paths compared with master's (`OpenApiContractSuite.reading`; master refuses a view, a point or a period as unreadable, next as no item) | met: REST and CLI only (`Surfaces.Only`: master offered no agent a reading tool) | not built (M10) |
| `/api/ui/seen/{board}` POST | met (#254); the page's five boards are `Seen.Window`, a board read trimmed and in lower case as master read it (`SeenSuite`) | built: `PersonalOperations.MarkSeen` (`mark_seen`), `MarksControllers.markSeen`, the answer every board with its mark (`Seen.marked`); `MarksHandlersSuite` replays master's `UiNoticesHttpSuite` steps over `InMemory` (marked now, an older `at` changes nothing, a later one moves it, an unknown board refused, `personal.write` needed, anonymous refused) | met: `Composition` serves it over `SeenService` (Postgres in the main, `InMemory` in `TestComposition`); `ListenerSuite` replays master's HTTP steps (200, 200, 200; `jobs` 400 with master's sentence; `{"at":"yesterday"}` 400; `tasks/x` 404; a reader 403). Master's `openapi.json` snapshot has no `/api/ui/*` path, so no oracle answer to compare; the answer lacks master's counts until their owners land (`../migration.md` §6) | met: REST only, as on master (`Surfaces.Only`, its reason written) | not built (M10) |
| `histmersion.personal.note-length` | `Note.Length`, `Note.Written.tidied` | the controllers take the longest note through `Live` | met: `reference.conf` (50000, `HISTMERSION_PERSONAL_NOTE_LENGTH`), `SettingsContractSuite.added`, `PersonalConfigSuite` (at least 1), the graph's node `personal.note-length` (`Composition.noteLength`) | — | — |
| `histmersion.personal.list-limit` | — | the controllers take the default `Paging.Size` | met: `reference.conf` (200, `HISTMERSION_PERSONAL_LIST_LIMIT`), `SettingsContractSuite.added`, `config.personal.PersonalConfig` (1–1000, `PersonalConfigSuite`); the hot graph's first node (`Composition.listLimit`, read through `Live`), rebuilt by a reload (`ReloadingSuite`; run by hand with `config.watch` on: the file changed, the log said "rebuilt personal.list-limit", the list shortened; a refused value left it as it was) | — | — |

## 4. Read equivalence on the copy, both `Readable`s registered (2026-12-12)

The copy: `histmersion-20261212T025347Z.dump` (the newest `histmersion backups` lists; 77 GiB free before the
restore), restored once by `scripts/dev/personal-read-equivalence.py` into `histmersion_m2personal_test` on port 55473:
the whole schema (history 109–116; neither server migrated anything) and the data of `bookmarks`, `notes`,
`read_marks`, `ui_seen`, `sources`, `source_aliases`, `articles`, `article_aliases`, `uid_aliases`, `tombstones`,
`alias_tombstones`, `instance` and `flyway_schema_history`: 0 bookmarks, 0 notes, 3 read marks (opened, none read),
5 seen boards, 1,378 sources, 78 source aliases, 1,518 articles. Master: the installed native server (built
2026-12-04), isolated as in `../m3/acceptance.md` §8 (own `HOME`, config, data, logs, spool and backup folders under
`target/`, runtime and agents off, upstreams on a closed loopback port), port 18482, started first; next: this branch's
runtime class path on the pinned JDK, isolated alike with its own instance-lock key, port 18483. Reads were trusted
loopback requests.

Two passes. **Restored**: the copy as it was. **Seeded**: then, through master's REST writes (so the rows are master's
own), 20 bookmarks (five sources with a label, five articles, a source by a former citekey, an event, a place, a
picture and a goal by keys the copy lacks, two points north-east and south-west, two views, one labelled, and a
period), 15 notes (on the sources, the articles, the four missing items and a point), 9 read marks and 5 articles
opened; the texts are fixed words the tool writes, never the copy's. Each pass sends both servers the same reads:
`/api/bookmarks` and `/api/notes` with every kind, a word the seeds hold and one nothing holds, every limit edge
(−1, 0, 1, 3, 200, 1,000, 100,000) and a malformed kind; the notes of every seeded item by `kind` and `id`; every note
by its id, a missing id and a malformed one; `/api/reading` with every kind and `show`; `/api/reading/unread` with every
kind and limit edge, offsets around the start and the end, and every page of 200 of both the sources' and the
articles' unread lists; MCP `bookmarks` and `notes` with master's argument names (`query`, `item`) translated, and
master's `notes` with `id` against next's `note`. Status and JSON compared exactly (member order immaterial; arrays,
numbers and booleans exact), the tools' Markdown byte for byte; any 500 fails.

| read | restored | seeded | differences left |
|---|---:|---:|---:|
| `GET /api/bookmarks` | 22 | 22 | 0 |
| `GET /api/notes` | 22 | 37 | 0 |
| `GET /api/notes/{id}` | 2 | 17 | 0 |
| `GET /api/reading` | 52 | 52 | 0 |
| `GET /api/reading/unread` (filters, edges) | 136 | 136 | 0 |
| `GET /api/reading/unread` (every page of 200) | 22 | 22 | 1 + 1 (D5) |
| MCP `bookmarks` | 22 | 22 | 0 |
| MCP `notes` | 22 | 37 | 0 |
| MCP `note` (master: `notes` with `id`) | 1 | 16 | 0 |
| **total** | **301** | **361** | **2** |

The unread totals: 1,378 sources and 1,518 articles on the copy, 1,374 and 1,515 after the seeds' read marks (one by a
former citekey). 108 answers per pass differ only as `../migration.md` §6 says: the wire `Error` `{outcome, problems}`
(103 refusals, equal in status) and an MCP refusal in next's problem sentences (5).

The two left are one difference: the page of the articles' unread list (offset 1,200) that holds the one article whose
stored period is `[-50000,1)`, an inclusive end of year 0. Master answers the page; next refuses it, 500 with
`database`/`Unreadable` (`articles.period`), as D5 (a) decided for the sources' and findings' year-0 ends (the owner,
2026-12-05, `../m3/acceptance.md` §2: refused, listed, never read as a default). It is a data correction in the live
database, as was made for those 2 sources and 11 findings; once made, a re-run of the tool shows no difference.

What the copy found, fixed on this branch:

- **The reading list's `kind` filter took an unreadable kind.** `GET /api/reading?kind=event` (place, picture, goal)
  answered `[]` where master refused it; `ReadingService.marks` now refuses it as `reading`/`Unreadable` on both twins,
  as the unread page and the writes did (`ReadingServiceContract`, `MarksHandlersSuite`).
- **The notes' `kind` filter took a view or a period**, which holds no note: `GET /api/notes?kind=view` and MCP
  `notes` answered an empty list where master refused it. `NoteService.list` refuses it as `note`/`Unattached`, the
  problem now naming the shape (`Note.Problem.Unattached(Target.Shape)`), on both twins (`NoteServiceContract`,
  `MarksHandlersSuite`).
- **The tools' Markdown described a mark that is no item in next's words**: `point · 37.97, 23.72 · -500–-400` where
  master wrote `place on the map · 37.97° N, 23.72° E · 500 BCE–400 BCE`, and `goal`, `view` for master's `research
  goal`, `saved view` (with `zoom 4`); a view's label was followed by its title. `PersonalMarkdown` renders master's
  words, degrees with their hemisphere, the zoom to one place and the years in eras (`PersonalMarkdownSuite`).

Latency (p50/p95, ms, master/next) on the seeded pass: bookmarks 1.6/2.9 and 4.7/8.4, notes 1.4/2.9 and 3.6/6.3,
reading 0.6/1.5 and 1.0/5.3, unread 2.0/4.6 and 3.1/9.1, an unread page of 200 3.2/4.7 and 7.4/8.2. Both servers were
stopped and the copy and its scratch tree dropped afterwards.

Reproduction, after `sbt --client 'server/compile; show server/Runtime/fullClasspath' > target/classpath.log`:

```bash
python3 scripts/dev/personal-read-equivalence.py run \
  --pg-bin "$HOME/Applications/Histmersion/pg/bin" \
  --backup "$HOME/Library/Application Support/Histmersion/backups/<newest>.dump" \
  --java "$JAVA_HOME/bin/java" --classpath-file target/classpath.log
python3 scripts/dev/test-personal-read-equivalence.py
```

`run` restores, starts master then next, compares the restored copy, seeds through master, compares again, and drops
the copy and its scratch tree whatever the outcome (`--keep` leaves them for inspection; `drop` removes them);
`restore`, `master`, `next`, `compare --label …`, `seed` and `drop` run the stages one by one.
