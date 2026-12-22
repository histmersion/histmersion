# Retain queued run generations inside the graph

Status: accepted for M9 S7.

A run accepted before a settings reload must execute with the generation under which it was queued. Pinning only
when a worker starts the run silently replaces that generation. Retaining a settings record alone is insufficient:
its plugin and other resource owners must remain alive too.

The graph owns queued pins indexed by a data-only UUID ticket. Admission retains the current generation and returns
a data-only receipt. Replacing a retention updates its bookkeeping; resource cleanup runs outside admission.
Only a matching receipt can release that queued pin. Execution consumes the pin and lends its context in a
bracket, releasing it on success or exception. A run loaded after restart has no retained ticket and uses the
current generation. No resource handle, connection, scope or fork is returned to the run; no waiting thread is
created for a queued pin.

The engine retains the ticket inside fenced admission before the row can become visible to another worker. A
refusal, exception or failed transaction releases it. Scheduled resumption follows the same admission path. Work
that exits releases an unconsumed ticket, while ownership loss and reconciliation discard all queued retentions.
A restore therefore cannot reuse a retained generation just because its new database contains an old run ID.
Closing the graph also discards queued pins.

The graph contract proves replacement, release on exceptional execution, repeated cleanup, close and ticket reuse.
The shared run contract holds an executing and a queued run across reload, proves both use the earlier generation,
and checks that reconciliation discards queued state and that a refused retention rolls back the durable row.
