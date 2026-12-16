# M9 S0 current-master capture, 2026-12-16

**Owner decision on Q4, 2026-12-16: current master is the reference for M9.**
The reference revision is `411ba5c21f77bb722d9e4423279904fb4d9ef256` (`origin/master`).
Replace every old automation answer with a fresh recording from that revision: all 191 original
run blocks and the three tests previously listed as having no frozen answer. Old answers live only
in git history. This decision resolves the earlier 17 discrepancies and three absent references;
it does not establish production equivalence or complete S0's causal capture gates.

The lane was rebased from `dd730745a54099b63c5e8a025ce8433a5ca19c39` onto refreshed
`next-base`, `004f0267a8e7f529f962abf83fd89be6a5d344b8`. The bottom decisions commit is
`dea4796c11` after rebase; PR #575 remains the bottom of the stack. No other branch is changed.

## Recording and safety

`InstrumentM9Capture.py` changes exact fixture sites in a detached master checkout under `target/`.
It removes the transcript assertion from fixture teardown. Teardown records each test's transcript
and complete before/after state, and `m9-oracle-capture.py finalize` compares each block independently
after the whole run. A mismatch is a failed comparison in that report, never a teardown exception
that prevents the remaining tests from running. All other original assertions remain enabled.
All three update flags are zero; `HISTMERSION_ORACLE_RUNS=1` enables the transcript fixture.

`RecordM9Answers.py` requires a successful master run, exactly one transcript for every original
and additional test, and every supporting answer before it writes references. Its `--check`
reconstructs every committed answer byte for byte from the raw events. `CopyM9Oracles.py --check`
rebuilds the manifest, ledger, fresh-test ownership and definition-input index. The three additional
tests retain their existing owners: engine watchdog S9/S7, acquisition research state S13/S2,
and read-only plan views S12/S6. The ledger contains 257 sections, all production states `notYet`.

Credential redaction happens before writing event bodies, transcripts or encoded file bytes.
Run-token shapes, provider keys, bearer credentials, secret assignments, structured credential fields
and HTTP header pairs become `REDACTED`. The write guard rejects an unredacted run-token shape;
Python reference and JSON writers reject it too. Tests cover redaction, refusal, missing/duplicate
answers and continued comparisons after a mismatch. File fingerprint indexes use `path`/`sha256`
records instead of filename keys, including source, fixture, instrumentation and canonical inputs.
The repository's `.gitleaks.toml` is unchanged.

Only initial database rows are retained. Subsequent states contain changed table summaries and
per-row hashes, with a digest of every reconstructed complete summary, covering all 93 public
tables and every column. PostGIS initial rows rebuild from the captured extension metadata and
their full row hashes. Decimal costs keep their precision. Content-defined text/list chunks reproduce
bytes and array order. A deterministic bounded archive retains the exact UTF-8 bytes and SHA-256 of
each logical input; only its storage catalogue is ordered for compression. Python and Scala readers
check every input hash and reconstruct every full state. The original four-megabyte capture budget
is unchanged. Redaction and token refusal run before compression. Explicit fixture-root bindings
remove machine paths. Generated-tree outputs retain lengths and hashes. No per-step database dump
or machine path is committed.

Every database connection is guarded to `127.0.0.1:55473` and names ending `_test`. The master
recorder uses pinned GraalVM CE Java 25.0.5.1 (`25.6.5.1-graalce`), sbt 2.1.0 and Scala 3.10.1;
next uses the same JDK, sbt 2.1.2 and Scala 3.10.2-RC2. PostgreSQL is 18.6. No Metals is used.

## Capture gates still required

S0 remains `notYet`. These are exact evidence gaps, not exemptions or production replay credit:

| gate | retained evidence | what remains and why |
|---|---|---|
| Clock and identity | Complete raw row hashes preserve observed timestamps, identities, creators and deletions | Independently tape and replay every Java/SQL clock read, UUID/serial allocation and generated identity at its originating boundary. Row hashes are output checks, not the inputs needed to reproduce interleavings or cross-run identity |
| HTTP and provider SPI | Scripted model calls, tools/schemas, results, usage and failures; 46 standalone HTTP request events with scripted response bodies/status; original HTTP/provider assertions | Response headers and actual delivery/cancellation boundaries still need recording: the event is written before the scripted response is sent. A complete third-party factory/SPI invocation tape is also required; a request record does not identify every SPI call, generation, exception or reload boundary |
| Process | Fake executable bytes and observed fixture files, including available argv/environment/stream files; original CLI/client/home assertions | Instrument the actual launch, ordered stdin/stdout/stderr, exit, timeout/cancel and child-tree termination boundaries. Reading fake files after a test cannot recover stream ordering or distinguish every process lifetime |
| File/blob | Initial rows, fixture text bytes, generated-tree paths/lengths/hashes and model input text | Tape every required corpus/blob/schema/home read and write with complete bytes and ordering. The existing tree digest and fixture-directory observation do not capture all production file accesses; binary file bytes also need a safe byte-preserving credential policy |
| Causal replay and fixture setup | Executable ownership, event links, pinned fixture sources and independent complete-state checks | Between-test setup writes are represented by before-state hashes and pinned source, not a complete executable setup tape. Record those inputs, reconstruct each scenario and execute its owning next services. No populated master/next twin, native smoke or restored-density latency evidence is claimed here |

The live equivalent of `PluginTreeSuite` is `AutomationOracleSuite`'s generated-tree comparison
and `AgentGeneratorSuite`'s sixteen checks. No nonexistent suite receives execution credit.
The separate goals/queue/scratch HTTP scenario uses a fresh database and records 23 operations.
Its malformed JSON scratch string returns HTTP 500 and the subsequent read is 404; valid JSON
succeeds. This observed behavior remains supplementary S2 evidence.

## Validation and cleanup

The main capture retains 3 physical files, 3,815,876 bytes and 6,364 independently hashed logical
artifacts: 1,285 event records and 388 full states. The operations capture retains 252 files,
810,197 bytes, 71 event records and 48 full states. Both reconstruct all 93 tables. All 194
transcript comparisons match; there are no missing blocks or discrepancies. The first complete
development run against the older references observed 190 differences, including the three absent
references, while still executing every block. Only the final reference and operations runs are
retained as evidence.

| check | result |
|---|---|
| Pinned master recorder: `server/compile; server/testOnly` the 30 selected suites | Pass: 292 cases, zero failed/errors/skipped; all 194 transcript cases executed |
| Independent `M9OperationsSuite` | Pass: one fresh case, 23 requests and 48 states; expected malformed-JSON HTTP 500 retained |
| Master `cli/testOnly *CliHelpSnapshotSuite` | Pass: one fresh case |
| Next `automation-model/compile; automation-model/test; automation-model/testOnly *` | Pass: three fresh suites / four cases |
| Next `server/compile; server/testOnly *AutomationLedgerSuite *AutomationCaptureSuite; architecture/testOnly *` | Pass: compile, nine fresh ledger/capture cases and 12 architecture suites / 24 fresh cases; zero failed/ignored |
| Python capture/refactor fixtures | Pass: 29 cases |
| `RecordM9Answers.py --source target/m9-reference-raw --check` | Pass: all 21 answers and all acceptance hashes reconstruct byte for byte |
| `CopyM9Oracles.py --check` | Pass: 21 answers, 257 uniquely owned sections, 194 exact blocks and current definition inputs |
| Both compact captures regenerated with `--check` | Pass: byte-identical physical outputs |
| Both compact captures `--verify` and main `--diff` | Pass: inventory, size, all logical hashes and complete reconstructed states; no differences |
| `LinkM9Capture.py --check` for both scenes | Pass: 194 owned comparisons and 23 operations; no production state promoted |
| Changed Scala import audit | Pass: seven files, zero changes required |
| `bash scripts/enforcement/format-check.sh` with pinned JDK | Pass: negative parse canary and every tracked source |
| Strict docs build and `git diff --check` | Pass: no documentation issues or whitespace errors |
| `gitleaks git --log-opts=next-base..HEAD --config .gitleaks.toml --redact` | Pass: all five commits, 12.29 MB scanned, zero findings; repository config unchanged |

The old partial-capture result commit was replaced so its 29 leak findings are absent from this
branch's scanned range. The earlier index/tooling commits and the bottom owner-decision commit
remain in the stack. The replacement tooling commit is signed (`bd1ab68d2d`), with subject
`Capture every M9 test and redact credentials before writing`. It owns the recorder and its three
Scala helpers, the exact-site instrumentation, copy/record/compaction tools, Python fixtures and
the four Scala ledger/capture readers and suites. The generated-result step owns all resources
under `oracle/m9/` and `rewrite/m9/{plan,acceptance,capture}.md`, with subject
`Record current master as the M9 automation reference`. No enforcement file or configuration changes.

Development retries are not counted as reference evidence. `E-INIT` rejected lazy archive I/O;
the reader is now constructed explicitly by each test. The inventory parser initially rejected
comma-formatted line counts; it now accepts them and validates the whole table before writes.
Reapplying deletion instrumentation initially refused its own output; it now accepts only exact
original or fully instrumented fixtures, with a refusal/idempotence test. Unbound prompt/plugin
and scripted initialization paths were refused until explicitly bound from their actual fields.
Full capture retention initially exceeded four MB; chunking and lossless catalogue compression
resolved that failure without extending the limit. The operations recorder's first run completed
all assertions but failed `java.util.concurrent.TimeoutException: test timed out after 30 seconds`;
its 48 full-state observations take 100 seconds. The capture-only fixture now has a bounded
three-minute timeout, and its fresh retry passed. This is observation overhead, not an interactive
latency measurement. An earlier next test-compilation client ended with
`[error] sbt server disconnected`; the retry compiled and passed all 24 architecture cases.

All eight owned base/group databases were dropped on port 55473; the catalog query returned zero
remaining. Both owned sbt servers were shut down and the detached master checkout was removed.
Automatic approval review rejected `rm -rf target/m9-*` with
`Rejected("approval request failed")`, without further reason. Owned raw captures and logs remain
under `target/`; no alternate deletion method was used. A scoped escalation listing only the four
owned raw-capture directories and this run's logs was also rejected with the same error. Remaining
raw directories are `target/m9-current-raw`, `target/m9-reference-raw`, `target/m9-operations-raw`
and `target/m9-operations-final-raw`. Cleanup is blocked by automatic approval review. No owner
decision is pending for Q4, and no new reference choice is needed.
Nothing is pushed.

An initial formatter command inherited Java 22 and failed with `UnsupportedClassVersionError`
(class version 67.0 versus runtime maximum 66.0). The pinned-JDK formatter passed. Automatic
approval review rejected the follow-up process-inspection command with
`Rejected("approval request failed")`, without further reason; no alternate inspection or stop
mechanism was used. The existing build version lookup emits
`fatal: No names found, cannot describe anything.` without stopping the build.
