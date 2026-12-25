# Stop stalled runs through the owned worker

Status: accepted for M9 S7.

A heartbeat records observed model or process activity. A timer may persist that observation, but cannot invent
activity. The watchdog evaluates the last observation against the current policy on each worker tick. It counts
the existing warnings for that checkpoint, schedules a pause until the configured resumption time, and makes the
maximum stall terminal. Restart reconciliation schedules only recognized unattended origins; manual and unknown
origins remain paused.

The engine requests the halt under the same lease and row lock used to publish results. The worker revokes the
run's tokens before interrupting its owned work and waits for process cleanup within the configured grace. Several
stalled runs stop concurrently. A successful answer returned during interruption cannot replace the requested
pause or failure, and no new checkpoint is admitted after the request. Final state and error publication takes
the lease fence again. A lost lease prevents publication, leaving reconciliation to the new holder.

The stall policy is live even while a workflow retains its execution generation. A positive explicit threshold
wins; otherwise it is the longest configured provider timeout rounded up to minutes plus the configured margin.
The margin defaults to master's five minutes. The shared storage contract uses a fake clock and real held process
trees to prove cleanup, revocation, heartbeat throttling, resumption and terminal stalls on both twins.

Errors use the jobs owner's complete stored-entry format. Interruption, cancellation and watchdog entries retain
master's groups, cases, data and wording. Other kernel problems retain each rendered message through the existing
unrecognized-entry representation; parity for those typed outcomes is a separate remaining S7 requirement.
