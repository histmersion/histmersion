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

## 4. Owner decisions and release evidence to attach

No new behavior difference is proposed in migration §6. The release must resolve STATUS's `needed`/`open` choices,
incomplete Semantic Scholar/summary-description items and search-SQL generation choice; review later §6 rows and
any veto. M9/M10/M11 acceptance evidence is still required. Do not close #626 or #87 from this tooling slice.

For S1/S2 attach old/next commits, candidate/dump hashes, machine and tool versions, data/store density counts,
operation/scenario coverage totals, individual comparisons and applied §6 decisions, correction rows/events,
Flyway before/after, cross-read directions, budget percentiles/cold figures and exact cleanup outcomes. For S3/S4
attach the owner's session and closure decisions. Keep detailed restored data and private paths outside git.
