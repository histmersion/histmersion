# M2 acceptance (started 2026-12-05, lane 1; audited against `next` on 2026-12-12)

The M2 row of `../roadmap.md` (`personal`, the template slice: bookmarks, notes, reading, seen and `Referable`, end
to end through REST, MCP, CLI and web), item by item: the evidence that it holds on `next`, what is in flight, and what
is missing and why. "CI" is the `next` workflow.

Status on 2026-12-12: bookmarks, notes and reading are served on REST, MCP and the CLI; the sources' `Readable` (M3
S4) and the articles' (`server.views.ArticleReadable`, M5 R1, #450, #474) are registered. Left: the operation for
`POST /api/ui/seen/{board}` (its model and store exist), the web pages (none on `next`; M10), and the side-by-side
unread page of articles, not re-run since the articles' `Readable` landed.

## 1. The acceptance criteria

| criterion | evidence | state |
|---|---|---|
| the personal lines of every inventory | §3 | not met: every line but `/api/ui/seen/{board}` is served on its surfaces; the web lines wait for M10 |
| contract suites on both twins | `BookmarkServiceContract`, `NoteServiceContract`, `ReadingServiceContract`, `SeenServiceContract` (personal-infra), each run on the `InMemory` service and on Postgres (`Postgres…ServiceSuite`, test cluster) | met for the services (#254, #264) and the instance's origin (`OriginServiceContract`, util-identity-infra); the bookmarks' handlers over `InMemory` (`MarksHandlersSuite`, personal-surface) and over HTTP (`ListenerSuite`, server) |
| read equivalence for the personal operations | the live copy of `../m1/acceptance.md` §2 holds `bookmarks`, `notes`, `read_marks`, `ui_seen`; the comparison runs once the operations are served | in flight: the bookmarks and notes are served; their `openapi.json` paths are compared with master's (`OpenApiContractSuite.bookmarks`, `.notes`). On the live backup of 2026-12-04 (personal tables restored by `scripts/dev/data-check.sh`): 0 bookmarks, 0 notes, 3 read marks; the server on it answers `[]` for both lists, Flyway applying nothing. Side by side (§2): met for every personal read on today's data except the unread page, which waits for the sources' and articles' `Readable` (M3, M5). The sources' unread page was equal on the copy (`../m3/acceptance.md` §3); the articles' `Readable` is registered since M5 R1 (#474), and the articles' unread page has not been compared on a copy since (unverified) |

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
| `/api/ui/seen/{board}` POST | met (#254) | missing (2026-12-12: no operation in `PersonalOperations`) | missing | missing | not built (M10) |
| `histmersion.personal.note-length` | `Note.Length`, `Note.Written.tidied` | the controllers take the longest note through `Live` | met: `reference.conf` (50000, `HISTMERSION_PERSONAL_NOTE_LENGTH`), `SettingsContractSuite.added`, `PersonalConfigSuite` (at least 1), the graph's node `personal.note-length` (`Composition.noteLength`) | — | — |
| `histmersion.personal.list-limit` | — | the controllers take the default `Paging.Size` | met: `reference.conf` (200, `HISTMERSION_PERSONAL_LIST_LIMIT`), `SettingsContractSuite.added`, `config.personal.PersonalConfig` (1–1000, `PersonalConfigSuite`); the hot graph's first node (`Composition.listLimit`, read through `Live`), rebuilt by a reload (`ReloadingSuite`; run by hand with `config.watch` on: the file changed, the log said "rebuilt personal.list-limit", the list shortened; a refused value left it as it was) | — | — |
