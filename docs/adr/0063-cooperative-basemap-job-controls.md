# Cooperative basemap job controls

Date: 2026-12-11

## Decision

The jobs area owns `Job.Control` and the `Job.Kinds` registry. A feature supplies its kind's
name and stoppability in its model and its worker implements the control port. Server
composition registers the basemap worker once. REST, MCP and the generated CLI call the same
jobs controller; controls require the same settings-write permission as basemap acquisition.
Unregistered kinds cannot be controlled through this registry.
The registry abstracts over its workers' capture set, retaining their capabilities in the
element type rather than widening them to universal capabilities inside the collection.

A pause or cancellation request does not claim the worker has stopped. A running basemap
worker checks the request at its existing bounded acquisition boundaries. Only after the
interrupted acquisition returns does it record the paused or cancelled state. The previous
archive and reusable staged parts retain their existing atomic publication rules.

A process-local continuation retains the original requested plan. As the original
`BackgroundJob.resume` reruns its body, a resumed worker repeats the requested layers through
normal extraction resumption; completed layers may be fetched again. Summaries and failures
belong to the new attempt. A lifecycle lock serializes request changes, acknowledgement,
resumption and final completion. The drain admits only one worker, including across concurrent
drain calls. Cancellation dominates a pending pause.

Ending writes retain the original five-attempt limit and one-second delay. A disconnected or
unreachable database is retried; expected state conflicts are not retried. Each
attempt reacquires the lifecycle lock, releasing it during the delay and checking the latest
stop request before writing completion. Cancellation can therefore supersede a pause or
completion whose write failed.

Once acquisition has returned, a pending pause retains its plan before attempting persistence.
Resume still requires a persisted paused row and an available worker. If the pause committed
but its response was lost, observing that paused row confirms the stop. Retaining the plan
also covers a connection outage that consumes every subsequent read attempt. A later resume
can then verify the row and consume the continuation normally.

Resume consumes a continuation once. It refuses while another fetch is queued or running,
retaining the continuation for another attempt. Starting or resuming reserves the worker
before creating or transitioning the job, closing the admission gap before queue publication.
A paused job from an earlier process cannot be resumed
by a new worker, matching the original server's refusal after restart. A queued or paused job
can be cancelled immediately; queued cancellation removes its pending work. Stopped progress
preserves the original `paused after: ...` or `cancelled after: ...` wording. Cancellation
records a typed reason through the same job-service contract on memory and PostgreSQL.

Startup reconciles queued and running jobs of every registered worker kind through
`JobService.interrupted` before starting workers or binding the listener. Paused and final
jobs retain their records. Recovery returns typed problems to the server entry point;
a failure stops startup before the converter or worker pool starts. Reconciliation remains
an explicit startup action, with no I/O in constructors.

The three concrete POST paths end in `pause`, `resume` and `cancel`. They serve the original
concrete control URLs. Each action is a separate operation and MCP tool in the new descriptor
catalogue; this also yields a separate generated CLI command. No client implements job control.

`JobInfo.Subject` owns the pure display wording shared by all clients. It retains the original
priority: citekey, initialization, merge plan, vacuum, acquisition recheck, purpose, events,
then media. Structured detail is read defensively; malformed metadata contributes no
subject and permits the next available detail to render. `JobsOperations` renders the subject
for reads and controls without adding a wire field or another metadata endpoint.

Basemap fetching stores its purpose before queueing work. `BasemapService.description` uses
the validated plan for layer order, focus name, bounds and zoom range. Ordinary bounds retain
the supplied wording. Focus defaults use the configured terrain on-demand maximum, matching
the original fetch request interpretation.

## Verification

Database contract cases check stopped progress, cancellation reasons, legal transitions and
lost races on both stores. Worker cases check refusal before acknowledgement, single-use
resume, restart refusal, queued cancellation, original-plan replay, busy-worker refusal, permission denial
and cancellation while another thread holds the acquisition open. The concurrent drain case
checks that a second producer cannot start while that acquisition is still running.
The loopback server also pauses a blocked recorded fetch over REST, refuses early resume,
resumes through MCP and compares the completed archive with the original writer's bytes.
Owner and reader command listings check the generated CLI's three controls and permissions.

The complete original job-kind record is copied unchanged from the pinned original checkout.
`BasemapJobKindsOracleSuite` compares the registered basemap header and production-rendered
subjects with its original section, and checks dry initialization, empty vacuum, recheck
counts and resumption, malformed metadata and subject priority. The complete cache-tree
replay compares all three original queued descriptions on both stores. A controller case
checks that the response actually carries its purpose.

Ten fault-injection cases check all four ending states, recovery on the fifth attempt,
bounded exhaustion, expected conflicts, cancellation during backoff, and committed pauses
with lost responses. One committed-pause case also fails every read in the remaining retry
window before resuming and comparing the completed archive bytes. Baseline runs reproduced
all five ignored-write failures and both lost-continuation cases before correction.

`WorkerStartupSuite` drives the production startup hook, checking old basemap jobs, preserved
paused/final rows, refusal on recovery failure, converter startup and OCR processing. Its
baseline left the old basemap job queued. The shared job-service recovery contract also
checks paused-row preservation on both memory and PostgreSQL.
