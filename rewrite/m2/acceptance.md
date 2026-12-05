# M2 acceptance (started 2026-12-05, lane 1)

The M2 row of `../roadmap.md` (`personal`, the template slice: bookmarks, notes, reading, seen and `Referable`, end
to end through REST, MCP, CLI and web), item by item: the evidence that it holds on `next`, what is in flight, and what
is missing and why. "CI" is the `next` workflow.

## 1. The acceptance criteria

| criterion | evidence | state |
|---|---|---|
| the personal lines of every inventory | §2 | in flight |
| contract suites on both twins | `BookmarkServiceContract`, `NoteServiceContract`, `ReadingServiceContract`, `SeenServiceContract` (personal-infra), each run on the `InMemory` service and on Postgres (`Postgres…ServiceSuite`, test cluster) | met for the services (#254, #264); the surface's handler suites come with the composition |
| read equivalence for the personal operations | the live copy of `../m1/acceptance.md` §2 holds `bookmarks`, `notes`, `read_marks`, `ui_seen`; the comparison runs once the operations are served | missing: the operations are not in the composition yet |

## 2. The inventory lines

| line | model and store | wire and surface | composition (REST) | MCP, CLI | web |
|---|---|---|---|---|---|
| `/api/bookmarks` GET POST, `/api/bookmarks/{id}` PATCH DELETE; MCP `bookmarks`; CLI `bookmarks list add rm` | met (#254, #264; the owner from the principal) | built: `PersonalOperations` Bookmarks, AddBookmark, EditBookmark, RemoveBookmark; `MarksControllers`, `MarksHandlers` | missing: the transactor and the instance's origin in the server's main | waits for lane 2's projections | waits for lane 2's web shell |
| `/api/notes` GET POST, `/api/notes/{id}` GET PATCH DELETE; MCP `notes`; CLI `notes list show add edit rm` | met (#254, #264) | missing | missing | waits | waits |
| `/api/reading` GET PUT, `/api/reading/opened` POST, `/api/reading/unread` GET | met (#254, #264; `Readable` implementations come with M3 and M5) | missing | missing | waits | waits |
| `/api/ui/seen/{board}` POST | met (#254) | missing | missing | waits | waits |
| `histmersion.personal.list-limit` | — | the controllers take the default `Paging.Size` | missing: the config part (#269) and its reader | — | — |
