# Area-owned runtime migrations

The enforcement-only branch `area-migrations` starts at `next-base` (`3ef1e9017d`).
Its commit subject is **Discover area-owned migrations in the runtime index**.
It is prepared locally; publishing and landing are excluded by this task's no-push instruction.

`MigrationIndex` discovers SQL recursively in every infra part's migration resources, checks E-MIG,
and orders the runtime index numerically. It also carries SQL from the owning resources into the
bootstrap module's managed resources, so database-only tools and tests can load every indexed file
without an application-code dependency on the owning area. Removed managed migrations are pruned.

The seven adopted migration pins and their bootstrap ownership are unchanged. Missing pins fail.
New migrations must belong to their owning infra part, name that area, and use globally unique,
consecutive versions from V117. The adopted omission of V114 remains unchanged. Duplicate filenames
retain their original diagnostic; different filenames with the same version now fail too.

## Commit files

- `project/enforcement/MigrationIndex.scala`: discovery, validation, ordering and generated SQL resources.
- `project/enforcement/Migrations.scala`: version uniqueness, retained pins, infra ownership and sequence checks.
- `modules/architecture/src/test/scala/com/histmersion/architecture/MigrationIndexSuite.scala`: compare all
  owning infra SQL with the runtime index and loaded resources.
- `modules/util/database/infra/src/test/scala/com/histmersion/util/database/MigratorSuite.scala`: apply the
  entire indexed chain, retain the adopted prefix and refusal below V116, and prove repeat startup is inert.
- `modules/util/database/infra/src/test/scala/com/histmersion/util/database/DatabaseMaintenanceSuite.scala`:
  expect the indexed latest version after maintenance and pool renewal.
- `scripts/enforcement/tests/migrations-test.py`: temporary area-owned SQL, real migration/server tests,
  nested discovery, cross-area duplicate rejection, gap/ownership rejection and numeric V999/V1000 order.
  Fixtures take the next free versions, so the suite remains usable after real forward migrations arrive.
- `rewrite/enforcement.md` and this file: enforcement mechanism and local evidence.

## Validation

All Scala checks use pinned GraalVM Java 25.0.5.1 and sbt 2.1.2. Database tests use
`jdbc:postgresql://127.0.0.1:55473/histmersion_test`; their scratch databases end in `_test`.
Environment-dependent checks use the documented `sbt --server -batch` form.

| Check | Result |
|---|---|
| Root `Test/compile` | Passed |
| `util-database-infra/testOnly *` | 99 cases, 18 suites, zero failures or ignores |
| `architecture/testOnly *` | 24 cases, 12 suites, zero failures or ignores |
| Server worker startup, server exit and HTTP readiness | 12 cases, 3 suites, zero failures or ignores |
| `python3 scripts/enforcement/tests/migrations-test.py -v` | Five fixtures passed; the inclusion fixture also runs MigratorSuite, DatabaseMaintenanceSuite, PostgresMediaStoreSuite, WorkerStartupSuite and HttpReadinessSuite |
| `bash scripts/enforcement/build-canaries.sh` | All eight passed: E-ALTERNATIVE, E-ASSETCOMMENT, E-FORMAT, E-GRAPH, E-LIB, E-MIG, E-PLUGINSCAN and E-STYLESHEET |
| `bash scripts/enforcement/format-check.sh`, files staged | Passed, including the unparseable-source canary |
| Import conventions, three changed module Scala sources | Passed; zero changes required |
| Canonical `histmersion/check` comment gate | Passed |
| `git diff --cached --check` | Passed |

Initial attempts caught `method get in class PathFinder must be called with () argument`, then
`interpolation uses toString` under `-Werror`. Both were corrected. The final formatter also required
the `.get()` chain on its own line; the staged rerun passed. No warning or rule was suppressed.
A standalone comment-scanner invocation without the build's hash-verified pin filtering reported
the adopted SQL comments (`a comment in sql`); the canonical build gate passed with the unchanged pins.

No original answer, snapshot, dependency, compiler plugin, canary source or other enforcement file
is changed. The new migration fixture files are removed after the tests. Remote CI and landing are
not claimed.
