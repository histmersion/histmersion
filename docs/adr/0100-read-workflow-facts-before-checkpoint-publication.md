# Read workflow facts before checkpoint publication

Status: accepted within the existing M9 port and transaction design.

Master's library workflows read upstream metadata, references and candidates before applying owner changes.
RunSteps.code publishes its body and checkpoint inside the same short owner transaction. Calling an upstream
port from that body would retain the transaction across external work.

RunSteps.fetched first checks run and lease authority and replays a completed checkpoint. For fresh work it
calls the supplied read through an explicitly captured pure callback, using the existing RunSteps.model
capture pattern. Only after the read returns does it enter code publication. That publication rechecks
authority and commits owner writes with the checkpoint. A dry run still reads facts but records skipped writes.
The recorded start precedes the read, retaining its duration in the attempt.

A read may repeat after a crash before publication. This does not promise exactly-once remote calls. The read
must use the workflow's bounded read or preparation ports; corpus writes belong to the publication callback.
Lease loss during the read prevents publication. A failed publication rolls back owner changes and retains a
failed attempt; retry reads again, while a completed checkpoint reuses its result without another read.

No architecture edge, capability exception, rule change or schema migration is required. The model receives
ports rather than util I/O capabilities. The new path uses the existing fence, transaction and journal code.
