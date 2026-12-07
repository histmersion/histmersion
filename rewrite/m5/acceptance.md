# M5 acceptance evidence

## R0: harness and dependency ledger

Implementation is present; database-backed replay validation on next remains blocked by the test-server
environment, and the unchanged answers hit the current secret-scanner policy. This is not completed M5 acceptance. Every research operation remains `notYet`.

The four answer files in `modules/server/src/test/resources/oracle/research/` are byte-identical to master
`4bbd94b987cfe7c8b8ad9aaab8f1c777d3c60e21`. `answers.sha256` pins their bytes. The executable dependency
ledger accounts for 427 entries: 287 steps, 30 outer sections and 110 table sections, including every M8
section and empty bundle entry. See [dependencies.md](dependencies.md) and [pairing-scope.md](pairing-scope.md).
The owner's pairing decision is already resolved; R5 still owes its specification edit, proof and bridge.

Pinned master executed all four `ResearchOracleSuite` scenarios and the existing populated
`ArticleReviewHttpSuite` scenario: five tests passed, zero ignored. The capture patch only instruments these
suites and isolates the review fixture on its own scratch database and temporary filesystem paths. All
scenario answer comparisons passed unchanged, including both merge scenarios. PostgreSQL client tools must
be configured with both `HISTMERSION_PG_BIN` (capture) and `HISTMERSION_PG_BIN_DIR` (master's backup guard).
An initial capture missing the latter setting failed its two merge comparisons and was moved under `target/`;
it is not part of the delivered resources.

The delivered capture has 246 records and 85 distinct generated SQL checkpoints, four scenario identity maps
and six supplementary populated-review HTTP answers. `capture-provenance.json` records the full master pin,
answer/tool/patch hashes and the green master suite counts. The finalizer checks the actual JUnit reports,
every fixture digest, every named HTTP read checkpoint and the unchanged answer bytes. All fixture SQL is
`pg_dump` output, retaining IDs, timestamps, text, versions, links, aliases, reasons and ledger data. The
pre-rename fixture has 8 articles and 19 versions; post-rename/delete has 7 articles and 26 versions. The lint
fixture has zero versions. These are capture-integrity facts, not proof of next's writes.

The capture used PostgreSQL 18.6, schema V116, exclusively disposable databases on loopback port 55473.
Master's suites cleaned up their scratch databases. No restored backup or real-corpus comparison was used;
plan §5's restored-copy, density, write and cross-read evidence belongs to the later implementation slices.

Validation on next:

- `sbt --client "server/compile; server/test"`: compile passed. All thirteen existing/normalizer suites passed;
  the replay suite's metadata checks passed, while its four database-backed tests failed before any database
  connection with `no test database URL`. No suite is ignored. The sbt server's generated
  `histmersion/test-database.tsv` is empty without `HISTMERSION_TEST_DB_URL` in the server environment.
- `sbt --client "architecture/testOnly *"`: passed, five assertions/tests in `ConceptSuite`.
- `bash scripts/enforcement/format-check.sh`: passed, including the unparseable-source canary. The four added
  Scala files were also explicitly checked by scalafmt because git remains read-only and they are untracked.
- Final targeted run: `ResearchOracleReplaySuite` had 430 passing checks and four failures, zero ignored;
  the capture-cardinality check passed. `OracleAnswerSuite` passed all five tests.
- Python capture finalization, answer-byte comparisons, all 85 checkpoint hashes, shell syntax and rejection
  of disallowed database ports passed. No forbidden port was contacted.

The approval system rejected the environment-setting launch with `approval request failed`. No enforcement
rule or dependency policy was changed to bypass it. The coordinator must start this worktree's sbt server with
`HISTMERSION_TEST_DB_URL=jdbc:postgresql://127.0.0.1:55473/histmersion_test`, then run
`sbt --client "server/compile; server/testOnly *ResearchOracleReplaySuite *OracleAnswerSuite"` and the full
`server/test` check. The replay's SQL restoration and HTTP execution on next remain unverified until that run.
Register the real research services and lower-area ports in the test composition as their slices land; the
current composition has no research routes, so none of the fixture-producing writes or oracle answers has
been marked `same`.

The secret scan `gitleaks dir modules/server/src/test/resources/oracle/research --config .gitleaks.toml
--redact --no-banner` exits 1 with two `generic-api-key` findings in unchanged `links.txt` lines 634 and 635:
`newCitekey: zrdelta2011_survey` and `oldCitekey: zrdelta2010_survey`. These synthetic names are already in
master's answer file. No fixture or answer is altered and no allow-list is extended. `origin/m6-s1` carries
a separate `.gitleaks.toml` change for prefixed citekey field names, but it is not present on this base and
has not been imported here. This rule-policy item is stopped for the coordinator/owner; R0 cannot be marked
green until it is resolved through the permitted owner process.

## Adaptation to current next rules

The coordinator authorized the `research-infra` separation deferral for the same Magnum `DbCodec.cols`
IArray derivation capture mismatch as `personal-infra` (`DbCodec.scala:633,729`). Only that entry was added
to `SeparationChecking.deferred`; no other enforcement setting changed.

`scripts/dev/research-oracle-capture.py` now removes all SQL line comments and nested block comments,
and still removes pg_dump restriction directives. It preserves quoted values, including multiline text,
doubled quotes, escape strings and dollar-quoted values. Capture and the new `--sanitize` operation use
the same transformation. Sanitization checks the original content hashes and names before writing,
rewrites every manifest reference and removes superseded checkpoint files.

A fresh capture against the pinned master was attempted through
`bash scripts/dev/library-oracle-fixture.sh 55473 research`. The script exported the correct master and
applied the capture patch, but master sbt startup failed creating
`~/.config/sbt/2/staging/3e2d8df89eaeefede357/plugins` with `Operation not permitted`.
The escalation request was rejected with `approval request failed`. An attempted private PostgreSQL
initialization also failed with `could not create shared memory segment: Operation not permitted`
(`shmget`); an existing server on port 55473 was available, so no additional database server was needed
or started. No scenario was re-executed and no new capture-suite success is claimed.

The authorized fallback was run:

```bash
python3 scripts/dev/research-oracle-capture.py --sanitize modules/server/src/test/resources/oracle/research
```

All 246 original records and 85 distinct checkpoints remain. Their filenames and `sha256` fields now
identify the comment-free bytes. `capture-provenance.json` records the current tool hash and a
`sanitization` object containing the original tool, manifest and provenance hashes. Its five master
scenario results are retained evidence from R0, not a fresh run. The four pinned answers, identity maps,
review answers, ledger and answer-hash file are unchanged; every ledger entry remains `notYet`.
The enforcement comment parser independently reproduced the exact new bytes from every old fixture
by removing only its comments and found no comments in any new checkpoint or changed Python source.

Validation for this adaptation:

- `sbt --client "research-infra/Test/compile; server/Test/compile"`: passed after the deferral, before
  fixture sanitization. Both test source sets compiled under the current flags.
- `python3 -m unittest discover -s scripts/dev/tests -v`: seven tests passed, including quoted-value
  preservation, nested/inline comment removal, incomplete-dump refusal, manifest rehashing, original
  provenance retention, idempotency and refusal before writing when a repeated digest is invalid.
- Independent verification passed for all 246 manifest entries, all 85 content hashes and filenames,
  equality with comment removal by the enforcement parser, absence of orphan fixtures, the tool and
  patch hashes, and byte equality of the four answers with pinned master.
- `bash scripts/enforcement/format-check.sh`: passed, including the unparseable-source canary.
- `sbt --client "architecture/testOnly *"`: blocked at server startup by the same staging-directory
  permission error. A subsequent combined compile/architecture escalation was rejected with
  `approval request failed`; validation after fixture sanitization remains for the coordinator.
- `git diff --check`: passed. Changes are uncommitted; git was read-only throughout.

The proposed tool/fixture commit contains the capture script, its tests in `scripts/dev/tests/`, this
acceptance update, `captures.jsonl`, `capture-provenance.json` and all 85 checkpoint replacements.
Proposed subject: **`Remove comments from research oracle captures`**.
The separate enforcement-only commit contains only the added `research-infra` entry in
`project/enforcement/Flags.scala`.
Proposed subject: **`Defer research infra separation checking for Magnum`**.
The deferral is the coordinator's recorded decision; no additional owner rule change is proposed.

### Coordinator re-capture commands

Run from the lane worktree after sbt staging access is available. These commands use the pinned capture
driver, which sets the database URL in the forked master test JVM and checks both JUnit reports before
finalizing provenance. They save the previous generated resources under `target/` first. Use an existing
disposable test server on port 55473, or start the private server below if that port has no server.
Do not stop a server owned by another lane.

```bash
root="$PWD"
pixi install --manifest-path runtime/postgres/pixi.toml --locked
export HISTMERSION_PG_BIN="$root/runtime/postgres/.pixi/envs/default/bin"
export HISTMERSION_PG_BIN_DIR="$HISTMERSION_PG_BIN"
if ! "$HISTMERSION_PG_BIN/pg_isready" -h 127.0.0.1 -p 55473 -U histmersion -d histmersion_test; then
  bash scripts/dev/test-db.sh up 55473 "$root/target/m5-oracle-db"
fi
resources="$root/modules/server/src/test/resources/oracle/research"
backup="$(mktemp -d "$root/target/research-oracle-previous.XXXXXX")"
mv "$resources"/checkpoint-*.sql "$resources/captures.jsonl" \
  "$resources/review-answers.jsonl" "$resources/capture-provenance.json" "$backup/"
bash scripts/dev/library-oracle-fixture.sh 55473 research
python3 -m unittest discover -s scripts/dev/tests -v
sbt --client "research-infra/Test/compile; server/Test/compile; architecture/testOnly *"
bash scripts/enforcement/format-check.sh
git diff --check
```

If the master run fails, keep its partial output under `target/` and restore the saved generated resources
before proceeding. A successful fresh capture replaces the sanitization provenance with the newly
validated master run. Re-run the normal oracle replay checks separately; neither comment removal nor
master re-capture proves next's research writes or completes M5 acceptance.


## R1: independent records, storage reads and slugs (partial)

R1 is not accepted. The changes are uncommitted on `m5-r1`; see [r1-handoff.md](r1-handoff.md) for the
proposed commit split, exact stopped items and coordinator commands. The Postgres repository compiles,
but its twin contracts and actual row/array laws have not run. No restored-copy, density or cross-read
claim is made. Full views, cited-source records and source resolution remain blocked by library prerequisites.

Implemented records preserve typed UIDs, origin, creator, nullable `created_at`, timestamps, arrays,
inclusive periods and coverage JSON. `ArticleService.Implementation` uses transactions and the private
repository port; `InMemory` reads one immutable `ResearchState` through its atomic reference. Reads cover
load, canonical names, slugs, refs, article/source-target backlinks, batched UID/title lookup and exact
unread paging. Research SQL references only its own tables. Corrupt stored filter/reasons/period/creator
shapes refuse rather than falling back to an absent value; JSON `null` reasons cannot decode as an empty map.

`ArticleReferable` and `ArticleReadable` implement the personal interfaces present on this base in the
server composition, through article services. Production bookmarks/notes register the referable. Tests
cover current titles, stable UIDs, alias resolution and unread exclusion after a fixture rename; no rename
write is claimed. UID/title reads and unread pages use compact projections without article bodies or coverage JSON.

`GET /api/article-slugs` is declared once as a REST-only operation, requires `research.read`, is wired to
the production Postgres service, and accepts an injected service in tests. R0's replay composition now
receives that database-backed article service. The memory HTTP answer matches the unchanged `articles.txt`
slugs block through R0's parser/normalizer, and reader/anonymous permission refusals pass. This does not
close the database replay entry. Master's OpenAPI snapshot omits this existing endpoint; next's generated
spec documents it. The comparison explicitly records this documentation addition. No new MCP tool, CLI
command or public write is introduced, and no response baseline or fixture was changed.

Validation completed on this base:

- `research-infra/compile`, `research-surface/compile`, `server/compile`: passed (including model and wire prerequisites).
- `research-infra/testOnly *InMemoryArticleServiceSuite *ResearchStoreSuite`: 9 tests passed, zero ignored.
  The five service cases are shared contract code; the four stored checks cover conversion/codec behavior,
  comma-bearing values, optional versus corrupt shapes and slug constraints. They are not JDBC codec proof.
- `research-infra/test`: passed for the two delivered memory/pure suites. The database suites are a stopped
  item, not present or ignored in this source set.
- `operations/test`: passed, six suites (four executed, two cached), including the matching wire permission
  and registry-minted grant lists.
- `server/testOnly *ArticlePersonalSuite *ArticleSlugsSuite *ListenerSuite *McpContractSuite *McpSuite
  *OpenApiContractSuite *OracleAnswerSuite *SessionSuite`: 41 tests passed, zero ignored. The subsequent
  OpenAPI comparison includes the new slugs path and records only its documentation addition.
- `architecture/testOnly *`: 5 tests passed, zero ignored.
- `bash scripts/enforcement/format-check.sh`: passed, including the unparseable-source canary. All new
  untracked Scala files were also explicitly checked by scalafmt. `git diff --check` passed.
- The four answer-file hashes match R0. All 427 ledger statuses remain `notYet`; only the seven R1
  prerequisite annotations changed. No source fixture, checkpoint, oracle answer or other status changed.

Stopped prerequisites: lane 1's library chain at PR #362 (including the M3 reads, such as PR #293),
`research-infra`'s missing generated test-database resource/shared `TestDatabase` fixture, and the safety
policy ancestry from PRs #419/#426. The exact test compilation error is `value TestDatabase is not a member
of com.histmersion.util.database`. The needed test provision belongs in an enforcement-only PR; this lane
has neither changed enforcement nor substituted a fixture facility. Draft Postgres tests are saved under
`target/r1-blocked-postgres/`, outside delivery and unverified, for resumption after that prerequisite.

This base enables capture checking but does not yet enable separation or universal E-CAST. Written feature
code is cast-free and uses the named-argument policy; the stronger requested safety checks must be rerun
on their proper ancestry. No local flag or suppression changed. No test database was contacted. The
coordinator must use the exact server-environment launch and Postgres commands in the handoff, resume the
stopped test item and library/composition items, then prove each complete R1 HTTP answer before changing
its ledger entry to `same`. No migration behavior change is proposed.
