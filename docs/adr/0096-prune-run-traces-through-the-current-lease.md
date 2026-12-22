# Prune run traces through the current lease

Status: accepted under D1's trace-retention behavior and Q3's fencing decision.

Messages older than agents.trace.keep-messages-days are deleted at reconciliation and after runs, throttled by
agents.trace.prune-every-minutes. Nonpositive retention keeps all messages; a nonpositive interval becomes one
minute, matching master. Production reads the existing settings through live supervision policy. A malformed
reload leaves the installed generation intact. Attempts, checkpoint outputs, errors, spending and run metadata
remain available after trace deletion.

Both journals expose the same fenced prune operation. PostgreSQL uses the adopted created_at column, already
written from the attempt's finish stamp; the memory twin uses that same stamp. The cutoff is exclusive. Lease
checking encloses both the engine's interval claim and the store mutation, so a stale holder cannot delete
messages or claim a new holder's interval. Reconciliation resets the interval after takeover or restore.
Pruning failures return through the worker's existing error-reporting path.

Shared contracts check old, exactly-at-cutoff and recent messages, repeated pruning, unchanged checkpoints and
spending, stale-holder refusal, startup pruning and interval throttling after runs with a changed live policy.
Configuration and graph tests check keep-all, interval bounds and atomic reload. No stored schema, row codec,
projection order, checker or enforcement deferral changes.
