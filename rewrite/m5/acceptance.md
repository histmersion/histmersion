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
