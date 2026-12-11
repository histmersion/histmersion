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

Resume consumes a continuation once. It refuses while another fetch is queued or running,
retaining the continuation for another attempt. Starting or resuming reserves the worker
before creating or transitioning the job, closing the admission gap before queue publication.
A paused job from an earlier process cannot be resumed
by a new worker, matching the original server's refusal after restart. A queued or paused job
can be cancelled immediately; queued cancellation removes its pending work. Stopped progress
preserves the original `paused after: ...` or `cancelled after: ...` wording. Cancellation
records a typed reason through the same job-service contract on memory and PostgreSQL.

The three concrete POST paths end in `pause`, `resume` and `cancel`. They serve the original
concrete control URLs. Each action is a separate operation and MCP tool in the new descriptor
catalogue; this also yields a separate generated CLI command. No client implements job control.

## Verification

Database contract cases check stopped progress, cancellation reasons, legal transitions and
lost races on both stores. Worker cases check refusal before acknowledgement, single-use
resume, restart refusal, queued cancellation, original-plan replay, busy-worker refusal, permission denial
and cancellation while another thread holds the acquisition open. The concurrent drain case
checks that a second producer cannot start while that acquisition is still running.
The loopback server also pauses a blocked recorded fetch over REST, refuses early resume,
resumes through MCP and compares the completed archive with the original writer's bytes.
Owner and reader command listings check the generated CLI's three controls and permissions.
