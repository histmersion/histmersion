# M1 acceptance (2026-12-04, lane 1)

The M1 row of `../roadmap.md`, item by item: the evidence that it holds on `next`, what is in flight, and what is
missing and why. "CI" is the `next` workflow, as in `../m0/acceptance.md`.

## 1. The acceptance criteria

| criterion | evidence | state |
|---|---|---|
| `settings.json` matches | `SettingsContractSuite` (util-settings-config): master's 706 settings unchanged and in order; the settings the new app adds are listed once (`added`, `../migration.md` §6) | met for the catalogue; the settings page's operations come with lane 2's registry |
| the instance operations of `openapi.json` match | lane 2 (`server.instance` over the operation registry) | open |
| the new server starts on a restored live copy and Flyway applies nothing | §2 | met for the database layer; the full server waits for the composition |
| the data check reads every row of the util tables | §3 | met for jobs and identity (and personal, ahead of M2); `log_*` and `merge_*` have no check yet |
| the jobs' lifecycle table is proved | `util-jobs-verified`: M-VERIFY proves `Stage` (201 verification conditions valid with the stack of #245); `StageLawSuite` runs the shipped bytecode | met |

## 2. A restored live copy: Flyway applies nothing

The copy: the live backup `histmersion-20261204T204939Z.dump` (8.4 GB, taken by the owner), restored by
`scripts/dev/data-check.sh <dump> 55473 jobs bookmarks notes read_marks ui_seen instance uid_aliases tombstones
alias_tombstones` into `histmersion_datacheck_test` on the test cluster: the whole schema, the data of the tables listed
and the Flyway history. The code: the head of the stack #241 → #244 → #245 → #254 (`m2-personal-db` 4478ac99f).

- History: versions 109 110 111 112 113 115 116, the chain `next` ships, in the same order.
- Schema: equal to a fresh migrate of those versions except three extensions the live database carries and the chain
  never creates (`fuzzystrmatch`, `postgis_tiger_geocoder` in schema `tiger`, `postgis_topology` in schema `topology`,
  with the schemas `tiger`, `tiger_data`, `topology`). Nothing of the chain or the code uses them; they come with the
  live cluster's PostGIS install, not with Histmersion.
- `Database.open` on the copy (the instance lock taken), then `migrate()`: history 7 rows, highest rank 7 before;
  `Right(116)`; 7 rows, highest rank 7 after. Flyway applied nothing.

What is not yet shown: the server binary starting on the copy. `server` has no composition serving the registry yet
(lane 2's `Composition`); when it has, the same copy is the check, with the server started on its URL.

## 3. The data check on the restored copy

Every row read through the stored shapes the new code reads them with (`JobTable`, `IdentityTables`,
`PersonalTables`, `SeenService.marks`), fetch size 500:

| tables | read | apart | refused / unreadable |
|---|---|---|---|
| `jobs` (one-piece jobs; agent runs counted apart, M9) | 1338 | 10329 agent runs | none (`refused` and `unreadable` empty: every status, every `jobs.error` entry, every `creator`) |
| `instance`, `uid_aliases`, `tombstones`, `alias_tombstones` | 1 origin, 0 aliases, 154 tombstones, 0 removed aliases | — | none |
| `bookmarks`, `notes`, `read_marks` | 0, 0, 3 | 0 removed | none |
| `ui_seen` | 5 boards | — | none |

The V113 copy of the same check had 118 `jobs.error` arrays whose entries were Stored.Unrecognised 65,
Run.Interrupted 27, Run.Draining 21, Run.Halted 4, Unclassified.Unclassified 1; all are read now (#244).

Not checked, and why: `log_events`, `log_counts`, `log_writes` (util.log is not on `next` yet) and `merges`,
`merge_*` (util.data, M-later); each gets its row here when its stored shapes exist.
