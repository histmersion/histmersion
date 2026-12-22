# Record code failures after rolling back owner writes

Status: accepted for M9 S7's durable attempt and fault contract.

A failed code body must not commit an owner write merely to retain its failure record. The code bracket first
lets the existing publication transaction roll back. It then opens a fresh fenced publication, checks that the
run may still continue, and records the failed attempt with zero model usage and the failure's rendered words.
A later execution can retry that failed checkpoint; a completed checkpoint continues to replay without its body.
Loss of the lease or a hard stop refuses this failure publication too.

The engine and code bracket translate unexpected nonfatal exceptions through an injected error boundary. The
server mints a fault id from its id source and logs the exception under that id. Durable errors carry the id and
public wording; private exception details remain in diagnostics. A workflow exception outside a step also reaches
a durable failed run, while interruption retains the established pause/cancel rules. Shared memory/database
contracts prove owner rollback, failure retention, retry/replay and durable fault identifiers.
