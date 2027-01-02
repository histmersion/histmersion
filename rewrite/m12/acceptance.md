# M12 acceptance — Verification and cut-over

## 1. Release gates

This is a plan and independent-tooling slice, based on `a3860feb59`. No live database, live install or restored
live copy was used. M12 is **not accepted**. A tiny fixture does not establish parity, density budgets,
cross-reading of the application, either owner-machine rehearsal, or permission to cut over.

| slice | state | evidence required for acceptance |
|---|---|---|
| S0 — Independent tooling/inventory | implemented; validation recorded below | runner guard/failure/cleanup tests on the tiny database; reproducible per-file inventory; required lane checks |
| S1 — Full §4 on fresh restore | notYet | data check and schema, all eight contract snapshots, all oracle blocks, both-twin contracts/laws, full read/write inventory coverage, sorted table/file comparisons, bidirectional backup/bundle cross-reading, live-density budgets |
| S2 — Rehearsal one | notYet | owner-machine date, dump hash, candidate hashes, staged install/start/uninstall, correction Written events, V117-only history, §4.4–4.6 reports, normal rollback, fallback recovery |
| S2 — Rehearsal two | notYet | independent fresh restore and complete second report against the same candidate; reruns after relevant changes |
| S3 — Owner-attended cut-over | notYet | V116 deployment plus one day's use, off-machine verified backup, live read-only check, old service stopped, correction log, V117-only start, smoke, workspace commit and owner acceptance |
| S4 — Rollback window | notYet | start date, two-week observation or explicit owner closure, old bundle/backup retained, no migration release, cross-read monitoring and recorded closure |
| S5 — #626 oracle retirement | in progress: retired component by component, laws and mutation evidence in [oracle-retirement.md](oracle-retirement.md) (media reads, link writes, card pictures, figure/cover/licence writes, the mixed-data merge, research articles and served tools, the catalogue exchange, the media bundle contribution and the Calibre cover sequence, the catalogue HTTP replay, the research apply and the periods seed replays, the library read, written-sources, rename/delete and lint replays, the upload and identifier ingest replays and the acquire-list replay (after controller pass-through sweeps) done; the library read replay reduced to master's dumps loading; the acquisition workflow, AI provider traffic, restore, source formatting and re-OCR replays turned into functional assertions; the media and library apply replays turned into merge laws and the library plan replay into planning laws over both twins; the merge resolution replay retired; the automation operations, collections and data tree replays turned into functional suites and the library import replay into a note-import case; the backup, periods, licence and dataset-credit oracles turned into laws and the basemap routes replay retired; the basemap archive, storage and job-kind oracles turned into laws; the discovery replay turned into a functional suite (after a controller pass-through sweep); the AI providers' recorded first requests turned into API-validity rules; the generated basemap archives held to laws over their decoded tiles, their range-extract inputs built in code; the media collection imports, the recorded merge-plan scenarios and the source page turned into laws, master's findings read by a stored-row law; the AI traffic suite's inputs written in code; the master-archive import made cheaper; what remains and why is the record's closing summary (§7); the master bundle import reduced to a no-row-lost law over every owner's master archives (PR #682's S8 proofs folded in); `oracle/media/http/` and the retired replays' dev tooling deleted; retired M8 ledger steps marked `retired`) | case-by-case lasting-test coverage, removal of every master-answer reader and related files/capture/ledger bookkeeping, clean-resource audit and green uncached tests when next becomes master |
| S6 — #87 docs refresh | notYet | all screenshots retaken from release candidate, every guide/tour reviewed, generated references match that release, strict docs build; last after code work |

M9 dependencies are its S4–S15 provider/automation/closure proofs; M10 dependencies are its capture/harness and
S12 browser/budget closure; M11 dependencies are the staged candidate and old bundles, installer/environment,
native/signing/provenance, smoke and docs/reference tools. The [plan's slice table](plan.md#2-slices-and-exact-dependencies)
assigns the exact needed outputs to each slice. M11 has no plan at this audit base. None of those pending outputs
is replaced by a process double.

**2026-12-28, first run on a restored live copy:** [rehearsal-2026-12-28.md](rehearsal-2026-12-28.md) (backup
SHA-256 `5817c5dd…`, candidate `173b4a88e4`, jvm). Restore, data check, correction (50 spans), first start (V117–V120
in 7.9 s), clean data check after it, in-flight census unchanged, the owner's plugins rebuilt and registered. S1 and
S2 stay **notYet**: the installer steps wait for T1's first release, the resume of runs for the `checks` profile's
scripted provider, and F3, F5–F8 of that record are open.

**2027-01-02, fresh restore on next's head:** [rehearsal-2027-01-02.md](rehearsal-2027-01-02.md) (backup SHA-256
`2febe7e0…`, `histmersion-20270101T025844Z.dump`; candidate `e3a377b591`, jvm; copy `sbs_20270102_test`, 18 GB).
Restore 7 min 53 s; 50 spans corrected; V117–V123 in 31.5 s; data check Clean after the start; census compare pass
in every section; 64 of 64 runs in flight readable. **#139 not met**: a cold whole-bundle export is cut at the 30-min
request timeout with no byte through REST (`http 000`) and the CLI (exit 7), because the library's blob lookup reads
every source per OCR-text blob (its F3); a `since` export of 316 sources took 26 min 50 s (36 MB) and verifies. The
candidate is left running on `http://localhost:18800` for the side-by-side session.

## 2. Tooling evidence

`scripts/dev/m12/rehearse.sh` and `rollback-rehearse.sh` share the isolated Python runner. The fixture tests create
tiny synthetic `m12_<random>_test` databases only on 127.0.0.1:55473, dump/restore them with real PostgreSQL tools,
and exercise the exact repository V117 SQL and §5 inverse with staged foreground process doubles. No backup of
the owner's data was restored. All created databases and test scratch trees are removed after the tests.

The tests cover invalid names/URLs, live/external paths, symlink escapes, pre-existing database preservation,
missing verification adapters, environment poisoning, correction/start/check order, check-failure cleanup,
atomic V117 rollback on a missing index, preservation of next-written edits/corrected spans, and fresh-name fallback
with fixture Written-event replay. Application span correction's own laws remain in `SpanCorrectionSuite`.

The inventory enumerates 2,232 entries: 1,570 oracle/contract files, 60 named replay suites, 23 replay helpers,
300 other suites to review, 47 reader helpers, 210 other resources to review and 22 capture tools. Its current
`needs a law` entries block removal pending a case audit; named existing starting proofs and the remaining gaps
are in [plan §5](plan.md#5-s5-and-s6-lasting-proofs-and-docs). No master answer was changed or removed. No whole
replay is certified for retirement by this slice; #626 remains open. `oracle-coverage.json` is the checked place
to record later case-level certifications, and the generator fails on stale inventory or missing test/case names.

## 3. Lane validation

Logs live in the lane's external notes logs, with scratch
format evidence under `target/format-check`; no personal measurements are committed.

| check | result |
|---|---|
| tiny PostgreSQL runner tests | **passed: 11**, including the disk reserve boundary, atomic failure, shared originals and separate fallback stores; final run 33.424 s |
| retirement inventory tests and drift check | **passed: 3**; 2,232 entries reproduced, all explicitly pending coverage certification |
| `architecture/testOnly *` | **passed: 26 tests in 13 suites**, zero failed/ignored; uncached via sbt client |
| root `Test/compile` | **passed**, sbt client command exited 0 |
| format check | **passed** with Java 25: parse-failure canary and all tracked sources |
| ShellCheck, new entry points | **passed**, both shell scripts, no findings |
| import-conventions check | **passed**, 0 changed Scala files inspected, 0 require changes |
| gitleaks, lane commits | **passed**, `origin/next..HEAD`; scripts also scanned before commit; final range rechecked after the documentation commit |
| native images | CI-proved requirement for the candidate; no local native build in this lane |

The first format invocation used Java 22 and encountered `UnsupportedClassVersionError` (dependency class file
67.0, runtime supports through 66.0). Rerunning the unmodified format check with the installed Java 25 toolchain
passed. No enforcement rule changed. The negative rollback test deliberately gets
`ERROR: index "findings_id_citekey" does not exist`; its assertions prove the transaction retains the first index
and V117 history instead of partially rolling back.

Frozen-answer replays executed by this slice: **0**; no answer changed, no full-parity count claimed. There are no
new §6 rows. This slice does not finish #626 or #87.

## 3a. Cut-over tooling T3, T4, T5, T7, T9 and the span correction's guard (branch `m12-tools`, 2026-12-23)

| tool | what it is | proof |
|---|---|---|
| span correction guard | `SpanCorrection.pending()` lists every stored span outside history (keyed, read-only, `query_to_xml`) with its verdict; `--correct-spans` changes nothing and exits 3 (`UncorrectableSpan`) when one cannot be corrected (a `[0,1)` span, one wholly below −10,000,000, a year above 1,000,000) | `SpanVerdictSuite` 4 (incl. the law "a corrected span needs no second correction" over 70+ generated bounds), `SpanCorrectionSuite` 2 (incl. refusal with nothing changed) |
| T5 `--data-check <jdbc-url> <report.json>` | runbook §9 T5 | `DataCheckSuite` 6, `DataCheckDbSuite` 1: on a SELECT-only role a fresh migrate is **clean** (every stored table has a registered owner, none missing), seeded bad rows are listed (Unowned, Refused, Correctable/UncorrectableSpan, keyed), a writing role is refused; end to end on the JVM class path against a migrated copy on 55473: exit 2 with 2 keyed spans → `--correct-spans` corrected 2 → exit 0 Clean; a rerun corrected 0; an uncorrectable span made `--correct-spans` exit 3; the writer role exit 3 |
| T7 `installers/service_run.py` | runbook §9 T7 | `test_service_run.py` 8 (plist and unit written by `installer_state.py`, exact environment, running service refused, exit status passed through, `--program`, EnvironmentFile refused) |
| T3 `candidate.sh`, T4 `rehearse` | runbook §9 T3/T4 | `test_rehearsal.py` 16 on 55473 (restore → data check → correct → data check → start → stop → drop with clones untouched at the source; migration-list history; a non-span refusal stops the run; port, live-install, disk and memory guards; roles and copies cleaned); 21 since F14: a jvm candidate started on its `--java-home` with `--env-file` and stopped by its process group, the env file's allow-list, `--agents` only in the checks profile |
| T9 `continuation.py` | runbook §9 T9 | `test_continuation.py` 6 since F5 ([rehearsal of 2026-12-29](rehearsal-2026-12-29.md) §5): a read-only SQL census of every section, equal work passes, the start's one move (an interrupted run paused, with or without its automatic resume) and nothing else, lost/added/changed rows fail, no overwrite, a failed query is an error, the new app serves every run in flight (GET only, keyed) |
| T8 | obsolete under fix-forward | — |

**No live span is uncorrectable (as of 2026-12-23).** Read on the live database with the read-only `query` MCP tool:
every span column of `articles`, `periods`, `goals`, `sources`, `gazetteer_sources`, `place_overrides` (both),
`place_types`, `places`, `place_relations`, `findings`, `assets`, `place_footprints` and `place_links.item_period`.
Outside history today: 1 `articles` (`ancient_dna_revolution` `[-50000,1)`), 2 `periods` (`p0m64tdgpvd`
`[-14000001,-250000)`, `p0m64tdp282` `[-14000001,-18000)`: they end above the limit, so the start moves to
−10,000,000), 19 `places` (6 `cliopatria_*_0` ending at 0, 13 `wikidata_q1395…` `[0,301)`) and the 6 matching
`place_relations`; all correctable; none in `place_footprints` or `place_links` is uncorrectable. `place_names`
(17.8 M rows) exceeds the query tool's statement timeout and was not scanned live; on the 2026-12-19 restore its 3
year-0 rows were corrected by the same rule without error and none was left (m8 acceptance, span correction).
S1's `--data-check` on the restore reads it in full.

Not built here: T5's jsonb, vocabulary, host-link, dangling-link and schema-equality checks and the row-type reads of
the remaining tables (each owner adds its table check; until then the report names them `CountOnly`); T3's base-map and
Calibre clones and the `checks` profile's scripted provider; T9's pending sections wait for M9 S7, S8, S11–S13; T11.
Native images: CI-proved (no local native build).

## 4. Owner decisions and release evidence to attach

No new behavior difference is proposed in migration §6. The release must resolve STATUS's `needed`/`open` choices,
incomplete Semantic Scholar/summary-description items and search-SQL generation choice; review later §6 rows and
any veto. M9/M10/M11 acceptance evidence is still required. Do not close #626 or #87 from this tooling slice.

For S1/S2 attach old/next commits, candidate/dump hashes, machine and tool versions, data/store density counts,
operation/scenario coverage totals, individual comparisons and applied §6 decisions, correction rows/events,
Flyway before/after, cross-read directions, budget percentiles/cold figures and exact cleanup outcomes. For S3/S4
attach the owner's session and closure decisions. Keep detailed restored data and private paths outside git.
